
package com.phonebridge;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.regex.Pattern;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLContext;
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

    private static final String PREFS_NAME =
        "phone_bridge_settings";

    private static final String FINGERPRINT_PREFIX =
        "trusted_server_fingerprint_";

    public static final String QR_PAYLOAD_PREFIX =
        "PHONE-BRIDGE-CERT-V1:";

    private static final int SERVER_PORT = 8765;

    private static final Pattern IPV4_PATTERN = Pattern.compile(
        "^(25[0-5]|2[0-4][0-9]|1?[0-9]?[0-9])\\." +
        "(25[0-5]|2[0-4][0-9]|1?[0-9]?[0-9])\\." +
        "(25[0-5]|2[0-4][0-9]|1?[0-9]?[0-9])\\." +
        "(25[0-5]|2[0-4][0-9]|1?[0-9]?[0-9])$"
    );

    private static final Pattern FINGERPRINT_PATTERN =
        Pattern.compile("^[0-9a-f]{64}$");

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

    private final Context appContext;

    private final FileTransferManager fileTransferManager;

    private volatile OkHttpClient client;
    private volatile WebSocket socket;
    private volatile MessageListener listener;
    private volatile FileTransferListener fileListener;

    private volatile boolean paired = false;
    private volatile boolean closed = false;

    private volatile String connectedHost;

    public PhoneBridgeClient(Context context) {

        if (context == null) {
            throw new IllegalArgumentException(
                "Context cannot be null"
            );
        }

        Context applicationContext =
            context.getApplicationContext();

        appContext = applicationContext != null
            ? applicationContext
            : context;

        // File transfer engine.
        fileTransferManager = new FileTransferManager(
            appContext,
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
    // QR certificate enrollment
    // --------------------------------------------------

    private static String normalizeFingerprint(String value) {

        if (value == null) {
            return null;
        }

        String normalized = value.trim().toLowerCase(
            java.util.Locale.ROOT
        );

        if (!FINGERPRINT_PATTERN.matcher(normalized).matches()) {
            return null;
        }

        return normalized;
    }

    private static String fingerprintPreferenceKey(String host) {

        return FINGERPRINT_PREFIX + host + "_" + SERVER_PORT;
    }

    public static boolean isValidServerIp(String host) {

        return host != null &&
            IPV4_PATTERN.matcher(host.trim()).matches();
    }

    public static String createQrPayload(String fingerprint) {

        String normalized = normalizeFingerprint(fingerprint);

        if (normalized == null) {
            throw new IllegalArgumentException(
                "Invalid SHA-256 fingerprint"
            );
        }

        return QR_PAYLOAD_PREFIX + normalized;
    }

    public static String readFingerprintFromQr(String payload) {

        if (payload == null) {
            return null;
        }

        String value = payload.trim();

        if (!value.startsWith(QR_PAYLOAD_PREFIX)) {
            return null;
        }

        return normalizeFingerprint(
            value.substring(QR_PAYLOAD_PREFIX.length())
        );
    }

    public static boolean saveTrustedFingerprint(
        Context context,
        String serverIp,
        String qrPayload
    ) {

        if (context == null ||
            !isValidServerIp(serverIp)) {
            return false;
        }

        String fingerprint =
            readFingerprintFromQr(qrPayload);

        if (fingerprint == null) {
            return false;
        }

        Context applicationContext =
            context.getApplicationContext();

        Context safeContext =
            applicationContext != null
                ? applicationContext
                : context;

        SharedPreferences preferences =
            safeContext.getSharedPreferences(
                PREFS_NAME,
                Context.MODE_PRIVATE
            );

        return preferences.edit()
            .putString(
                fingerprintPreferenceKey(serverIp.trim()),
                fingerprint
            )
            .commit();
    }

    public static boolean hasTrustedFingerprint(
        Context context,
        String serverIp
    ) {

        if (context == null ||
            !isValidServerIp(serverIp)) {
            return false;
        }

        Context applicationContext =
            context.getApplicationContext();

        Context safeContext =
            applicationContext != null
                ? applicationContext
                : context;

        SharedPreferences preferences =
            safeContext.getSharedPreferences(
                PREFS_NAME,
                Context.MODE_PRIVATE
            );

        String fingerprint = preferences.getString(
            fingerprintPreferenceKey(serverIp.trim()),
            null
        );

        return normalizeFingerprint(fingerprint) != null;
    }

    public static boolean removeTrustedFingerprint(
        Context context,
        String serverIp
    ) {

        if (context == null ||
            !isValidServerIp(serverIp)) {
            return false;
        }

        Context applicationContext =
            context.getApplicationContext();

        Context safeContext =
            applicationContext != null
                ? applicationContext
                : context;

        SharedPreferences preferences =
            safeContext.getSharedPreferences(
                PREFS_NAME,
                Context.MODE_PRIVATE
            );

        return preferences.edit()
            .remove(
                fingerprintPreferenceKey(serverIp.trim())
            )
            .commit();
    }

    private String loadTrustedFingerprint(String serverIp) {

        SharedPreferences preferences =
            appContext.getSharedPreferences(
                PREFS_NAME,
                Context.MODE_PRIVATE
            );

        return normalizeFingerprint(
            preferences.getString(
                fingerprintPreferenceKey(serverIp),
                null
            )
        );
    }

    // --------------------------------------------------
    // TLS certificate pinning
    // --------------------------------------------------

    private static byte[] decodeFingerprint(String fingerprint)
            throws CertificateException {

        String normalized = normalizeFingerprint(fingerprint);

        if (normalized == null) {
            throw new CertificateException(
                "Invalid trusted certificate fingerprint"
            );
        }

        byte[] result = new byte[32];

        for (int i = 0; i < result.length; i++) {

            int index = i * 2;

            result[i] = (byte) Integer.parseInt(
                normalized.substring(index, index + 2),
                16
            );
        }

        return result;
    }

    private static byte[] certificateFingerprint(
        X509Certificate certificate
    ) throws CertificateException {

        try {

            return MessageDigest.getInstance("SHA-256")
                .digest(certificate.getEncoded());

        } catch (GeneralSecurityException error) {

            throw new CertificateException(
                "Could not calculate certificate fingerprint",
                error
            );
        }
    }

    private static void verifyPinnedCertificate(
        X509Certificate certificate,
        byte[] expectedFingerprint
    ) throws CertificateException {

        if (certificate == null) {
            throw new CertificateException(
                "Server certificate is missing"
            );
        }

        // Reject expired or not-yet-valid certificates.
        certificate.checkValidity();

        // This product currently uses self-signed server certificates.
        try {

            certificate.verify(
                certificate.getPublicKey()
            );

        } catch (GeneralSecurityException error) {

            throw new CertificateException(
                "Server certificate signature is invalid",
                error
            );
        }

        byte[] actualFingerprint =
            certificateFingerprint(certificate);

        // Constant-time fingerprint comparison.
        if (!MessageDigest.isEqual(
            expectedFingerprint,
            actualFingerprint
        )) {

            throw new CertificateException(
                "Server certificate fingerprint does not match " +
                "the QR code trusted for this laptop."
            );
        }
    }

    private OkHttpClient createPinnedClient(
        String expectedFingerprint
    ) throws Exception {

        final byte[] expected =
            decodeFingerprint(expectedFingerprint);

        X509TrustManager trustManager =
            new X509TrustManager() {

                @Override
                public void checkClientTrusted(
                    X509Certificate[] chain,
                    String authType
                ) throws CertificateException {

                    throw new CertificateException(
                        "Client certificates are not accepted"
                    );
                }

                @Override
                public void checkServerTrusted(
                    X509Certificate[] chain,
                    String authType
                ) throws CertificateException {

                    if (chain == null || chain.length == 0) {

                        throw new CertificateException(
                            "Server did not provide a certificate"
                        );
                    }

                    verifyPinnedCertificate(
                        chain[0],
                        expected
                    );
                }

                @Override
                public X509Certificate[] getAcceptedIssuers() {

                    return new X509Certificate[0];
                }
            };

        SSLContext sslContext =
            SSLContext.getInstance("TLS");

        sslContext.init(
            null,
            new javax.net.ssl.TrustManager[]{
                trustManager
            },
            null
        );

        return new OkHttpClient.Builder()

            .sslSocketFactory(
                sslContext.getSocketFactory(),
                trustManager
            )

            // The certificate is self-signed and identifies the
            // server through its QR-confirmed SHA-256 fingerprint.
            // Trust is still enforced by the X509TrustManager above.
            .hostnameVerifier((hostname, session) -> {

                try {

                    java.security.cert.Certificate[] certificates =
                        session.getPeerCertificates();

                    if (certificates.length == 0 ||
                        !(certificates[0] instanceof X509Certificate)) {
                        return false;
                    }

                    verifyPinnedCertificate(
                        (X509Certificate) certificates[0],
                        expected
                    );

                    return true;

                } catch (Exception error) {
                    return false;
                }
            })

            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build();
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

        String host = ip == null ? "" : ip.trim();

        if (!isValidServerIp(host)) {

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
        connectedHost = host;

        // Each laptop has its own certificate fingerprint.
        String expectedFingerprint =
            loadTrustedFingerprint(host);

        if (expectedFingerprint == null) {

            reportError(
                "This laptop has not been trusted yet. " +
                "Scan its PHONE-BRIDGE QR code first."
            );

            return;
        }

        try {

            client = createPinnedClient(
                expectedFingerprint
            );

        } catch (Exception error) {

            reportError(
                "Could not initialize secure connection: " +
                (error.getMessage() == null
                    ? "Unknown TLS error"
                    : error.getMessage())
            );

            return;
        }

        Request request = new Request.Builder()
            .url("wss://" + host + ":" + SERVER_PORT)
            .build();

        OkHttpClient activeClient = client;

        socket = activeClient.newWebSocket(
            request,
            new WebSocketListener() {

                @Override
                public void onOpen(
                    WebSocket webSocket,
                    Response response
                ) {

                    if (socket != webSocket || closed) {

                        webSocket.close(
                            1000,
                            "Cancelled"
                        );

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

                        String detail =
                            error.getMessage() == null
                                ? "Connection failed"
                                : error.getMessage();

                        if (response != null) {
                            detail += " (HTTP " +
                                response.code() + ")";
                        }

                        reportError(detail);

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

        return currentSocket.send(
            ByteString.of(jpegFrame)
        );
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

        OkHttpClient currentClient = client;
        client = null;

        if (currentClient != null) {

            currentClient.dispatcher()
                .executorService()
                .shutdown();

            currentClient.connectionPool().evictAll();
        }

        listener = null;
        fileListener = null;
    }
}
