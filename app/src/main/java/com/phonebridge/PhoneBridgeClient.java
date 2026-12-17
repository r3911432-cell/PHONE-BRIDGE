
package com.phonebridge;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.InputStream;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

public class PhoneBridgeClient {

    private static final int PROTOCOL_VERSION = 1;

    private static final String FINGERPRINT =
        "f655bf2f3816eb3636753257b0a6e50fdffe6a811f14f243e3ef643aff5ef744";

    public interface MessageListener {
        void onMessage(JSONObject message);
        void onError(String error);
        void onConnected();
        void onDisconnected();
    }

    private final OkHttpClient client;
    private WebSocket socket;
    private MessageListener listener;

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
            .build();
    }

    public void connect(
        String ip,
        MessageListener messageListener
    ) {
        listener = messageListener;

        Request request = new Request.Builder()
            .url("wss://" + ip + ":8765")
            .build();

        socket = client.newWebSocket(
            request,
            new WebSocketListener() {

                @Override
                public void onOpen(
                    WebSocket webSocket,
                    okhttp3.Response response
                ) {
                    if (listener != null) {
                        listener.onConnected();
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

                        if (listener != null) {
                            listener.onMessage(message);
                        }

                    } catch (JSONException error) {
                        if (listener != null) {
                            listener.onError(
                                "Invalid server message"
                            );
                        }
                    }
                }

                @Override
                public void onFailure(
                    WebSocket webSocket,
                    Throwable error,
                    okhttp3.Response response
                ) {
                    if (listener != null) {
                        listener.onError(
                            error.getMessage() == null
                                ? "Connection failed"
                                : error.getMessage()
                        );
                    }
                }

                @Override
                public void onClosed(
                    WebSocket webSocket,
                    int code,
                    String reason
                ) {
                    if (listener != null) {
                        listener.onDisconnected();
                    }
                }
            }
        );
    }

    public boolean sendMessage(
        String type,
        JSONObject data
    ) {
        if (socket == null) {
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

                    if (key.equals("type")
                            || key.equals("version")) {
                        continue;
                    }

                    message.put(key, data.get(key));
                }
            }

            return socket.send(message.toString());

        } catch (JSONException error) {
            return false;
        }
    }

    public void disconnect() {
        if (socket != null) {
            socket.close(1000, "User disconnected");
            socket = null;
        }
    }
}
