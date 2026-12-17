

package com.phonebridge;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

public class ScreenCaptureService extends Service {

    public static final String ACTION_START =
        "com.phonebridge.START_SERVICE";

    public static final String ACTION_DISCONNECT =
        "com.phonebridge.DISCONNECT";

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

        if (ACTION_START.equals(action)) {
            startForeground(
                NOTIFICATION_ID,
                createNotification()
            );
        }

        return START_NOT_STICKY;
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

    private Notification createNotification() {

        Notification.Builder builder;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }

        return builder
            .setContentTitle("PHONE BRIDGE")
            .setContentText("سرویس در حال اجراست")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setOngoing(true)
            .build();
    }

    private void disconnectClient() {

        if (bridgeClient != null) {
            bridgeClient.disconnect();
            bridgeClient = null;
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
