
package com.phonebridge;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.accessibility.AccessibilityEvent;

public final class PhoneBridgeAccessibilityService
        extends AccessibilityService {

    private static volatile PhoneBridgeAccessibilityService instance;

    private final Handler mainHandler =
        new Handler(Looper.getMainLooper());

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Screen contents are not collected.
    }

    @Override
    public void onInterrupt() {
        // No continuous accessibility operation to interrupt.
    }

    @Override
    public void onDestroy() {

        if (instance == this) {
            instance = null;
        }

        super.onDestroy();
    }

    public static boolean isEnabled() {
        return instance != null;
    }

    public static boolean dispatchTap(
            float normalizedX,
            float normalizedY
    ) {

        if (Build.VERSION.SDK_INT < 24) {
            return false;
        }

        if (!isValidCoordinate(normalizedX) ||
            !isValidCoordinate(normalizedY)) {
            return false;
        }

        PhoneBridgeAccessibilityService service = instance;

        if (service == null) {
            return false;
        }

        service.mainHandler.post(() -> {

            try {

                DisplayMetrics metrics =
                    service.getResources().getDisplayMetrics();

                int width = metrics.widthPixels;
                int height = metrics.heightPixels;

                float x = normalizedX * (width - 1);
                float y = normalizedY * (height - 1);

                Path path = new Path();
                path.moveTo(x, y);

                GestureDescription.StrokeDescription stroke =
                    new GestureDescription.StrokeDescription(
                        path,
                        0,
                        70
                    );

                GestureDescription gesture =
                    new GestureDescription.Builder()
                        .addStroke(stroke)
                        .build();

                service.dispatchGesture(
                    gesture,
                    null,
                    service.mainHandler
                );

            } catch (Exception error) {
                android.util.Log.e(
                    "PHONE_BRIDGE",
                    "Touch dispatch failed",
                    error
                );
            }
        });

        return true;
    }

    public static boolean dispatchSwipe(
            float startX,
            float startY,
            float endX,
            float endY,
            long duration
    ) {

        if (Build.VERSION.SDK_INT < 24) {
            return false;
        }

        if (!isValidCoordinate(startX) ||
            !isValidCoordinate(startY) ||
            !isValidCoordinate(endX) ||
            !isValidCoordinate(endY)) {
            return false;
        }

        if (duration < 100 || duration > 1500) {
            return false;
        }

        PhoneBridgeAccessibilityService service = instance;

        if (service == null) {
            return false;
        }

        service.mainHandler.post(() -> {

            try {

                DisplayMetrics metrics =
                    service.getResources().getDisplayMetrics();

                int width = metrics.widthPixels;
                int height = metrics.heightPixels;

                Path path = new Path();

                path.moveTo(
                    startX * (width - 1),
                    startY * (height - 1)
                );

                path.lineTo(
                    endX * (width - 1),
                    endY * (height - 1)
                );

                GestureDescription.StrokeDescription stroke =
                    new GestureDescription.StrokeDescription(
                        path,
                        0,
                        duration
                    );

                GestureDescription gesture =
                    new GestureDescription.Builder()
                        .addStroke(stroke)
                        .build();

                service.dispatchGesture(
                    gesture,
                    null,
                    service.mainHandler
                );

            } catch (Exception error) {

                android.util.Log.e(
                    "PHONE_BRIDGE",
                    "Swipe dispatch failed",
                    error
                );
            }
        });

        return true;
    }

    private static boolean isValidCoordinate(float value) {

        return !Float.isNaN(value) &&
               !Float.isInfinite(value) &&
               value >= 0.0f &&
               value <= 1.0f;
    }
}
