
package com.phonebridge;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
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
        "phone_bridge_service";

    private static final int NOTIFICATION_ID = 1001;

    private PhoneBridgeClient bridgeClient;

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
            stopSelf();
            return START_NOT_STICKY;
        }

        String action = intent.getAction();

        if (ACTION_DISCONNECT.equals(action)) {
            disconnectClient();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        if (ACTION_CONNECT.equals(action)) {

            String ip = intent.getStringExtra(EXTRA_IP);
            String code = intent.getStringExtra(EXTRA_CODE);

            if (ip == null || code == null) {
                sendStatus("اطلاعات اتصال ناقص است", 0);
                stopSelf();
                return START_NOT_STICKY;
            }

            startForeground(
                NOTIFICATION_ID,
                createNotification("در حال اتصال...")
            );

            connectClient(ip, code);
        }

        return START_NOT_STICKY;
    }

    private void connectClient(String ip, String code) {

        disconnectClient();

        try {

            bridgeClient = new PhoneBridgeClient(this);

            PhoneBridgeClient currentClient = bridgeClient;

            currentClient.connect(
                ip,
                code,
                new PhoneBridgeClient.MessageListener() {

                    @Override
                    public void onConnected() {
                        sendStatus(
                            "ارتباط اولیه برقرار شد",
                            1
                        );
                    }

                    @Override
                    public void onMessage(JSONObject message) {

                        String type = message.optString(
                            "type", ""
                        );

                        switch (type) {

                            case "PAIR_PENDING":
                                sendStatus(
                                    "منتظر تأیید ویندوز...",
                                    1
                                );
                                break;

                            case "SESSION_READY":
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
                                disconnectClient();
                                break;
                        }
                    }

                    @Override
                    public void onError(String error) {
                        sendStatus(
                            "خطا: " + error,
                            0
                        );
                    }

                    @Override
                    public void onDisconnected() {
                        sendStatus(
                            "اتصال قطع شد",
                            0
                        );
                    }
                }
            );

        } catch (Exception error) {

            sendStatus(
                "خطا در راه‌اندازی: " +
                error.getMessage(),
                0
            );

            disconnectClient();
        }
    }

    private void disconnectClient() {

        PhoneBridgeClient oldClient = bridgeClient;
        bridgeClient = null;

        if (oldClient != null) {
            oldClient.disconnect();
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

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {

            NotificationChannel channel =
                new NotificationChannel(
                    CHANNEL_ID,
                    "PHONE BRIDGE",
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

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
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
        disconnectClient();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
