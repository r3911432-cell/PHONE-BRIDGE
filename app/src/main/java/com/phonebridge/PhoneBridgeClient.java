
package com.phonebridge;

import android.content.Context;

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

    private static final String FINGERPRINT =
        "f655bf2f3816eb3636753257b0a6e50fdffe6a811f14f243e3ef643aff5ef744";

    private final OkHttpClient client;
    private WebSocket socket;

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
        WebSocketListener listener
    ) {
        Request request = new Request.Builder()
            .url("wss://" + ip + ":8765")
            .build();

        socket = client.newWebSocket(request, listener);
    }

    public void disconnect() {
        if (socket != null) {
            socket.close(1000, "User disconnected");
            socket = null;
        }
    }
}
