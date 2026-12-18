
package com.phonebridge;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.DisplayMetrics;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

public class ScreenCaptureService extends Service {

    public static final String ACTION_CONNECT =
        "com.phonebridge.CONNECT";

    public static final String ACTION_DISCONNECT =
        "com.phonebridge.DISCONNECT";

    public static final String ACTION_STATUS =
        "com.phonebridge.STATUS";

    public static final String ACTION_START_CAPTURE =
        "com.phonebridge.START_CAPTURE";

    public static final String EXTRA_IP = "ip";
    public static final String EXTRA_CODE = "code";
    public static final String EXTRA_MESSAGE = "message";
    public static final String EXTRA_COLOR = "color";

    public static final String EXTRA_RESULT_CODE =
        "com.phonebridge.RESULT_CODE";

    public static final String EXTRA_RESULT_DATA =
        "com.phonebridge.RESULT_DATA";

    private static final String CHANNEL_ID =
        "phone_bridge_connection";

    private static final int NOTIFICATION_ID = 1001;

    private static final int MAX_FRAME_SIZE =
        2 * 1024 * 1024;

    private static final long FRAME_INTERVAL_MS = 120;

    private static final int JPEG_QUALITY = 45;

    private static volatile boolean connected = false;
    private static volatile boolean connecting = false;

    private volatile PhoneBridgeClient bridgeClient;
    private volatile boolean stopping = false;

    private MediaProjection mediaProjection;
    private MediaProjection.Callback projectionCallback;

    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;

    private HandlerThread captureThread;
    private Handler captureHandler;

    private volatile long lastFrameTime = 0;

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

            stopScreenCapture(true);
            disconnectClient();

            stopForeground(true);
            stopSelf(startId);

            sendStatus("اتصال قطع شد", 0);

