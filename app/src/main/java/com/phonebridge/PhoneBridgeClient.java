
package com.phonebridge;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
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

    private static final int MAX_FRAME_SIZE =
        2 * 1024 * 1024;

    private static final int MAX_MESSAGE_SIZE = 4096;

    private static final long MAX_OUTGOING_QUEUE_SIZE =
        4L * 1024 * 1024;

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
        store.setCertificateEntry("phonebridge", certificate);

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
            new javax.net.ssl.TrustManager[]{trustManager},
            null
        );

        client = new OkHttpClient.Builder()
            .sslSocketFactory(
                sslContext.getSocketFactory(),
                trustManager
            )
            .hostnameVerifier((hostname, session) -> {

                try {
                    Certificate[] peerCertificates =
                        session.getPeerCertificates();

                    if (peerCertificates.length == 0) {
                        return false;
                    }

                    byte[] peerDigest =
                        MessageDigest.getInstance("SHA-256")
                            .digest(peerCertificates[0].getEncoded());

                    StringBuilder peerFingerprint =
                        new StringBuilder();

                    for (byte b : peerDigest) {
                        peerFingerprint.append(
                            String.format("%02x", b & 0xff)
                        );
                    }

                    return FINGERPRINT.equals(
                        peerFingerprint.toString()
                    );

                } catch (Exception error) {
                    return false;
                }
            })
            .build();
    }

    private boolean isValidServerMessage(String type) {

        return "SERVER_INFO".equals(type) ||
               "PAIR_PENDING".equals(type) ||
               "PAIR_APPROVED".equals(type) ||
               "PAIR_REJECTED".equals(type) ||
               "SESSION_READY".equals(type) ||
               "DISCONNECT".equals(type) ||
               "CONTROL_TAP".equals(type) ||
               "CONTROL_SWIPE".equals(type);
    }

    private double readCoordinate(
        JSONObject message,
        String key
    ) throws JSONException {

        Object value = message.get(key);

        if (!(value instanceof Number)) {
            throw new JSONException("Invalid coordinate");
        }

        double coordinate = ((Number) value).doubleValue();

        if (!Double.isFinite(coordinate) ||
            coordinate < 0.0 ||
            coordinate > 1.0) {

            throw new JSONException("Coordinate out of range");
        }

        return coordinate;
    }

    private boolean handleControlMessage(
        JSONObject message,
        String type
    ) throws JSONException {

        if ("CONTROL_TAP".equals(type)) {

            float x = (float) readCoordinate(message, "x");
            float y = (float) readCoordinate(message, "y");

            return PhoneBridgeAccessibilityService.dispatchTap(
                x,
                y
            );
        }

        if ("CONTROL_SWIPE".equals(type)) {

            float startX = (float) readCoordinate(
                message,
                "start_x"
            );

            float startY = (float) readCoordinate(
                message,
                "start_y"
            );

            float endX = (float) readCoordinate(
                message,
                "end_x"
            );

            float endY = (float) readCoordinate(
                message,
                "end_y"
            );

            Object durationValue =
                message.get("duration_ms");

            if (!(durationValue instanceof Number)) {
                throw new JSONException("Invalid swipe duration");
            }

            Number number = (Number) durationValue;
            double durationDouble = number.doubleValue();

            if (!Double.isFinite(durationDouble) ||
                durationDouble != Math.rint(durationDouble) ||
                durationDouble < 100 ||
                durationDouble > 1500) {

                throw new JSONException("Invalid swipe duration");
            }

            long duration = (long) durationDouble;

            return PhoneBridgeAccessibilityService.dispatchSwipe(
                startX,
                startY,
                endX,
                endY,
                duration
            );
        }

        return false;
    }

    public synchronized void connect(
        String ip,
        String pairingCode,
        MessageListener messageListener
    ) {

        if (socket != null) {
            if (messageListener != null) {
                messageListener.onError(
                    "A connection is already active"
                );
            }
            return;
        }

        if (ip == null ||
            !IPV4_PATTERN.matcher(ip).matches()) {

            if (messageListener != null) {
                messageListener.onError("Invalid IPv4 address");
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

                    MessageListener currentListener = listener;

                    if (currentListener != null) {
                        currentListener.onConnected();
                    }

                    JSONObject pairing = new JSONObject();

                    try {
                        pairing.put("type", "PAIR_REQUEST");
                        pairing.put("version", PROTOCOL_VERSION);
                        pairing.put("code", pairingCode);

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

                        if (text == null ||
                            text.getBytes(StandardCharsets.UTF_8).length
                                > MAX_MESSAGE_SIZE) {

                            throw new JSONException(
                                "Message too large"
                            );
                        }

                        JSONObject message = new JSONObject(text);

                        if (message.getInt("version")
                                != PROTOCOL_VERSION) {

                            throw new JSONException(
                                "Unsupported protocol version"
                            );
                        }

                        String type = message.getString("type");

                        if (!isValidServerMessage(type)) {

                            throw new JSONException(
                                "Unknown server message"
                            );
                        }

                        if ("CONTROL_TAP".equals(type) ||
                            "CONTROL_SWIPE".equals(type)) {

                            if (!paired) {
                                throw new JSONException(
                                    "Control before pairing"
                                );
                            }

                            boolean dispatched =
                                handleControlMessage(message, type);

                            if (!dispatched) {

                                android.util.Log.w(
                                    "PHONE_BRIDGE",
                                    "Touch control unavailable or not enabled"
                                );
                            }

                            return;
                        }

                        if ("SESSION_READY".equals(type)) {
                            paired = true;
                        }

                        if ("PAIR_REJECTED".equals(type) ||
                            "DISCONNECT".equals(type)) {

                            paired = false;
                        }

                        MessageListener currentListener = listener;

                        if (currentListener != null) {
                            currentListener.onMessage(message);
                        }

                    } catch (JSONException error) {

                        android.util.Log.e(
                            "PHONE_BRIDGE",
                            "Invalid server message",
                            error
                        );

                        webSocket.close(
                            1002,
                            "Protocol error"
                        );
                    }
                }

                @Override
                public void onFailure(
                    WebSocket webSocket,
                    Throwable error,
                    Response response
                ) {

                    if (socket == webSocket) {

                        paired = false;
                        socket = null;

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
                }

                @Override
                public void onClosed(
                    WebSocket webSocket,
                    int code,
                    String reason
                ) {

                    if (socket == webSocket) {

                        paired = false;
                        socket = null;

                        MessageListener currentListener = listener;

                        if (currentListener != null) {
                            currentListener.onDisconnected();
                        }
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

        WebSocket currentSocket = socket;

        if (currentSocket == null || !paired) {
            return false;
        }

        try {

            JSONObject message = new JSONObject();

            message.put("type", type);
            message.put("version", PROTOCOL_VERSION);

            if (data != null) {

                java.util.Iterator<String> keys = data.keys();

                while (keys.hasNext()) {

                    String key = keys.next();

                    if ("type".equals(key) ||
                        "version".equals(key)) {
                        continue;
                    }

                    message.put(key, data.get(key));
                }
            }

            String encoded = message.toString();

            if (encoded.getBytes(StandardCharsets.UTF_8).length
                    > MAX_MESSAGE_SIZE) {
                return false;
            }

            return currentSocket.send(encoded);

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

        long queuedBytes = currentSocket.queueSize();

        if (queuedBytes + jpegFrame.length >
                MAX_OUTGOING_QUEUE_SIZE) {
            return false;
        }

        return currentSocket.send(ByteString.of(jpegFrame));
    }

    private void reportError(String error) {

        MessageListener currentListener = listener;

        if (currentListener != null) {
            currentListener.onError(error);
        }
    }

    public synchronized void disconnect() {

        paired = false;

        WebSocket currentSocket = socket;
        socket = null;

        if (currentSocket != null) {
            currentSocket.close(
                1000,
                "User disconnected"
            );
        }

        listener = null;
    }
}
