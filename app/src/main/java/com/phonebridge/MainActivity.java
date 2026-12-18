
package com.phonebridge;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private static final int REQUEST_SCREEN_CAPTURE = 501;
    private static final int REQUEST_NOTIFICATIONS = 502;

    private LinearLayout root;
    private TextView status;
    private TextView detail;
    private TextView touchFeatureDescription;

    private Button connectButton;
    private Button disconnectButton;

    private int blue = Color.rgb(35, 170, 255);
    private int purple = Color.rgb(145, 85, 255);
    private int green = Color.rgb(80, 220, 140);
    private int red = Color.rgb(255, 110, 130);
    private int yellow = Color.rgb(255, 190, 80);

    private boolean receiverRegistered = false;

    private String pendingConnectionIp;
    private String pendingConnectionCode;

    private final BroadcastReceiver statusReceiver =
        new BroadcastReceiver() {

            @Override
            public void onReceive(Context context, Intent intent) {

                if (!ScreenCaptureService.ACTION_STATUS.equals(
                        intent.getAction())) {
                    return;
                }

                String message = intent.getStringExtra(
                        ScreenCaptureService.EXTRA_MESSAGE
                );

                int color = intent.getIntExtra(
                        ScreenCaptureService.EXTRA_COLOR,
                        0
                );

                if (message == null) {
                    message = "وضعیت نامشخص";
                }

                updateStatus(message, color);
            }
        };

    @Override
    protected void onCreate(Bundle savedInstanceState) {

        super.onCreate(savedInstanceState);

        getWindow().setStatusBarColor(Color.rgb(10, 13, 28));
        getWindow().setNavigationBarColor(Color.rgb(10, 13, 28));

        buildInterface();
        registerStatusReceiver();
        refreshConnectionStatus();
        refreshTouchFeature();
    }

    @Override
    protected void onResume() {

        super.onResume();

        refreshTouchFeature();
    }

    private void buildInterface() {

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(10, 13, 28));

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(28), dp(20), dp(25));

        scroll.addView(root);

        TextView logo = text(
                "◈ PHONE BRIDGE",
                27,
                blue
        );

        logo.setTypeface(Typeface.DEFAULT_BOLD);
        logo.setGravity(Gravity.CENTER);
        root.addView(logo);

        TextView subtitle = text(
                "YOUR DEVICES. ONE BRIDGE.",
                11,
                Color.LTGRAY
        );

        subtitle.setGravity(Gravity.CENTER);
        root.addView(subtitle);

        space(30);

        LinearLayout connection = card();

        TextView connectionTitle = text(
                "وضعیت اتصال",
                20,
                Color.WHITE
        );

        connectionTitle.setTypeface(
                null,
                Typeface.BOLD
        );

        connection.addView(connectionTitle);
        spaceIn(connection, 12);

        status = text(
                "● قطع اتصال",
                17,
                red
        );

        connection.addView(status);

        detail = text(
                "هنوز دستگاهی متصل نشده است.",
                13,
                Color.LTGRAY
        );

        LinearLayout.LayoutParams detailParams =
                new LinearLayout.LayoutParams(-1, -2);

        detailParams.topMargin = dp(8);
        detail.setLayoutParams(detailParams);

        connection.addView(detail);

        connectButton = button(
                "اتصال به لپ‌تاپ  +",
                blue
        );

        connectButton.setOnClickListener(
                v -> showPairDialog()
        );

        connection.addView(connectButton);

        disconnectButton = button(
                "قطع اتصال",
                red
        );

        disconnectButton.setOnClickListener(
                v -> disconnect()
        );

        disconnectButton.setVisibility(View.GONE);
        connection.addView(disconnectButton);

        root.addView(connection);

        space(24);

        TextView featuresTitle = text(
                "امکانات اصلی",
                21,
                Color.WHITE
        );

        featuresTitle.setTypeface(
                null,
                Typeface.BOLD
        );

        root.addView(featuresTitle);

        space(12);

        addFeature(
                "▣",
                "نمایش صفحه گوشی",
                "ارسال تصویر زنده به کامپیوتر",
                blue,
                true
        );

        addFeature(
                "⌁",
                "کنترل لمسی",
                "در حال بررسی وضعیت...",
                purple,
                false
        );

        addFeature(
                "♫",
                "انتقال صدا",
                "این قابلیت هنوز آماده نیست",
                blue,
                false
        );

        addFeature(
                "⇄",
                "انتقال فایل",
                "این قابلیت هنوز آماده نیست",
                purple,
                false
        );

        addFeature(
                "♧",
                "اعلان‌ها",
                "این قابلیت هنوز آماده نیست",
                blue,
                false
        );

        space(24);

        TextView footer = text(
                "PHONE BRIDGE • VERSION 1.0",
                11,
                Color.GRAY
        );

        footer.setGravity(Gravity.CENTER);
        root.addView(footer);

        setContentView(scroll);
    }

    // --------------------------------------------------
    // Accessibility status
    // --------------------------------------------------

    private boolean isTouchAccessibilityEnabled() {

        try {

            String enabledServices =
                    Settings.Secure.getString(
                            getContentResolver(),
                            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                    );

            if (enabledServices == null) {
                return false;
            }

            ComponentName component = new ComponentName(
                    this,
                    PhoneBridgeAccessibilityService.class
            );

            String expected = component.flattenToString();

            String[] services = enabledServices.split(":");

            for (String service : services) {

                if (expected.equalsIgnoreCase(service.trim())) {
                    return true;
                }
            }

        } catch (Exception error) {

            android.util.Log.e(
                    "PHONE_BRIDGE",
                    "Could not read accessibility status",
                    error
            );
        }

        return false;
    }

    private void refreshTouchFeature() {

        if (touchFeatureDescription == null) {
            return;
        }

        if (isTouchAccessibilityEnabled()) {

            touchFeatureDescription.setText(
                    "● کنترل لمسی فعال است"
            );

            touchFeatureDescription.setTextColor(green);

        } else {

            touchFeatureDescription.setText(
                    "برای فعال‌سازی دستی، اینجا را لمس کنید"
            );

            touchFeatureDescription.setTextColor(
                    Color.LTGRAY
            );
        }
    }

    private void openAccessibilitySettings() {

        if (isTouchAccessibilityEnabled()) {

            Toast.makeText(
                    this,
                    "سرویس کنترل لمسی فعال است",
                    Toast.LENGTH_SHORT
            ).show();

            return;
        }

        new AlertDialog.Builder(this)
                .setTitle("فعال‌سازی کنترل لمسی")
                .setMessage(
                        "برای کنترل گوشی از طریق PHONE BRIDGE، " +
                        "باید سرویس دسترس‌پذیری را به‌صورت دستی فعال کنید.\n\n" +
                        "این سرویس امکان اجرای لمس و حرکت انگشت را دارد. " +
                        "فقط زمانی فعالش کنید که خودتان با این دسترسی موافق هستید."
                )
                .setPositiveButton(
                        "باز کردن تنظیمات",
                        (dialog, which) -> {

                            try {

                                Intent intent = new Intent(
                                        Settings.ACTION_ACCESSIBILITY_SETTINGS
                                );

                                startActivity(intent);

                            } catch (Exception error) {

                                Toast.makeText(
                                        this,
                                        "باز کردن تنظیمات ناموفق بود",
                                        Toast.LENGTH_LONG
                                ).show();
                            }
                        }
                )
                .setNegativeButton(
                        "فعلاً نه",
                        null
                )
                .show();
    }

    // --------------------------------------------------
    // Status receiver
    // --------------------------------------------------

    private void registerStatusReceiver() {

        IntentFilter filter = new IntentFilter(
                ScreenCaptureService.ACTION_STATUS
        );

        if (Build.VERSION.SDK_INT >= 33) {

            registerReceiver(
                    statusReceiver,
                    filter,
                    Context.RECEIVER_NOT_EXPORTED
            );

        } else {

            registerReceiver(
                    statusReceiver,
                    filter
            );
        }

        receiverRegistered = true;
    }

    private void refreshConnectionStatus() {

        if (ScreenCaptureService.isConnected()) {

            updateStatus(
                    "اتصال برقرار است",
                    2
            );

        } else if (ScreenCaptureService.isConnecting()) {

            updateStatus(
                    "در حال اتصال...",
                    1
            );
        }
    }

    // --------------------------------------------------
    // Pairing
    // --------------------------------------------------

    private void showPairDialog() {

        if (ScreenCaptureService.isConnected() ||
                ScreenCaptureService.isConnecting()) {

            Toast.makeText(
                    this,
                    "اتصال یا درخواست اتصال از قبل فعال است",
                    Toast.LENGTH_SHORT
            ).show();

            return;
        }

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(
                dp(22),
                dp(18),
                dp(22),
                dp(10)
        );

        TextView title = text(
                "جفت‌سازی دستگاه",
                20,
                Color.WHITE
        );

        title.setTypeface(null, Typeface.BOLD);
        layout.addView(title);

        TextView description = text(
                "آدرس IP لپ‌تاپ و کد ۶ رقمی نمایش‌داده‌شده در ویندوز را وارد کنید.",
                14,
                Color.LTGRAY
        );

        description.setPadding(
                0,
                dp(12),
                0,
                dp(15)
        );

        layout.addView(description);

        EditText ipInput = new EditText(this);

        ipInput.setHint(
                "IP لپ‌تاپ، مثال: 192.168.1.104"
        );

        ipInput.setTextColor(Color.WHITE);
        ipInput.setHintTextColor(Color.GRAY);
        ipInput.setTextSize(15);
        ipInput.setSingleLine(true);

        ipInput.setInputType(
                InputType.TYPE_CLASS_TEXT |
                InputType.TYPE_TEXT_VARIATION_URI
        );

        layout.addView(ipInput);

        EditText codeInput = new EditText(this);

        codeInput.setHint("کد ۶ رقمی");
        codeInput.setTextColor(Color.WHITE);
        codeInput.setHintTextColor(Color.GRAY);
        codeInput.setTextSize(24);
        codeInput.setGravity(Gravity.CENTER);

        codeInput.setInputType(
                InputType.TYPE_CLASS_NUMBER
        );

        codeInput.setFilters(new InputFilter[]{
                new InputFilter.LengthFilter(6)
        });

        LinearLayout.LayoutParams codeParams =
                new LinearLayout.LayoutParams(-1, -2);

        codeParams.topMargin = dp(12);
        codeInput.setLayoutParams(codeParams);

        layout.addView(codeInput);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(layout)
                .setNegativeButton(
                        "لغو",
                        (d, w) -> d.dismiss()
                )
                .setPositiveButton("اتصال", null)
                .create();

        dialog.setOnShowListener(d -> {

            Button confirm = dialog.getButton(
                    AlertDialog.BUTTON_POSITIVE
            );

            confirm.setOnClickListener(v -> {

                String ip = ipInput.getText()
                        .toString()
                        .trim();

                String code = codeInput.getText()
                        .toString()
                        .trim();

                if (ip.isEmpty()) {

                    ipInput.setError(
                            "آدرس IP را وارد کنید"
                    );

                    return;
                }

                if (!code.matches("\\d{6}")) {

                    codeInput.setError(
                            "کد باید دقیقاً ۶ رقم باشد"
                    );

                    return;
                }

                dialog.dismiss();
                startConnection(ip, code);
            });
        });

        dialog.show();
    }

    // --------------------------------------------------
    // Notification permission
    // --------------------------------------------------

    private void startConnection(String ip, String code) {

        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED) {

            pendingConnectionIp = ip;
            pendingConnectionCode = code;

            new AlertDialog.Builder(this)
                    .setTitle("اجازه اعلان PHONE BRIDGE")
                    .setMessage(
                        "برای نمایش وضعیت اتصال و فعالیت سرویس، " +
                        "اجازه ارسال اعلان لازم است. " +
                        "بدون این اجازه نیز می‌توانید اتصال را ادامه دهید."
                    )
                    .setPositiveButton(
                        "اجازه و ادامه",
                        (dialog, which) -> {

                            requestPermissions(
                                new String[]{
                                    Manifest.permission.POST_NOTIFICATIONS
                                },
                                REQUEST_NOTIFICATIONS
                            );
                        }
                    )
                    .setNegativeButton(
                        "بدون اعلان ادامه بده",
                        (dialog, which) ->
                            startPendingConnection()
                    )
                    .setOnCancelListener(
                        dialog -> clearPendingConnection()
                    )
                    .show();

            return;
        }

        startConnectionService(ip, code);
    }

    private void startPendingConnection() {

        String ip = pendingConnectionIp;
        String code = pendingConnectionCode;

        clearPendingConnection();

        if (ip == null || code == null) {
            return;
        }

        startConnectionService(ip, code);
    }

    private void clearPendingConnection() {

        pendingConnectionIp = null;
        pendingConnectionCode = null;
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            String[] permissions,
            int[] grantResults
    ) {

        super.onRequestPermissionsResult(
                requestCode,
                permissions,
                grantResults
        );

        if (requestCode != REQUEST_NOTIFICATIONS) {
            return;
        }

        boolean granted =
                grantResults.length > 0 &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED;

        if (!granted) {

            Toast.makeText(
                    this,
                    "بدون اجازه اعلان ادامه می‌دهیم. " +
                    "وضعیت سرویس ممکن است فقط در Task Manager دیده شود.",
                    Toast.LENGTH_LONG
            ).show();
        }

        startPendingConnection();
    }

    // --------------------------------------------------
    // Connection service
    // --------------------------------------------------

    private void startConnectionService(
            String ip,
            String code
    ) {

        Intent intent = new Intent(
                this,
                ScreenCaptureService.class
        );

        intent.setAction(
                ScreenCaptureService.ACTION_CONNECT
        );

        intent.putExtra(
                ScreenCaptureService.EXTRA_IP,
                ip
        );

        intent.putExtra(
                ScreenCaptureService.EXTRA_CODE,
                code
        );

        updateStatus(
                "در حال اتصال...",
                1
        );

        connectButton.setEnabled(false);

        try {

            if (Build.VERSION.SDK_INT >= 26) {

                startForegroundService(intent);

            } else {

                startService(intent);
            }

        } catch (Exception error) {

            connectButton.setEnabled(true);

            updateStatus(
                    "خطا در شروع سرویس",
                    0
            );

            Toast.makeText(
                    this,
                    error.getMessage(),
                    Toast.LENGTH_LONG
            ).show();
        }
    }

    // --------------------------------------------------
    // Screen capture
    // --------------------------------------------------

    private void requestScreenCapture() {

        if (!ScreenCaptureService.isConnected()) {

            Toast.makeText(
                    this,
                    "ابتدا به لپ‌تاپ متصل شوید",
                    Toast.LENGTH_SHORT
            ).show();

            return;
        }

        try {

            MediaProjectionManager manager =
                    (MediaProjectionManager)
                    getSystemService(
                            Context.MEDIA_PROJECTION_SERVICE
                    );

            if (manager == null) {

                Toast.makeText(
                        this,
                        "سرویس ضبط صفحه در دسترس نیست",
                        Toast.LENGTH_LONG
                ).show();

                return;
            }

            Intent captureIntent =
                    manager.createScreenCaptureIntent();

            startActivityForResult(
                    captureIntent,
                    REQUEST_SCREEN_CAPTURE
            );

        } catch (Exception error) {

            Toast.makeText(
                    this,
                    "خطا: " + error.getMessage(),
                    Toast.LENGTH_LONG
            ).show();
        }
    }

    @Override
    protected void onActivityResult(
            int requestCode,
            int resultCode,
            Intent data
    ) {

        super.onActivityResult(
                requestCode,
                resultCode,
                data
        );

        if (requestCode != REQUEST_SCREEN_CAPTURE) {
            return;
        }

        if (resultCode != RESULT_OK || data == null) {

            Toast.makeText(
                    this,
                    "مجوز نمایش صفحه صادر نشد",
                    Toast.LENGTH_SHORT
            ).show();

            return;
        }

        if (!ScreenCaptureService.isConnected()) {

            Toast.makeText(
                    this,
                    "اتصال به لپ‌تاپ قطع شده است",
                    Toast.LENGTH_LONG
            ).show();

            return;
        }

        Intent serviceIntent = new Intent(
                this,
                ScreenCaptureService.class
        );

        serviceIntent.setAction(
                ScreenCaptureService.ACTION_START_CAPTURE
        );

        serviceIntent.putExtra(
                ScreenCaptureService.EXTRA_RESULT_CODE,
                resultCode
        );

        serviceIntent.putExtra(
                ScreenCaptureService.EXTRA_RESULT_DATA,
                data
        );

        try {

            startService(serviceIntent);

            updateStatus(
                    "در حال شروع نمایش صفحه...",
                    1
            );

        } catch (Exception error) {

            Toast.makeText(
                    this,
                    "خطا: " + error.getMessage(),
                    Toast.LENGTH_LONG
            ).show();
        }
    }

    // --------------------------------------------------
    // Disconnect
    // --------------------------------------------------

    private void disconnect() {

        Intent intent = new Intent(
                this,
                ScreenCaptureService.class
        );

        intent.setAction(
                ScreenCaptureService.ACTION_DISCONNECT
        );

        try {

            startService(intent);

            updateStatus(
                    "در حال قطع اتصال...",
                    1
            );

        } catch (Exception error) {

            Toast.makeText(
                    this,
                    "خطا در قطع اتصال",
                    Toast.LENGTH_SHORT
            ).show();
        }
    }

    // --------------------------------------------------
    // Status display
    // --------------------------------------------------

    private void updateStatus(String message, int colorCode) {

        if (status == null) {
            return;
        }

        status.setText("●  " + message);

        int color;

        switch (colorCode) {

            case 2:
                color = green;
                break;

            case 1:
                color = yellow;
                break;

            default:
                color = red;
                break;
        }

        status.setTextColor(color);

        if (detail != null) {

            if (colorCode == 2) {
                detail.setText("دستگاه به PHONE BRIDGE متصل است.");
            } else if (colorCode == 1) {
                detail.setText("در انتظار تکمیل عملیات...");
            } else {
                detail.setText("اتصال فعال نیست.");
            }
        }

        boolean active =
                ScreenCaptureService.isConnected() ||
                ScreenCaptureService.isConnecting();

        connectButton.setEnabled(!active);

        disconnectButton.setVisibility(
                active ? View.VISIBLE : View.GONE
        );
    }

    // --------------------------------------------------
    // Feature cards
    // --------------------------------------------------

    private void addFeature(
            String icon,
            String name,
            String description,
            int color,
            boolean enabled
    ) {

        LinearLayout item = card();
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);

        TextView symbol = text(
                icon,
                30,
                enabled ? color : Color.GRAY
        );

        symbol.setGravity(Gravity.CENTER);

        item.addView(
                symbol,
                new LinearLayout.LayoutParams(
                        dp(55),
                        dp(65)
                )
        );

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(dp(12), 0, 0, 0);

        TextView title = text(
                name,
                16,
                enabled ? Color.WHITE : Color.GRAY
        );

        title.setTypeface(
                null,
                Typeface.BOLD
        );

        TextView desc = text(
                description,
                11,
                Color.LTGRAY
        );

        if ("کنترل لمسی".equals(name)) {

            touchFeatureDescription = desc;

        }

        info.addView(title);
        info.addView(desc);

        item.addView(info);

        if (enabled) {

            item.setOnClickListener(
                    v -> requestScreenCapture()
            );

        } else if ("کنترل لمسی".equals(name)) {

            item.setAlpha(1.0f);
            item.setClickable(true);

            item.setOnClickListener(
                    v -> openAccessibilitySettings()
            );

        } else {

            item.setAlpha(0.65f);
            item.setClickable(false);
        }

        root.addView(item);
        space(10);
    }

    // --------------------------------------------------
    // UI helpers
    // --------------------------------------------------

    private LinearLayout card() {

        LinearLayout box = new LinearLayout(this);

        box.setOrientation(LinearLayout.VERTICAL);

        box.setPadding(
                dp(18),
                dp(18),
                dp(18),
                dp(18)
        );

        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{
                        Color.rgb(28, 38, 65),
                        Color.rgb(20, 23, 45)
                }
        );

        bg.setCornerRadius(dp(20));

        bg.setStroke(
                dp(1),
                Color.rgb(55, 90, 145)
        );

        box.setBackground(bg);

        box.setLayoutParams(
                new LinearLayout.LayoutParams(-1, -2)
        );

        return box;
    }

    private Button button(String label, int color) {

        Button b = new Button(this);

        b.setText(label);
        b.setTextColor(Color.WHITE);
        b.setTextSize(15);
        b.setAllCaps(false);

        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{color, purple}
        );

        bg.setCornerRadius(dp(15));
        b.setBackground(bg);

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(-1, dp(52));

        params.topMargin = dp(18);
        b.setLayoutParams(params);

        return b;
    }

    private TextView text(
            String value,
            int size,
            int color
    ) {

        TextView t = new TextView(this);

        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);

        return t;
    }

    private void space(int height) {

        View v = new View(this);

        root.addView(
                v,
                new LinearLayout.LayoutParams(
                        1,
                        dp(height)
                )
        );
    }

    private void spaceIn(
            LinearLayout box,
            int height
    ) {

        View v = new View(this);

        box.addView(
                v,
                new LinearLayout.LayoutParams(
                        1,
                        dp(height)
                )
        );
    }

    private int dp(int value) {

        return (int) (
                value *
                getResources().getDisplayMetrics().density
        );
    }

    // --------------------------------------------------
    // Cleanup
    // --------------------------------------------------

    @Override
    protected void onDestroy() {

        if (receiverRegistered) {

            unregisterReceiver(statusReceiver);
            receiverRegistered = false;
        }

        // اتصال را با خروج از صفحه قطع نمی‌کنیم؛
        // سرویس مستقل از Activity اجرا می‌شود.

        super.onDestroy();
    }
}
