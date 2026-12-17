package com.phonebridge;

import android.content.Context;

import java.io.InputStream;
import java.security.KeyStore;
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

    private final OkHttpClient client;
    private WebSocket socket;

    public PhoneBridgeClient(Context context) throws Exception {

        CertificateFactory factory =
                CertificateFactory.getInstance("X.509");

        InputStream input = context.getAssets()
                .open("server.crt");

        Certificate certificate;

        try {
            certificate = factory.generateCertificate(input);
        } finally {
            input.close();
        }

        KeyStore store = KeyStore.getInstance(
                KeyStore.getDefaultType());

        store.load(null, null);
        store.setCertificateEntry("phonebridge", certificate);

        TrustManagerFactory trustFactory =
                TrustManagerFactory.getInstance(
                        TrustManagerFactory.getDefaultAlgorithm());

        trustFactory.init(store);

        X509TrustManager trustManager =
                (X509TrustManager) trustFactory.getTrustManagers()[0];

        SSLContext sslContext = SSLContext.getInstance("TLS");
        sslContext.init(null,
                new javax.net.ssl.TrustManager[]{trustManager},
                null);

        client = new OkHttpClient.Builder()
                .sslSocketFactory(
                        sslContext.getSocketFactory(),
                        trustManager)
                .build();
    }

    public void connect(
            String ip,
            WebSocketListener listener) {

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
