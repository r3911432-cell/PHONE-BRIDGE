
package com.phonebridge;

import android.content.Context;
import android.net.Uri;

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

    public interface FileTransferListener {

        void onIncomingFileOffer(
            String id,
            String name,
            long size,
            String mimeType
        );

        void onProgress(
            String id,
            long transferred,
            long total,
            boolean sending
        );

        void onCompleted(
            String id,
            String name,
            boolean sending
        );

        void onError(String message);
    }

    private final OkHttpClient client;
    private final FileTransferManager fileTransferManager;

    private volatile WebSocket socket;
    private volatile MessageListener listener;
    private volatile FileTransferListener fileListener;

    private volatile boolean paired = false;

    private volatile boolean closed = false;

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

        // File transfer engine.
        fileTransferManager = new FileTransferManager(
            context,
            (type, data) -> sendMessage(type, data),

            new FileTransferManager.Listener() {

                @Override
                public void onIncomingFileOffer(
                    String id,
                    String name,
                    long size,
                    String mimeType
                ) {

                    FileTransferListener current = fileListener;

                    if (current != null) {
                        current.onIncomingFileOffer(
                            id,
                            name,
                            size,
                            mimeType
                        );
                    }
                }

                @Override
                public void onProgress(
                    String id,
                    long transferred,
                    long total,
                    boolean sending
                ) {

                    FileTransferListener current = fileListener;

                    if (current != null) {
                        current.onProgress(
                            id,
                            transferred,
                            total,
                            sending
                        );
                    }
                }

                @Override
                public void onCompleted(
                    String id,
                    String name,
                    boolean sending
                ) {

                    FileTransferListener current = fileListener;

                    if (current != null) {
                        current.onCompleted(
                            id,
                            name,
                            sending
                        );
                    }
                }

                @Override
                public void onError(String message) {

                    FileTransferListener current = fileListener;

                    if (current != null) {
                        current.onError(message);
                    }
                }
            }
        );
    }

    // --------------------------------------------------
    // File transfer public API
    // --------------------------------------------------

    public void setFileTransferListener(
        FileTransferListener fileListener
    ) {

        this.fileListener = fileListener;
    }

    public void sendFile(Uri uri) {

        if (!paired || closed) {

            reportFileError(
                "No active approved connection"
            );

            return;
        }

        fileTransferManager.sendFile(uri);
    }

    public boolean acceptIncomingFile(
        String transferId,
        Uri destination
    ) {

        if (!paired || closed) {
            return false;
        }

        return fileTransferManager.acceptIncomingFile(
            transferId,
            destination
        );
    }

    public boolean rejectIncomingFile(String transferId) {

        if (!paired || closed) {
            return false;
        }

        return fileTransferManager.rejectIncomingFile(
            transferId
        );
    }

    private boolean isFileMessage(String type) {

        return "FILE_OFFER".equals(type) ||
               "FILE_ACCEPT".equals(type) ||
               "FILE_REJECT".equals(type) ||
               "FILE_CHUNK".equals(type) ||
               "FILE_COMPLETE".equals(type) ||
               "FILE_CANCEL".equals(type);
    }

    private void reportFileError(String message) {

        FileTransferListener current = fileListener;

        if (current != null) {
            current.onError(message);
        }
    }

    // --------------------------------------------------
    // Message validation
    // --------------------------------------------------

    private boolean isValidServerMessage(String type) {

        return "SERVER_INFO".equals(type) ||
               "PAIR_PENDING".equals(type) ||
               "PAIR_APPROVED".equals(type) ||
               "PAIR_REJECTED".equals(type) ||
               "SESSION_READY".equals(type) ||
               "DISCONNECT".equals(type) ||
               "CONTROL_TAP".equals(type) ||
               "CONTROL_SWIPE".equals(type) ||
               isFileMessage(type);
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

    // --------------------------------------------------
    // Touch control
    // --------------------------------------------------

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

    // --------------------------------------------------
    // Connection
    // --------------------------------------------------

    public synchronized void connect(
        String ip,
        String pairingCode,
        MessageListener messageListener
    ) {

        if (closed) {
            if (messageListener != null) {
                messageListener.onError("Client is closed");
            }
            return;
        }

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

                    if (socket != webSocket || closed) {
                        webSocket.close(1000, "Cancelled");
                        return;
                    }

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

                    if (socket != webSocket || closed) {
                        return;
                    }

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

                        // Touch commands from Windows.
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

                        // File transfer messages.
                        if (isFileMessage(type)) {

                            if (!paired) {
                                throw new JSONException(
                                    "File transfer before pairing"
                                );
                            }

                            fileTransferManager.onMessage(message);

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

                        if ("DISCONNECT".equals(type)) {
                            disconnect();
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

                        fileTransferManager.close();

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

                        fileTransferManager.close();

                        MessageListener currentListener = listener;

                        if (currentListener != null) {
                            currentListener.onDisconnected();
                        }
                    }
                }
            }
        );
    }

    // --------------------------------------------------
    // Connection state
    // --------------------------------------------------

    public boolean isPaired() {
        return paired;
    }

    // --------------------------------------------------
    // Send JSON messages
    // --------------------------------------------------

    public boolean sendMessage(
        String type,
        JSONObject data
    ) {

        WebSocket currentSocket = socket;

        if (currentSocket == null ||
            !paired ||
            closed) {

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

    // --------------------------------------------------
    // Send JPEG frames
    // --------------------------------------------------

    public boolean sendFrame(byte[] jpegFrame) {

        WebSocket currentSocket = socket;

        if (currentSocket == null ||
            !paired ||
            closed) {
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

    // --------------------------------------------------
    // Errors
    // --------------------------------------------------

    private void reportError(String error) {

        MessageListener currentListener = listener;

        if (currentListener != null) {
            currentListener.onError(error);
        }
    }

    // --------------------------------------------------
    // Disconnect
    // --------------------------------------------------

    public synchronized void disconnect() {

        if (closed) {
            return;
        }

        paired = false;
        closed = true;

        WebSocket currentSocket = socket;
        socket = null;

        fileTransferManager.close();

        if (currentSocket != null) {

            currentSocket.close(
                1000,
                "User disconnected"
            );
        }

        listener = null;
        fileListener = null;
    }
}
