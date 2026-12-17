
package com.phonebridge;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import org.json.JSONObject;

public class ScreenCaptureService extends Service {

    public static final String ACTION_CONNECT =
        "com.phonebridge.CONNECT";

    public static final String ACTION_DISCONNECT =
        "com.phonebridge.DISCONNECT";

    public static final String ACTION_STATUS =
        "com.phonebridge.STATUS";

    public static final String EXTRA_IP = "ip";
    public static final String EXTRA_CODE = "code";
    public static final String EXTRA_MESSAGE = "message";
    public static final String EXTRA_COLOR = "color";

    private static final String CHANNEL_ID =
        "phone_bridge_connection";

    private static final int NOTIFICATION_ID = 1001;

    private static volatile boolean connected = false;
    private static volatile boolean connecting = false;

    private volatile PhoneBridgeClient bridgeClient;
    private volatile boolean stopping = false;

    private volatile int connectionStartId = 0;

    public static boolean isConnected() {
        return connected;
    }

    public static boolean isConnecting() {
        return connecting;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(
        Intent intent,
        int flags,
        int startId
    ) {

        if (intent == null) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }

        String action = intent.getAction();

        if (ACTION_DISCONNECT.equals(action)) {

            stopping = true;
            connected = false;
            connecting = false;

            disconnectClient();

            stopForeground(true);
            stopSelf(startId);

            sendStatus("اتصال قطع شد", 0);

            return START_NOT_STICKY;
        }

        if (!ACTION_CONNECT.equals(action)) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }

        if (connecting || connected) {
            sendStatus(
                "اتصال یا درخواست اتصال از قبل فعال است",
                1
            );

            return START_NOT_STICKY;
        }

        String ip = intent.getStringExtra(EXTRA_IP);
        String code = intent.getStringExtra(EXTRA_CODE);

        if (ip == null || code == null ||
            !code.matches("\\d{6}")) {

            sendStatus("اطلاعات اتصال نامعتبر است", 0);
            stopSelf(startId);

            return START_NOT_STICKY;
        }

        stopping = false;
        connected = false;
        connecting = true;

        connectionStartId = startId;

        try {

            startConnectionForeground();
            connectClient(ip, code, startId);

        } catch (Exception error) {

            connected = false;
            connecting = false;
            stopping = true;

            sendStatus(
                "خطا در راه‌اندازی: " +
                (error.getMessage() == null
                    ? "Unknown error"
                    : error.getMessage()),
                0
            );

            disconnectClient();

            stopForeground(true);
            stopSelf(startId);
        }

        return START_NOT_STICKY;
    }

    private void startConnectionForeground() {

        Notification notification =
            createNotification("در حال اتصال...");

        if (Build.VERSION.SDK_INT >= 29) {

            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            );

        } else {

            startForeground(
                NOTIFICATION_ID,
                notification
            );
        }
    }

    private void connectClient(
        String ip,
        String code,
        int startId
    ) {

        disconnectClient();

        PhoneBridgeClient client =
            new PhoneBridgeClient(getApplicationContext());

        bridgeClient = client;

        client.connect(
            ip,
            code,
            new PhoneBridgeClient.MessageListener() {

                @Override
                public void onConnected() {

                    if (!isCurrent(client)) return;

                    sendStatus(
                        "ارتباط اولیه برقرار شد",
                        1
                    );
                }

                @Override
                public void onMessage(JSONObject message) {

                    if (!isCurrent(client)) return;

                    String type =
                        message.optString("type", "");

                    switch (type) {

                        case "PAIR_PENDING":

                            sendStatus(
                                "منتظر تأیید ویندوز...",
                                1
                            );

                            updateNotification(
                                "منتظر تأیید ویندوز..."
                            );

                            break;

                        case "PAIR_APPROVED":

                            sendStatus(
                                "درخواست تأیید شد",
                                1
                            );

                            break;

                        case "SESSION_READY":

                            connected = true;
                            connecting = false;

                            sendStatus(
                                "اتصال برقرار است",
                                2
                            );

                            updateNotification(
                                "اتصال برقرار است"
                            );

                            break;

                        case "PAIR_REJECTED":

                            sendStatus(
                                "درخواست اتصال رد شد",
                                0
                            );

                            finishConnection(client, startId);

                            break;

                        case "DISCONNECT":

                            sendStatus(
                                "سرور اتصال را قطع کرد",
                                0
                            );

                            finishConnection(client, startId);

                            break;
                    }
                }

                @Override
                public void onError(String error) {

                    if (!isCurrent(client)) return;

                    sendStatus(
                        "خطا: " + error,
                        0
                    );

                    finishConnection(client, startId);
                }

                @Override
                public void onDisconnected() {

                    if (!isCurrent(client)) return;

                    sendStatus(
                        "اتصال قطع شد",
                        0
                    );

                    finishConnection(client, startId);
                }
            }
        );
    }

    private boolean isCurrent(PhoneBridgeClient client) {

        return !stopping && bridgeClient == client;
    }

    private void finishConnection(
        PhoneBridgeClient client,
        int startId
    ) {

        if (bridgeClient != client) return;

        stopping = true;
        bridgeClient = null;

        connected = false;
        connecting = false;

        client.disconnect();

        stopForeground(true);

        // Stop only this connection's service start request.
        stopSelf(startId);
    }

    private void disconnectClient() {

        PhoneBridgeClient old = bridgeClient;

        bridgeClient = null;

        if (old != null) {
            old.disconnect();
        }
    }

    private void sendStatus(String message, int color) {

        Intent intent = new Intent(ACTION_STATUS);

        intent.setPackage(getPackageName());

        intent.putExtra(EXTRA_MESSAGE, message);
        intent.putExtra(EXTRA_COLOR, color);

        sendBroadcast(intent);
    }

    private void createNotificationChannel() {

        if (Build.VERSION.SDK_INT >= 26) {

            NotificationChannel channel =
                new NotificationChannel(
                    CHANNEL_ID,
                    "PHONE BRIDGE Connection",
                    NotificationManager.IMPORTANCE_LOW
                );

            channel.setDescription(
                "وضعیت اتصال PHONE BRIDGE"
            );

            NotificationManager manager =
                getSystemService(NotificationManager.class);

            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private Notification createNotification(String message) {

        Notification.Builder builder;

        if (Build.VERSION.SDK_INT >= 26) {

            builder = new Notification.Builder(
                this,
                CHANNEL_ID
            );

        } else {

            builder = new Notification.Builder(this);
        }

        return builder
            .setContentTitle("PHONE BRIDGE")
            .setContentText(message)
            .setSmallIcon(
                android.R.drawable.stat_sys_data_bluetooth
            )
            .setOngoing(true)
            .build();
    }

    private void updateNotification(String message) {

        NotificationManager manager =
            (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);

        if (manager != null) {

            manager.notify(
                NOTIFICATION_ID,
                createNotification(message)
            );
        }
    }

    @Override
    public void onDestroy() {

        stopping = true;

        connected = false;
        connecting = false;

        disconnectClient();

        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
