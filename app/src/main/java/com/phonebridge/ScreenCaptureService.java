
package com.phonebridge;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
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

    public static final String ACTION_FILE_SEND =
        "com.phonebridge.FILE_SEND";

    public static final String ACTION_FILE_ACCEPT =
        "com.phonebridge.FILE_ACCEPT";

    public static final String ACTION_FILE_REJECT =
        "com.phonebridge.FILE_REJECT";

    public static final String ACTION_FILE_EVENT =
        "com.phonebridge.FILE_EVENT";

    public static final String ACTION_NOTIFICATION_RELAY =
        "com.phonebridge.NOTIFICATION_RELAY";

    private static final String PREFS_NAME =
        "phone_bridge_settings";

    private static final String PREF_NOTIFICATION_FORWARDING =
        "notification_forwarding_enabled";

    public static final String EXTRA_IP = "ip";
    public static final String EXTRA_CODE = "code";
    public static final String EXTRA_MESSAGE = "message";
    public static final String EXTRA_COLOR = "color";

    public static final String EXTRA_RESULT_CODE =
        "com.phonebridge.RESULT_CODE";

    public static final String EXTRA_RESULT_DATA =
        "com.phonebridge.RESULT_DATA";

    public static final String EXTRA_FILE_ID = "file_id";
    public static final String EXTRA_FILE_NAME = "file_name";
    public static final String EXTRA_FILE_SIZE = "file_size";
    public static final String EXTRA_FILE_MIME = "file_mime";
    public static final String EXTRA_FILE_URI = "file_uri";
    public static final String EXTRA_FILE_TRANSFERRED = "file_transferred";
    public static final String EXTRA_FILE_TOTAL = "file_total";
    public static final String EXTRA_FILE_SENDING = "file_sending";
    public static final String EXTRA_FILE_EVENT_TYPE = "file_event_type";
    public static final String EXTRA_FILE_ERROR = "file_error";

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

    private boolean notificationReceiverRegistered = false;

    private final BroadcastReceiver notificationReceiver =
        new BroadcastReceiver() {

            @Override
            public void onReceive(Context context, Intent intent) {

                if (intent == null ||
                    !ACTION_NOTIFICATION_RELAY.equals(intent.getAction())) {
                    return;
                }

                forwardNotification(intent);
            }
        };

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
        registerNotificationReceiver();
    }

    // --------------------------------------------------
    // Notification forwarding
    // --------------------------------------------------

    private void registerNotificationReceiver() {

        if (notificationReceiverRegistered) {
            return;
        }

        IntentFilter filter = new IntentFilter(
            ACTION_NOTIFICATION_RELAY
        );

        try {

            if (Build.VERSION.SDK_INT >= 33) {

                registerReceiver(
                    notificationReceiver,
                    filter,
                    Context.RECEIVER_NOT_EXPORTED
                );

            } else {

                registerReceiver(
                    notificationReceiver,
                    filter
                );
            }

            notificationReceiverRegistered = true;

        } catch (Exception error) {

            android.util.Log.e(
                "PHONE_BRIDGE",
                "Could not register notification receiver",
                error
            );
        }
    }

    private boolean isNotificationForwardingEnabled() {

        SharedPreferences preferences =
            getSharedPreferences(
                PREFS_NAME,
                Context.MODE_PRIVATE
            );

        return preferences.getBoolean(
            PREF_NOTIFICATION_FORWARDING,
            false
        );
    }

    private void forwardNotification(Intent intent) {

        if (!isNotificationForwardingEnabled()) {
            return;
        }

        PhoneBridgeClient client = bridgeClient;

        if (!connected ||
            stopping ||
            client == null ||
            !client.isPaired()) {
            return;
        }

        // Match the exact extras sent by PhoneBridgeNotificationListener.
        String packageName =
            intent.getStringExtra("notification_package");

        String title =
            intent.getStringExtra("notification_title");

        String text =
            intent.getStringExtra("notification_text");

        long timestamp =
            intent.getLongExtra(
                "notification_time",
                System.currentTimeMillis()
            );

        if (packageName == null ||
            packageName.trim().isEmpty()) {
            return;
        }

        if (title == null) {
            title = "";
        }

        if (text == null) {
            text = "";
        }

        // Keep UTF-8 message size within protocol limits.
        if (packageName.length() > 150) {
            packageName = packageName.substring(0, 150);
        }

        if (title.length() > 150) {
            title = title.substring(0, 150);
        }

        if (text.length() > 500) {
            text = text.substring(0, 500);
        }

        try {

            JSONObject data = new JSONObject();

            data.put("package_name", packageName);
            data.put("title", title);
            data.put("text", text);
            data.put("timestamp", timestamp);

            boolean sent = client.sendMessage(
                "NOTIFICATION",
                data
            );

            if (!sent) {

                android.util.Log.w(
                    "PHONE_BRIDGE",
                    "Notification was not sent"
                );
            }

        } catch (Exception error) {

            android.util.Log.e(
                "PHONE_BRIDGE",
                "Notification forwarding failed",
                error
            );
        }
    }

    // --------------------------------------------------
    // Service commands
    // --------------------------------------------------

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

        // Disconnect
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

        // Send selected file
        if (ACTION_FILE_SEND.equals(action)) {

            Uri fileUri = getFileUri(intent);

            if (!connected || bridgeClient == null) {

                sendStatus(
                    "برای ارسال فایل ابتدا متصل شوید",
                    0
                );

                return START_NOT_STICKY;
            }

            if (fileUri == null) {

                sendFileEvent(
                    "FILE_ERROR",
                    null,
                    null,
                    0,
                    null,
                    0,
                    0,
                    true,
                    "فایل انتخاب‌شده معتبر نیست"
                );

                return START_NOT_STICKY;
            }

            try {

                bridgeClient.sendFile(fileUri);

                sendStatus(
                    "فایل برای ارسال آماده می‌شود",
                    1
                );

            } catch (Exception error) {

                sendFileEvent(
                    "FILE_ERROR",
                    null,
                    null,
                    0,
                    null,
                    0,
                    0,
                    true,
                    error.getMessage()
                );
            }

            return START_NOT_STICKY;
        }

        // Accept incoming file
        if (ACTION_FILE_ACCEPT.equals(action)) {

            String id = intent.getStringExtra(EXTRA_FILE_ID);
            Uri destination = getFileUri(intent);

            if (!connected ||
                bridgeClient == null ||
                id == null ||
                destination == null) {

                sendStatus(
                    "اطلاعات دریافت فایل معتبر نیست",
                    0
                );

                return START_NOT_STICKY;
            }

            boolean accepted =
                bridgeClient.acceptIncomingFile(
                    id,
                    destination
                );

            if (!accepted) {

                sendFileEvent(
                    "FILE_ERROR",
                    id,
                    null,
                    0,
                    null,
                    0,
                    0,
                    false,
                    "تأیید دریافت فایل ناموفق بود"
                );

            } else {

                sendStatus(
                    "دریافت فایل آغاز شد",
                    1
                );
            }

            return START_NOT_STICKY;
        }

        // Reject incoming file
        if (ACTION_FILE_REJECT.equals(action)) {

            String id = intent.getStringExtra(EXTRA_FILE_ID);

            if (bridgeClient != null && id != null) {

                bridgeClient.rejectIncomingFile(id);
            }

            sendStatus(
                "درخواست دریافت فایل رد شد",
                1
            );

            return START_NOT_STICKY;
        }

        // Start screen capture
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

        // Connect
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

    private Uri getFileUri(Intent intent) {

        if (Build.VERSION.SDK_INT >= 33) {

            return intent.getParcelableExtra(
                EXTRA_FILE_URI,
                Uri.class
            );

        } else {

            return intent.getParcelableExtra(
                EXTRA_FILE_URI
            );
        }
    }

    // --------------------------------------------------
    // Foreground notifications
    // --------------------------------------------------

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

    // --------------------------------------------------
    // Connect PhoneBridgeClient
    // --------------------------------------------------

    private void connectClient(
        String ip,
        String code,
        int startId
    ) throws Exception {

        disconnectClient();

        PhoneBridgeClient client =
            new PhoneBridgeClient(getApplicationContext());

        bridgeClient = client;

        // File transfer callbacks
        client.setFileTransferListener(
            new PhoneBridgeClient.FileTransferListener() {

                @Override
                public void onIncomingFileOffer(
                    String id,
                    String name,
                    long size,
                    String mimeType
                ) {

                    if (!isCurrent(client)) return;

                    sendFileEvent(
                        "FILE_OFFER",
                        id,
                        name,
                        size,
                        mimeType,
                        0,
                        size,
                        false,
                        null
                    );
                }

                @Override
                public void onProgress(
                    String id,
                    long transferred,
                    long total,
                    boolean sending
                ) {

                    if (!isCurrent(client)) return;

                    sendFileEvent(
                        "FILE_PROGRESS",
                        id,
                        null,
                        0,
                        null,
                        transferred,
                        total,
                        sending,
                        null
                    );
                }

                @Override
                public void onCompleted(
                    String id,
                    String name,
                    boolean sending
                ) {

                    if (!isCurrent(client)) return;

                    sendFileEvent(
                        "FILE_COMPLETED",
                        id,
                        name,
                        0,
                        null,
                        0,
                        0,
                        sending,
                        null
                    );
                }

                @Override
                public void onError(String error) {

                    if (!isCurrent(client)) return;

                    sendFileEvent(
                        "FILE_ERROR",
                        null,
                        null,
                        0,
                        null,
                        0,
                        0,
                        false,
                        error
                    );
                }
            }
        );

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
                                "اتصال توسط سرور قطع شد",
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

        sendStatus(
            "اتصال قطع شد",
            0
        );

        stopForeground(true);
        stopSelf(startId);
    }

    // --------------------------------------------------
    // Screen capture
    // --------------------------------------------------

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

    // --------------------------------------------------
    // Process screen frames
    // --------------------------------------------------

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

    // --------------------------------------------------
    // Stop screen capture
    // --------------------------------------------------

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

    // --------------------------------------------------
    // File event broadcasts
    // --------------------------------------------------

    private void sendFileEvent(
        String eventType,
        String id,
        String name,
        long size,
        String mime,
        long transferred,
        long total,
        boolean sending,
        String error
    ) {

        Intent intent = new Intent(ACTION_FILE_EVENT);

        intent.setPackage(getPackageName());

        intent.putExtra(
            EXTRA_FILE_EVENT_TYPE,
            eventType
        );

        if (id != null) {
            intent.putExtra(EXTRA_FILE_ID, id);
        }

        if (name != null) {
            intent.putExtra(EXTRA_FILE_NAME, name);
        }

        if (mime != null) {
            intent.putExtra(EXTRA_FILE_MIME, mime);
        }

        intent.putExtra(EXTRA_FILE_SIZE, size);

        intent.putExtra(
            EXTRA_FILE_TRANSFERRED,
            transferred
        );

        intent.putExtra(
            EXTRA_FILE_TOTAL,
            total
        );

        intent.putExtra(
            EXTRA_FILE_SENDING,
            sending
        );

        if (error != null) {
            intent.putExtra(EXTRA_FILE_ERROR, error);
        }

        sendBroadcast(intent);
    }

    // --------------------------------------------------
    // Client cleanup
    // --------------------------------------------------

    private void disconnectClient() {

        PhoneBridgeClient old = bridgeClient;

        bridgeClient = null;

        if (old != null) {
            old.disconnect();
        }
    }

    // --------------------------------------------------
    // Status broadcasts
    // --------------------------------------------------

    private void sendStatus(String message, int color) {

        Intent intent = new Intent(ACTION_STATUS);

        intent.setPackage(getPackageName());

        intent.putExtra(EXTRA_MESSAGE, message);
        intent.putExtra(EXTRA_COLOR, color);

        sendBroadcast(intent);
    }

    // --------------------------------------------------
    // Notifications
    // --------------------------------------------------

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

    // --------------------------------------------------
    // Destroy
    // --------------------------------------------------

    @Override
    public void onDestroy() {

        stopping = true;

        connected = false;
        connecting = false;

        stopScreenCapture(true);
        disconnectClient();

        if (notificationReceiverRegistered) {

            try {
                unregisterReceiver(notificationReceiver);
            } catch (Exception ignored) {
            }

            notificationReceiverRegistered = false;
        }

        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
