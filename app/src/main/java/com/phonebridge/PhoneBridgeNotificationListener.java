
package com.phonebridge;

import android.app.Notification;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

public final class PhoneBridgeNotificationListener
        extends NotificationListenerService {

    private static final String TAG = "PHONE_BRIDGE";

    private static final String SETTINGS =
        "phone_bridge_settings";

    private static final String PREF_ENABLED =
        "notification_forwarding_enabled";

    private static final String ACTION_RELAY =
        "com.phonebridge.NOTIFICATION_RELAY";

    private static final String EXTRA_PACKAGE =
        "notification_package";

    private static final String EXTRA_TITLE =
        "notification_title";

    private static final String EXTRA_TEXT =
        "notification_text";

    private static final String EXTRA_TIME =
        "notification_time";

    private volatile boolean listenerConnected = false;

    @Override
    public void onListenerConnected() {

        super.onListenerConnected();

        listenerConnected = true;

        Log.i(
            TAG,
            "Notification listener connected."
        );
    }

    @Override
    public void onListenerDisconnected() {

        listenerConnected = false;

        super.onListenerDisconnected();

        Log.i(
            TAG,
            "Notification listener disconnected."
        );
    }

    @Override
    public void onNotificationPosted(
        StatusBarNotification sbn
    ) {

        if (!listenerConnected || sbn == null) {
            return;
        }

        try {

            // Forwarding is disabled by default.
            SharedPreferences preferences =
                getSharedPreferences(
                    SETTINGS,
                    MODE_PRIVATE
                );

            boolean enabled = preferences.getBoolean(
                PREF_ENABLED,
                false
            );

            if (!enabled) {
                return;
            }

            // Ignore notifications created by PHONE BRIDGE.
            if (getPackageName().equals(sbn.getPackageName())) {
                return;
            }

            Notification notification =
                sbn.getNotification();

            if (notification == null) {
                return;
            }

            int flags = notification.flags;

            // Ignore grouped summary notifications.
            if (
                (flags & Notification.FLAG_GROUP_SUMMARY) != 0
            ) {
                return;
            }

            // Ignore ongoing notifications.
            if (
                (flags & Notification.FLAG_ONGOING_EVENT) != 0
            ) {
                return;
            }

            Bundle extras = notification.extras;

            if (extras == null) {
                return;
            }

            CharSequence titleValue =
                extras.getCharSequence(
                    Notification.EXTRA_TITLE
                );

            CharSequence textValue =
                extras.getCharSequence(
                    Notification.EXTRA_TEXT
                );

            if (textValue == null) {

                textValue = extras.getCharSequence(
                    Notification.EXTRA_BIG_TEXT
                );
            }

            String packageName = sbn.getPackageName();

            String title = titleValue == null
                ? ""
                : titleValue.toString().trim();

            String text = textValue == null
                ? ""
                : textValue.toString().trim();

            // Do not forward empty notifications.
            if (title.isEmpty() && text.isEmpty()) {
                return;
            }

            // Keep notification messages bounded.
            if (title.length() > 200) {
                title = title.substring(0, 200);
            }

            if (text.length() > 1200) {
                text = text.substring(0, 1200);
            }

            Intent intent = new Intent(
                ACTION_RELAY
            );

            intent.setPackage(
                getPackageName()
            );

            intent.putExtra(
                EXTRA_PACKAGE,
                packageName
            );

            intent.putExtra(
                EXTRA_TITLE,
                title
            );

            intent.putExtra(
                EXTRA_TEXT,
                text
            );

            intent.putExtra(
                EXTRA_TIME,
                sbn.getPostTime()
            );

            sendBroadcast(intent);

        } catch (Exception error) {

            Log.e(
                TAG,
                "Notification processing failed.",
                error
            );
        }
    }

    @Override
    public void onDestroy() {

        listenerConnected = false;

        super.onDestroy();
    }
}
