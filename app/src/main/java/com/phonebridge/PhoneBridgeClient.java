
package com.phonebridge;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.InputStream;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.regex.Pattern;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

public class PhoneBridgeClient {

    private static final int PROTOCOL_VERSION = 1;
    private static final int MAX_FRAME_SIZE = 2 * 1024 * 1024;

    private static final String FINGERPRINT =
        "f655bf2f3816eb3636753257b0a6e50fdffe6a811f14f243e3ef643aff5ef744";

    private static final Pattern IPV4_PATTERN = Pattern.compile(
        "^(25[0-5]|2[0-4][0-9]|1?[0-9]?[0-9])\\." +
        "(25[0-5]|2[0-4][0-9]|1?[0-9]?[0-9])\\." +
        "(25[0-5]|2[0-4][0-9]|1?[0-9]?[0-9])\\." +
        "(25[0-5]|2[0-4][0-9]|1?[0-9]?[0-9])$"
    );

    public interface MessageListener {
        void onMessage(JSONObject message);
        void onError(String error);
        void onConnected();
        void onDisconnected();
    }

    private final OkHttpClient client;

    private volatile WebSocket socket;
    private volatile MessageListener listener;
    private volatile boolean paired = false;

    private final Object lock = new Object();

    public PhoneBridgeClient(Context context) throws Exception {

        CertificateFactory factory =
            CertificateFactory.getInstance("X.509");

        Certificate certificate;

        try (InputStream input =
                 context.getAssets().open("server.crt")) {

            certificate = factory.generateCertificate(input);
        }

        byte[] digest = MessageDigest.getInstance("SHA-256")
            .digest(certificate.getEncoded());

        StringBuilder actual = new StringBuilder();

        for (byte b : digest) {
            actual.append(
                String.format("%02x", b & 0xff)
            );
        }

        if (!FINGERPRINT.equals(actual.toString())) {
            throw new SecurityException(
                "Server certificate fingerprint mismatch"
            );
        }

        KeyStore store = KeyStore.getInstance(
            KeyStore.getDefaultType()
        );

        store.load(null, null);
        store.setCertificateEntry(
            "phonebridge",
            certificate
        );

        TrustManagerFactory trustFactory =
            TrustManagerFactory.getInstance(
                TrustManagerFactory.getDefaultAlgorithm()
            );

        trustFactory.init(store);

        X509TrustManager trustManager =
            (X509TrustManager) trustFactory.getTrustManagers()[0];

        SSLContext sslContext =
            SSLContext.getInstance("TLS");

        sslContext.init(
            null,
            new javax.net.ssl.TrustManager[]{
                trustManager
            },
            null
        );

        client = new OkHttpClient.Builder()
            .sslSocketFactory(
                sslContext.getSocketFactory(),
                trustManager
            )
            .pingInterval(
                20,
                java.util.concurrent.TimeUnit.SECONDS
            )
            .build();
    }

    public void connect(
        String ip,
        String pairingCode,
        MessageListener messageListener
    ) {

        if (messageListener == null) {
            return;
        }

        if (ip == null) {
            messageListener.onError(
                "IP address is required"
            );
            return;
        }

        ip = ip.trim();

        if (!isValidIPv4(ip)) {
            messageListener.onError(
                "Invalid IPv4 address"
            );
            return;
        }

        if (pairingCode == null ||
            !pairingCode.matches("[0-9]{6}")) {

            messageListener.onError(
                "Pairing code must contain 6 digits"
            );
            return;
        }

        synchronized (lock) {

            if (socket != null) {
                messageListener.onError(
                    "A connection is already active"
                );
                return;
            }

            listener = messageListener;
            paired = false;

            Request request = new Request.Builder()
                .url("wss://" + ip + ":8765")
                .build();

            try {

                socket = client.newWebSocket(
                    request,
                    createWebSocketListener(pairingCode)
                );

            } catch (Exception error) {

                socket = null;
                listener = null;

                messageListener.onError(
                    error.getMessage() == null
                        ? "Could not start connection"
                        : error.getMessage()
                );
            }
        }
    }

    private boolean isValidIPv4(String ip) {

        if (!IPV4_PATTERN.matcher(ip).matches()) {
            return false;
        }

        String[] parts = ip.split("\\.");

        if (parts.length != 4) {
            return false;
        }

        try {

            for (String part : parts) {

                int value = Integer.parseInt(part);

                if (value < 0 || value > 255) {
                    return false;
                }
            }

            return true;

        } catch (NumberFormatException error) {
            return false;
        }
    }