            return START_NOT_STICKY;
        }

        if (ACTION_START_CAPTURE.equals(action)) {

            if (!connected || bridgeClient == null) {

                sendStatus(
                    "ابتدا اتصال به لپ‌تاپ را برقرار کنید",
                    0
                );

                return START_NOT_STICKY;
            }

            int resultCode = intent.getIntExtra(
                EXTRA_RESULT_CODE,
                0
            );

            Intent resultData;

            if (Build.VERSION.SDK_INT >= 33) {

                resultData = intent.getParcelableExtra(
                    EXTRA_RESULT_DATA,
                    Intent.class
                );

            } else {

                resultData = (Intent) intent.getParcelableExtra(
                    EXTRA_RESULT_DATA
                );
            }

            if (resultCode != android.app.Activity.RESULT_OK ||
                resultData == null) {

                sendStatus(
                    "مجوز ضبط صفحه معتبر نیست",
                    0
                );

                return START_NOT_STICKY;
            }

            startScreenCapture(resultCode, resultData);

            return START_NOT_STICKY;
        }

        if (!ACTION_CONNECT.equals(action)) {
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

        try {

            startConnectionForeground();
            connectClient(ip, code, startId);

        } catch (Exception error) {

            connected = false;
            connecting = false;
            stopping = true;

            sendStatus(
                "خطا در راه‌اندازی: " +
                error.getMessage(),
                0
            );

            stopScreenCapture(true);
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

    private void startCaptureForeground() {

        Notification notification =
            createNotification("در حال نمایش صفحه گوشی...");

        if (Build.VERSION.SDK_INT >= 29) {

            int serviceTypes =
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE |
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;

            startForeground(
                NOTIFICATION_ID,
                notification,
                serviceTypes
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
    ) throws Exception {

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

        stopScreenCapture(true);

        client.disconnect();

        stopForeground(true);
        stopSelf(startId);
    }

    private void startScreenCapture(
        int resultCode,
        Intent resultData
    ) {

        if (mediaProjection != null) {

            sendStatus(
                "نمایش صفحه از قبل فعال است",
                1
            );

            return;
        }

        try {

            startCaptureForeground();

            MediaProjectionManager manager =
                (MediaProjectionManager)
                    getSystemService(
                        Context.MEDIA_PROJECTION_SERVICE
                    );

            if (manager == null) {
                throw new IllegalStateException(
                    "MediaProjection is unavailable"
                );
            }

            mediaProjection = manager.getMediaProjection(
                resultCode,
                resultData
            );

            if (mediaProjection == null) {
                throw new IllegalStateException(
                    "Could not create MediaProjection"
                );
            }

            DisplayMetrics metrics =
                getResources().getDisplayMetrics();

            int width = metrics.widthPixels;
            int height = metrics.heightPixels;
            int density = metrics.densityDpi;

            captureThread = new HandlerThread(
                "PhoneBridgeCapture"
            );

            captureThread.start();

            captureHandler = new Handler(
                captureThread.getLooper()
            );

            imageReader = ImageReader.newInstance(
                width,
                height,
                PixelFormat.RGBA_8888,
                2
            );

            projectionCallback =
                new MediaProjection.Callback() {

                    @Override
                    public void onStop() {

                        stopScreenCapture(false);

                        sendStatus(
                            "ضبط صفحه متوقف شد",
                            1
                        );

                        updateNotification(
                            "اتصال برقرار است"
                        );
                    }
                };

            mediaProjection.registerCallback(
                projectionCallback,
                captureHandler
            );

            imageReader.setOnImageAvailableListener(
                reader -> processLatestFrame(reader),
                captureHandler
            );

            virtualDisplay =
                mediaProjection.createVirtualDisplay(
                    "PHONE-BRIDGE-Screen",
                    width,
                    height,
                    density,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    imageReader.getSurface(),
                    null,
                    captureHandler
                );

            lastFrameTime = 0;

            sendStatus(
                "نمایش صفحه فعال شد",
                2
            );

            updateNotification(
                "در حال نمایش صفحه گوشی..."
            );

        } catch (Exception error) {

            stopScreenCapture(true);

            sendStatus(
                "خطا در شروع ضبط صفحه: " +
                (error.getMessage() == null
                    ? "Unknown error"
                    : error.getMessage()),
                1
            );

            updateNotification(
                "اتصال برقرار است"
            );
        }
    }

    private void processLatestFrame(ImageReader reader) {

        Image image = null;
        Bitmap bitmap = null;
        Bitmap outputBitmap = null;
        ByteArrayOutputStream output = null;

        try {

            image = reader.acquireLatestImage();

            if (image == null) return;

            long now = System.currentTimeMillis();

            if (now - lastFrameTime < FRAME_INTERVAL_MS) {
                return;
            }

            lastFrameTime = now;

            PhoneBridgeClient client = bridgeClient;

            if (!connected || client == null || stopping) {
                return;
            }

            Image.Plane[] planes = image.getPlanes();

            if (planes == null || planes.length == 0) {
                return;
            }

            Image.Plane plane = planes[0];

            ByteBuffer buffer = plane.getBuffer();

            int width = image.getWidth();
            int height = image.getHeight();

            int pixelStride = plane.getPixelStride();
            int rowStride = plane.getRowStride();

            int rowPadding =
                rowStride - pixelStride * width;

            int paddedWidth =
                width + rowPadding / pixelStride;

            Bitmap paddedBitmap = Bitmap.createBitmap(
                paddedWidth,
                height,
                Bitmap.Config.ARGB_8888
            );

            buffer.rewind();
            paddedBitmap.copyPixelsFromBuffer(buffer);

            if (paddedWidth != width) {

                bitmap = Bitmap.createBitmap(
                    paddedBitmap,
                    0,
                    0,
                    width,
                    height
                );

                paddedBitmap.recycle();

            } else {

                bitmap = paddedBitmap;
            }

            outputBitmap = bitmap;

            int maxDimension = 1600;

            if (width > maxDimension ||
                height > maxDimension) {

                float scale = Math.min(
                    (float) maxDimension / width,
                    (float) maxDimension / height
                );

                int scaledWidth = Math.max(
                    1,
                    Math.round(width * scale)
                );

                int scaledHeight = Math.max(
                    1,
                    Math.round(height * scale)
                );

                outputBitmap = Bitmap.createScaledBitmap(
                    bitmap,
                    scaledWidth,
                    scaledHeight,
                    true
                );

                if (outputBitmap != bitmap) {
                    bitmap.recycle();
                }
            }

            output = new ByteArrayOutputStream();

            outputBitmap.compress(
                Bitmap.CompressFormat.JPEG,
                JPEG_QUALITY,
                output
            );

            byte[] jpegData = output.toByteArray();

            if (jpegData.length > MAX_FRAME_SIZE) {
                return;
            }

            if (bridgeClient == client &&
                connected &&
                !stopping) {

                client.sendFrame(jpegData);
            }

        } catch (Exception error) {

            sendStatus(
                "خطا در پردازش تصویر: " +
                (error.getMessage() == null
                    ? "Unknown error"
                    : error.getMessage()),
                1
            );

        } finally {

            if (outputBitmap != null &&
                !outputBitmap.isRecycled()) {
                outputBitmap.recycle();
            }

            if (bitmap != null &&
                bitmap != outputBitmap &&
                !bitmap.isRecycled()) {
                bitmap.recycle();
            }

            if (image != null) {
                image.close();
            }

            if (output != null) {
                try {
                    output.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void stopScreenCapture(boolean stopProjection) {

        VirtualDisplay oldDisplay = virtualDisplay;
        virtualDisplay = null;

        if (oldDisplay != null) {
            oldDisplay.release();
        }

        ImageReader oldReader = imageReader;
        imageReader = null;

        if (oldReader != null) {
            oldReader.setOnImageAvailableListener(null, null);
            oldReader.close();
        }

        MediaProjection oldProjection = mediaProjection;
        mediaProjection = null;

        if (oldProjection != null) {

            if (projectionCallback != null) {
                oldProjection.unregisterCallback(
                    projectionCallback
                );
            }

            if (stopProjection) {
                oldProjection.stop();
            }
        }

        projectionCallback = null;

        HandlerThread oldThread = captureThread;
        captureThread = null;
        captureHandler = null;

        if (oldThread != null) {
            oldThread.quitSafely();
        }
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

        stopScreenCapture(true);
        disconnectClient();

        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
