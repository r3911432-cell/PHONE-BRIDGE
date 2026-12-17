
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

public class PhoneBridgeClient {

    private static final int PROTOCOL_VERSION = 1;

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

    private WebSocket socket;
    private MessageListener listener;

    private volatile boolean paired = false;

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
            actual.append(String.format("%02x", b & 0xff));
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

        SSLContext sslContext = SSLContext.getInstance("TLS");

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
            .build();
    }

    public void connect(
        String ip,
        String pairingCode,
        MessageListener messageListener
    ) {

        if (socket != null) {
            if (listener != null) {
                listener.onError(
                    "A connection is already active"
                );
            }
            return;
        }

        if (ip == null || !IPV4_PATTERN.matcher(ip).matches()) {
            if (messageListener != null) {
                messageListener.onError(
                    "Invalid IPv4 address"
                );
            }
            return;
        }

        if (pairingCode == null ||
            !pairingCode.matches("\\d{6}")) {

            if (messageListener != null) {
                messageListener.onError(
                    "Pairing code must contain 6 digits"
                );
            }
            return;
        }

        listener = messageListener;
        paired = false;

        Request request = new Request.Builder()
            .url("wss://" + ip + ":8765")
            .build();

        socket = client.newWebSocket(
            request,
            new WebSocketListener() {

                @Override
                public void onOpen(
                    WebSocket webSocket,
                    Response response
                ) {

                    if (listener != null) {
                        listener.onConnected();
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

                    try {
                        JSONObject message =
                            new JSONObject(text);

                        if (message.optInt("version", -1)
                                != PROTOCOL_VERSION) {

                            throw new JSONException(
                                "Unsupported protocol version"
                            );
                        }

                        String type =
                            message.optString("type", "");

                        if ("SESSION_READY".equals(type)) {
                            paired = true;
                        }

                        if ("PAIR_REJECTED".equals(type)) {
                            paired = false;
                        }

                        if (listener != null) {
                            listener.onMessage(message);
                        }

                    } catch (JSONException error) {
                        reportError(
                            "Invalid server message"
                        );
                    }
                }

                @Override
                public void onFailure(
                    WebSocket webSocket,
                    Throwable error,
                    Response response
                ) {

                    paired = false;
                    socket = null;

                    reportError(
                        error.getMessage() == null
                            ? "Connection failed"
                            : error.getMessage()
                    );

                    if (listener != null) {
                        listener.onDisconnected();
                    }
                }

                @Override
                public void onClosed(
                    WebSocket webSocket,
                    int code,
                    String reason
                ) {

                    paired = false;
                    socket = null;

                    if (listener != null) {
                        listener.onDisconnected();
                    }
                }
            }
        );
    }

    public boolean isPaired() {
        return paired;
    }

    public boolean sendMessage(
        String type,
        JSONObject data
    ) {

        if (socket == null || !paired) {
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

            return socket.send(message.toString());

        } catch (JSONException error) {
            return false;
        }
    }

    private void reportError(String error) {
        if (listener != null) {
            listener.onError(error);
        }
    }

    public void disconnect() {

        paired = false;

        if (socket != null) {
            socket.close(
                1000,
                "User disconnected"
            );

            socket = null;
        }
    }
}