    private WebSocketListener createWebSocketListener(
        String pairingCode
    ) {

        return new WebSocketListener() {

            @Override
            public void onOpen(
                WebSocket webSocket,
                Response response
            ) {

                if (!isCurrentSocket(webSocket)) {
                    webSocket.close(
                        1000,
                        "Connection replaced"
                    );
                    return;
                }

                MessageListener currentListener = listener;

                if (currentListener != null) {
                    currentListener.onConnected();
                }

                JSONObject pairing = new JSONObject();

                try {

                    pairing.put(
                        "type",
                        "PAIR_REQUEST"
                    );

                    pairing.put(
                        "version",
                        PROTOCOL_VERSION
                    );

                    pairing.put(
                        "code",
                        pairingCode
                    );

                } catch (JSONException error) {

                    reportError(
                        "Could not create pairing request"
                    );

                    webSocket.close(
                        1000,
                        "Invalid pairing request"
                    );

                    return;
                }

                if (!webSocket.send(pairing.toString())) {

                    reportError(
                        "Could not send pairing request"
                    );

                    webSocket.close(
                        1001,
                        "Pairing request failed"
                    );
                }
            }

            @Override
            public void onMessage(
                WebSocket webSocket,
                String text
            ) {

                if (!isCurrentSocket(webSocket)) {
                    return;
                }

                try {

                    JSONObject message =
                        new JSONObject(text);

                    if (message.optInt(
                        "version", -1
                    ) != PROTOCOL_VERSION) {

                        throw new JSONException(
                            "Unsupported protocol version"
                        );
                    }

                    String type =
                        message.optString("type", "");

                    if (type.isEmpty()) {
                        throw new JSONException(
                            "Missing message type"
                        );
                    }

                    switch (type) {

                        case "SERVER_INFO":
                        case "PAIR_PENDING":
                        case "PAIR_APPROVED":
                            break;

                        case "SESSION_READY":
                            paired = true;
                            break;

                        case "PAIR_REJECTED":
                            paired = false;
                            break;

                        case "DISCONNECT":
                            paired = false;
                            break;

                        default:
                            throw new JSONException(
                                "Unknown message type"
                            );
                    }

                    MessageListener currentListener =
                        listener;

                    if (currentListener != null) {
                        currentListener.onMessage(message);
                    }

                    if ("DISCONNECT".equals(type)) {
                        webSocket.close(
                            1000,
                            "Server requested disconnect"
                        );
                    }

                } catch (JSONException error) {

                    reportError(
                        "Invalid server message"
                    );

                    webSocket.close(
                        1002,
                        "Invalid protocol message"
                    );
                }
            }

            @Override
            public void onClosing(
                WebSocket webSocket,
                int code,
                String reason
            ) {

                webSocket.close(code, reason);
            }

            @Override
            public void onFailure(
                WebSocket webSocket,
                Throwable error,
                Response response
            ) {

                if (!clearSocketIfCurrent(webSocket)) {
                    return;
                }

                paired = false;

                reportError(
                    error.getMessage() == null
                        ? "Connection failed"
                        : error.getMessage()
                );

                MessageListener currentListener = listener;

                if (currentListener != null) {
                    currentListener.onDisconnected();
                }
            }

            @Override
            public void onClosed(
                WebSocket webSocket,
                int code,
                String reason
            ) {

                if (!clearSocketIfCurrent(webSocket)) {
                    return;
                }

                paired = false;

                MessageListener currentListener = listener;

                if (currentListener != null) {
                    currentListener.onDisconnected();
                }
            }
        };
    }

    private boolean isCurrentSocket(WebSocket candidate) {

        return socket == candidate;
    }

    private boolean clearSocketIfCurrent(
        WebSocket candidate
    ) {

        synchronized (lock) {

            if (socket != candidate) {
                return false;
            }

            socket = null;
            paired = false;

            return true;
        }
    }

    public boolean isPaired() {
        return paired;
    }

    public boolean sendMessage(
        String type,
        JSONObject data
    ) {

        WebSocket currentSocket = socket;

        if (currentSocket == null || !paired) {
            return false;
        }

        if (type == null || type.trim().isEmpty()) {
            return false;
        }

        try {

            JSONObject message = new JSONObject();

            message.put("type", type);
            message.put("version", PROTOCOL_VERSION);

            if (data != null) {

                java.util.Iterator<String> keys =
                    data.keys();

                while (keys.hasNext()) {

                    String key = keys.next();

                    if ("type".equals(key) ||
                        "version".equals(key)) {
                        continue;
                    }

                    message.put(
                        key,
                        data.get(key)
                    );
                }
            }

            return currentSocket.send(
                message.toString()
            );

        } catch (JSONException error) {
            return false;
        }
    }

    public boolean sendFrame(byte[] jpegFrame) {

        WebSocket currentSocket = socket;

        if (currentSocket == null || !paired) {
            return false;
        }

        if (jpegFrame == null ||
            jpegFrame.length < 4 ||
            jpegFrame.length > MAX_FRAME_SIZE) {

            return false;
        }

        boolean validStart =
            (jpegFrame[0] & 0xFF) == 0xFF &&
            (jpegFrame[1] & 0xFF) == 0xD8;

        int last = jpegFrame.length - 2;

        boolean validEnd =
            (jpegFrame[last] & 0xFF) == 0xFF &&
            (jpegFrame[last + 1] & 0xFF) == 0xD9;

        if (!validStart || !validEnd) {
            return false;
        }

        return currentSocket.send(
            ByteString.of(jpegFrame)
        );
    }

    private void reportError(String error) {

        MessageListener currentListener = listener;

        if (currentListener != null) {
            currentListener.onError(error);
        }
    }

    public void disconnect() {

        WebSocket currentSocket;

        synchronized (lock) {

            paired = false;

            currentSocket = socket;
            socket = null;

            listener = null;
        }

        if (currentSocket != null) {

            currentSocket.close(
                1000,
                "User disconnected"
            );
        }
    }
}
