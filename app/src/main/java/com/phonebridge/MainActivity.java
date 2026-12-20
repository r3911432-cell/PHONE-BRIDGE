
package com.phonebridge;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.integration.android.IntentIntegrator;
import com.google.zxing.integration.android.IntentResult;

import java.util.Locale;

public class MainActivity extends Activity {

    private static final int REQUEST_SCREEN_CAPTURE = 501;
    private static final int REQUEST_NOTIFICATIONS = 502;
    private static final int REQUEST_PICK_FILE = 503;
    private static final int REQUEST_SAVE_FILE = 504;

    private static final String SETTINGS_NAME =
        "phone_bridge_settings";

    private static final String PREF_NOTIFICATION_FORWARDING =
        "notification_forwarding_enabled";

    private LinearLayout root;

    private TextView status;
    private TextView detail;
    private TextView touchFeatureDescription;
    private TextView fileFeatureDescription;
    private TextView notificationFeatureDescription;

    private TextView pairingTrustDescription;

    private EditText pairingIpInput;
    private EditText pairingCodeInput;

    private Switch notificationSwitch;

    private Button connectButton;
    private Button disconnectButton;

    private int blue = Color.rgb(35, 170, 255);
    private int purple = Color.rgb(145, 85, 255);
    private int green = Color.rgb(80, 220, 140);
    private int red = Color.rgb(255, 110, 130);
    private int yellow = Color.rgb(255, 190, 80);

    private boolean receiverRegistered = false;
    private boolean updatingNotificationSwitch = false;

    private String pendingConnectionIp;
    private String pendingConnectionCode;

    private String pendingIncomingFileId;
    private String pendingIncomingFileName;
    private String pendingIncomingFileMime;

    private final BroadcastReceiver statusReceiver =
        new BroadcastReceiver() {

            @Override
            public void onReceive(Context context, Intent intent) {

                String action = intent.getAction();

                if (ScreenCaptureService.ACTION_STATUS.equals(action)) {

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

                } else if (
                    ScreenCaptureService.ACTION_FILE_EVENT.equals(action)
                ) {

                    handleFileEvent(intent);
                }
            }
        };

    // --------------------------------------------------
    // Lifecycle
    // --------------------------------------------------

    @Override
    protected void onCreate(Bundle savedInstanceState) {

        super.onCreate(savedInstanceState);

        getWindow().setStatusBarColor(
            Color.rgb(10, 13, 28)
        );

        getWindow().setNavigationBarColor(
            Color.rgb(10, 13, 28)
        );

        if (savedInstanceState != null) {

            pendingIncomingFileId =
                savedInstanceState.getString("pending_file_id");

            pendingIncomingFileName =
                savedInstanceState.getString("pending_file_name");

            pendingIncomingFileMime =
                savedInstanceState.getString("pending_file_mime");
        }

        buildInterface();
        registerStatusReceiver();
        refreshConnectionStatus();
        refreshTouchFeature();
        refreshNotificationFeature();
    }

    @Override
    protected void onResume() {

        super.onResume();

        refreshTouchFeature();
        refreshConnectionStatus();
        refreshNotificationFeature();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {

        outState.putString(
            "pending_file_id",
            pendingIncomingFileId
        );

        outState.putString(
            "pending_file_name",
            pendingIncomingFileName
        );

        outState.putString(
            "pending_file_mime",
            pendingIncomingFileMime
        );

        super.onSaveInstanceState(outState);
    }

    // --------------------------------------------------
    // Main interface
    // --------------------------------------------------

    private void buildInterface() {

        ScrollView scroll = new ScrollView(this);

        scroll.setBackgroundColor(
            Color.rgb(10, 13, 28)
        );

        root = new LinearLayout(this);

        root.setOrientation(
            LinearLayout.VERTICAL
        );

        root.setPadding(
            dp(20),
            dp(28),
            dp(20),
            dp(25)
        );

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
            blue
        );

        addFeature(
            "⌁",
            "کنترل لمسی",
            "در حال بررسی وضعیت...",
            purple
        );

        addFeature(
            "♫",
            "انتقال صدا",
            "این قابلیت هنوز آماده نیست",
            blue
        );

        addFeature(
            "⇄",
            "انتقال فایل",
            "ارسال و دریافت فایل با تأیید شما",
            purple
        );

        addNotificationFeature();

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
    // Notification settings
    // --------------------------------------------------

    private SharedPreferences notificationPreferences() {

        return getSharedPreferences(
            SETTINGS_NAME,
            Context.MODE_PRIVATE
        );
    }

    private boolean isNotificationListenerEnabled() {

        try {

            String enabledListeners =
                Settings.Secure.getString(
                    getContentResolver(),
                    "enabled_notification_listeners"
                );

            if (enabledListeners == null) {
                return false;
            }

            ComponentName component = new ComponentName(
                this,
                PhoneBridgeNotificationListener.class
            );

            String expected =
                component.flattenToString();

            String[] listeners =
                enabledListeners.split(":");

            for (String listener : listeners) {

                if (expected.equalsIgnoreCase(
                    listener.trim()
                )) {
                    return true;
                }
            }

        } catch (Exception error) {

            android.util.Log.e(
                "PHONE_BRIDGE",
                "Notification access check failed",
                error
            );
        }

        return false;
    }

    private boolean isNotificationForwardingEnabled() {

        return notificationPreferences().getBoolean(
            PREF_NOTIFICATION_FORWARDING,
            false
        );
    }

    private void saveNotificationForwarding(boolean enabled) {

        notificationPreferences()
            .edit()
            .putBoolean(
                PREF_NOTIFICATION_FORWARDING,
                enabled
            )
            .apply();
    }

    private void setNotificationSwitch(boolean checked) {

        if (notificationSwitch == null) {
            return;
        }

        updatingNotificationSwitch = true;

        notificationSwitch.setChecked(checked);

        updatingNotificationSwitch = false;
    }

    private void addNotificationFeature() {

        LinearLayout item = card();

        item.setOrientation(
            LinearLayout.VERTICAL
        );

        LinearLayout top = new LinearLayout(this);

        top.setOrientation(
            LinearLayout.HORIZONTAL
        );

        top.setGravity(
            Gravity.CENTER_VERTICAL
        );

        TextView symbol = text(
            "♧",
            30,
            blue
        );

        symbol.setGravity(Gravity.CENTER);

        top.addView(
            symbol,
            new LinearLayout.LayoutParams(
                dp(55),
                dp(65)
            )
        );

        LinearLayout info = new LinearLayout(this);

        info.setOrientation(
            LinearLayout.VERTICAL
        );

        info.setPadding(
            dp(12),
            0,
            dp(8),
            0
        );

        TextView title = text(
            "اعلان‌ها",
            16,
            Color.WHITE
        );

        title.setTypeface(
            null,
            Typeface.BOLD
        );

        notificationFeatureDescription = text(
            "در حال بررسی دسترسی...",
            11,
            Color.LTGRAY
        );

        info.addView(title);
        info.addView(notificationFeatureDescription);

        top.addView(
            info,
            new LinearLayout.LayoutParams(
                0,
                -2,
                1
            )
        );

        item.addView(top);

        TextView explanation = text(
            "با فعال‌کردن این گزینه، اعلان‌های گوشی پس از اتصال " +
            "به لپ‌تاپ برای نمایش در آن آماده می‌شوند. " +
            "ممکن است اعلان‌ها حاوی اطلاعات خصوصی باشند.",
            12,
            Color.LTGRAY
        );

        LinearLayout.LayoutParams explanationParams =
            new LinearLayout.LayoutParams(-1, -2);

        explanationParams.topMargin = dp(12);

        explanation.setLayoutParams(explanationParams);

        item.addView(explanation);

        notificationSwitch = new Switch(this);

        notificationSwitch.setText(
            "ارسال اعلان‌ها به لپ‌تاپ"
        );

        notificationSwitch.setTextColor(Color.WHITE);
        notificationSwitch.setTextSize(14);

        LinearLayout.LayoutParams switchParams =
            new LinearLayout.LayoutParams(-1, -2);

        switchParams.topMargin = dp(12);

        notificationSwitch.setLayoutParams(switchParams);

        item.addView(notificationSwitch);

        Button settingsButton = button(
            "تنظیم دسترسی اعلان‌ها",
            blue
        );

        settingsButton.setOnClickListener(
            v -> openNotificationSettings()
        );

        item.addView(settingsButton);

        notificationSwitch.setOnCheckedChangeListener(
            (buttonView, isChecked) -> {

                if (updatingNotificationSwitch) {
                    return;
                }

                if (!isChecked) {

                    saveNotificationForwarding(false);

                    refreshNotificationFeature();

                    return;
                }

                if (!isNotificationListenerEnabled()) {

                    saveNotificationForwarding(false);

                    setNotificationSwitch(false);

                    new AlertDialog.Builder(this)

                        .setTitle("دسترسی اعلان‌ها لازم است")

                        .setMessage(
                            "برای استفاده از این قابلیت، ابتدا باید " +
                            "دسترسی اعلان PHONE BRIDGE را در تنظیمات " +
                            "اندروید به‌صورت دستی فعال کنید.\n\n" +
                            "این دسترسی می‌تواند متن اعلان‌های گوشی را " +
                            "بخواند. فقط در صورت موافقت خودتان آن را فعال کنید."
                        )

                        .setPositiveButton(
                            "باز کردن تنظیمات",
                            (dialog, which) ->
                                openNotificationSettings()
                        )

                        .setNegativeButton(
                            "لغو",
                            null
                        )

                        .show();

                    return;
                }

                saveNotificationForwarding(true);

                refreshNotificationFeature();

                Toast.makeText(
                    this,
                    "ارسال اعلان‌ها فعال شد",
                    Toast.LENGTH_SHORT
                ).show();
            }
        );

        root.addView(item);

        space(10);
    }

    private void openNotificationSettings() {

        try {

            Intent intent = new Intent(
                "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"
            );

            startActivity(intent);

        } catch (Exception error) {

            try {

                startActivity(
                    new Intent(Settings.ACTION_SETTINGS)
                );

            } catch (Exception secondError) {

                Toast.makeText(
                    this,
                    "باز کردن تنظیمات ناموفق بود",
                    Toast.LENGTH_LONG
                ).show();
            }
        }
    }

    private void refreshNotificationFeature() {

        if (
            notificationFeatureDescription == null ||
            notificationSwitch == null
        ) {
            return;
        }

        boolean accessGranted =
            isNotificationListenerEnabled();

        boolean forwardingEnabled =
            isNotificationForwardingEnabled();

        if (!accessGranted && forwardingEnabled) {

            saveNotificationForwarding(false);

            forwardingEnabled = false;
        }

        setNotificationSwitch(forwardingEnabled);

        if (!accessGranted) {

            notificationFeatureDescription.setText(
                "دسترسی سیستم هنوز فعال نشده است"
            );

            notificationFeatureDescription.setTextColor(
                yellow
            );

            notificationSwitch.setEnabled(true);

        } else if (forwardingEnabled) {

            notificationFeatureDescription.setText(
                "● دسترسی و ارسال اعلان‌ها فعال است"
            );

            notificationFeatureDescription.setTextColor(
                green
            );

            notificationSwitch.setEnabled(true);

        } else {

            notificationFeatureDescription.setText(
                "دسترسی آماده است؛ ارسال اعلان‌ها خاموش است"
            );

            notificationFeatureDescription.setTextColor(
                Color.LTGRAY
            );

            notificationSwitch.setEnabled(true);
        }
    }

    // --------------------------------------------------
    // Accessibility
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

            String expected =
                component.flattenToString();

            String[] services =
                enabledServices.split(":");

            for (String service : services) {

                if (expected.equalsIgnoreCase(
                    service.trim()
                )) {
                    return true;
                }
            }

        } catch (Exception error) {

            android.util.Log.e(
                "PHONE_BRIDGE",
                "Accessibility status error",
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

                        startActivity(
                            new Intent(
                                Settings.ACTION_ACCESSIBILITY_SETTINGS
                            )
                        );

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
    // Broadcast receiver
    // --------------------------------------------------

    private void registerStatusReceiver() {

        IntentFilter filter = new IntentFilter();

        filter.addAction(
            ScreenCaptureService.ACTION_STATUS
        );

        filter.addAction(
            ScreenCaptureService.ACTION_FILE_EVENT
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

    // --------------------------------------------------
    // Connection status
    // --------------------------------------------------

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
    // Pairing dialog and QR trust
    // --------------------------------------------------

    private void showPairDialog() {

        if (
            ScreenCaptureService.isConnected() ||
            ScreenCaptureService.isConnecting()
        ) {

            Toast.makeText(
                this,
                "اتصال یا درخواست اتصال از قبل فعال است",
                Toast.LENGTH_SHORT
            ).show();

            return;
        }

        LinearLayout layout = new LinearLayout(this);

        layout.setOrientation(
            LinearLayout.VERTICAL
        );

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

        title.setTypeface(
            null,
            Typeface.BOLD
        );

        layout.addView(title);

        TextView description = text(
            "ابتدا IP لپ‌تاپ را وارد کنید. سپس QR اختصاصی همان لپ‌تاپ را اسکن کنید و در پایان کد ۶ رقمی را وارد کنید.",
            14,
            Color.LTGRAY
        );

        description.setPadding(
            0,
            dp(12),
            0,
            dp(15)
        );

        description.setLineSpacing(
            dp(2),
            1.0f
        );

        layout.addView(description);

        // Laptop IP input

        pairingIpInput = new EditText(this);

        pairingIpInput.setHint(
            "IP لپ‌تاپ، مثال: 192.168.1.104"
        );

        pairingIpInput.setTextColor(Color.WHITE);
        pairingIpInput.setHintTextColor(Color.GRAY);
        pairingIpInput.setTextSize(15);
        pairingIpInput.setSingleLine(true);

        pairingIpInput.setInputType(
            InputType.TYPE_CLASS_TEXT |
            InputType.TYPE_TEXT_VARIATION_URI
        );

        layout.addView(pairingIpInput);

        // QR trust status

        pairingTrustDescription = text(
            "هنوز گواهی این لپ‌تاپ ثبت نشده است.",
            12,
            yellow
        );

        LinearLayout.LayoutParams trustParams =
            new LinearLayout.LayoutParams(-1, -2);

        trustParams.topMargin = dp(10);

        pairingTrustDescription.setLayoutParams(
            trustParams
        );

        pairingTrustDescription.setLineSpacing(
            dp(2),
            1.0f
        );

        layout.addView(pairingTrustDescription);

        // QR scan button

        Button scanButton = button(
            "اسکن QR لپ‌تاپ و ثبت گواهی",
            purple
        );

        scanButton.setOnClickListener(
            v -> launchCertificateQrScanner()
        );

        layout.addView(scanButton);

        // Pairing code input

        pairingCodeInput = new EditText(this);

        pairingCodeInput.setHint("کد ۶ رقمی");
        pairingCodeInput.setTextColor(Color.WHITE);
        pairingCodeInput.setHintTextColor(Color.GRAY);
        pairingCodeInput.setTextSize(24);

        pairingCodeInput.setGravity(Gravity.CENTER);

        pairingCodeInput.setInputType(
            InputType.TYPE_CLASS_NUMBER
        );

        pairingCodeInput.setFilters(
            new InputFilter[]{
                new InputFilter.LengthFilter(6)
            }
        );

        LinearLayout.LayoutParams codeParams =
            new LinearLayout.LayoutParams(-1, -2);

        codeParams.topMargin = dp(12);

        pairingCodeInput.setLayoutParams(codeParams);

        layout.addView(pairingCodeInput);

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

                String ip = pairingIpInput.getText()
                    .toString()
                    .trim();

                String code = pairingCodeInput.getText()
                    .toString()
                    .trim();

                if (!PhoneBridgeClient.isValidServerIp(ip)) {

                    pairingIpInput.setError(
                        "آدرس IPv4 معتبر وارد کنید"
                    );

                    return;
                }

                if (!PhoneBridgeClient.hasTrustedFingerprint(
                    this,
                    ip
                )) {

                    pairingTrustDescription.setText(
                        "ابتدا QR همین لپ‌تاپ را اسکن کنید."
                    );

                    pairingTrustDescription.setTextColor(
                        yellow
                    );

                    Toast.makeText(
                        this,
                        "گواهی لپ‌تاپ هنوز تأیید نشده است",
                        Toast.LENGTH_LONG
                    ).show();

                    return;
                }

                if (!code.matches("\\d{6}")) {

                    pairingCodeInput.setError(
                        "کد باید دقیقاً ۶ رقم باشد"
                    );

                    return;
                }

                dialog.dismiss();

                startConnection(ip, code);
            });
        });

        pairingIpInput.addTextChangedListener(
            new TextWatcher() {

                @Override
                public void beforeTextChanged(
                    CharSequence s,
                    int start,
                    int count,
                    int after
                ) {
                }

                @Override
                public void onTextChanged(
                    CharSequence s,
                    int start,
                    int before,
                    int count
                ) {

                    updatePairingTrustStatus(
                        s.toString().trim()
                    );
                }

                @Override
                public void afterTextChanged(Editable s) {
                }
            }
        );

        dialog.show();

        updatePairingTrustStatus("");
    }

    // --------------------------------------------------
    // QR scanner
    // --------------------------------------------------

    private void launchCertificateQrScanner() {

        if (pairingIpInput == null) {
            return;
        }

        String ip = pairingIpInput.getText()
            .toString()
            .trim();

        if (!PhoneBridgeClient.isValidServerIp(ip)) {

            pairingIpInput.setError(
                "ابتدا IP لپ‌تاپ را وارد کنید"
            );

            Toast.makeText(
                this,
                "ابتدا آدرس IP همان لپ‌تاپ را وارد کنید",
                Toast.LENGTH_LONG
            ).show();

            return;
        }

        try {

            IntentIntegrator integrator =
                new IntentIntegrator(this);

            integrator.setDesiredBarcodeFormats(
                IntentIntegrator.QR_CODE
            );

            integrator.setPrompt(
                "QR اختصاصی PHONE-BRIDGE لپ‌تاپ را اسکن کنید"
            );

            integrator.setBeepEnabled(false);
            integrator.setBarcodeImageEnabled(false);
            integrator.setOrientationLocked(false);

            integrator.initiateScan();

        } catch (Exception error) {

            Toast.makeText(
                this,
                "باز کردن اسکنر QR ناموفق بود: " +
                (error.getMessage() == null
                    ? "Unknown error"
                    : error.getMessage()),
                Toast.LENGTH_LONG
            ).show();
        }
    }

    private void handleQrScanResult(IntentResult result) {

        if (result == null ||
            result.getContents() == null) {

            Toast.makeText(
                this,
                "اسکن QR لغو شد",
                Toast.LENGTH_SHORT
            ).show();

            return;
        }

        if (pairingIpInput == null) {

            Toast.makeText(
                this,
                "پنجره جفت‌سازی دیگر باز نیست",
                Toast.LENGTH_LONG
            ).show();

            return;
        }

        String ip = pairingIpInput.getText()
            .toString()
            .trim();

        if (!PhoneBridgeClient.isValidServerIp(ip)) {

            pairingIpInput.setError(
                "آدرس IPv4 معتبر وارد کنید"
            );

            return;
        }

        String payload = result.getContents();

        String fingerprint =
            PhoneBridgeClient.readFingerprintFromQr(payload);

        if (fingerprint == null) {

            Toast.makeText(
                this,
                "این QR مربوط به گواهی معتبر PHONE-BRIDGE نیست",
                Toast.LENGTH_LONG
            ).show();

            return;
        }

        // Save the scanned fingerprint for this laptop IP.
        boolean saved =
            PhoneBridgeClient.saveTrustedFingerprint(
                this,
                ip,
                payload
            );

        if (!saved) {

            Toast.makeText(
                this,
                "ذخیره گواهی لپ‌تاپ ناموفق بود",
                Toast.LENGTH_LONG
            ).show();

            return;
        }

        updatePairingTrustStatus(ip);

        Toast.makeText(
            this,
            "گواهی لپ‌تاپ با موفقیت ذخیره شد",
            Toast.LENGTH_LONG
        ).show();
    }

    private void updatePairingTrustStatus(String ip) {

        if (pairingTrustDescription == null) {
            return;
        }

        if (!PhoneBridgeClient.isValidServerIp(ip)) {

            pairingTrustDescription.setText(
                "IP لپ‌تاپ را وارد کنید، سپس QR آن را اسکن کنید."
            );

            pairingTrustDescription.setTextColor(
                Color.LTGRAY
            );

            return;
        }

        if (PhoneBridgeClient.hasTrustedFingerprint(this, ip)) {

            pairingTrustDescription.setText(
                "● گواهی این لپ‌تاپ قبلاً ثبت و ذخیره شده است."
            );

            pairingTrustDescription.setTextColor(
                green
            );

        } else {

            pairingTrustDescription.setText(
                "گواهی این لپ‌تاپ ثبت نشده؛ QR آن را اسکن کنید."
            );

            pairingTrustDescription.setTextColor(
                yellow
            );
        }
    }

    // --------------------------------------------------
    // Notification permission for Android 13+
    // --------------------------------------------------

    private void startConnection(
        String ip,
        String code
    ) {

        if (!PhoneBridgeClient.hasTrustedFingerprint(
            this,
            ip
        )) {

            updateStatus(
                "ابتدا QR لپ‌تاپ را اسکن کنید",
                0
            );

            return;
        }

        if (
            Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {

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
            grantResults[0] ==
                PackageManager.PERMISSION_GRANTED;

        if (!granted) {

            Toast.makeText(
                this,
                "بدون اجازه اعلان ادامه می‌دهیم.",
                Toast.LENGTH_LONG
            ).show();
        }

        startPendingConnection();
    }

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

            startActivityForResult(
                manager.createScreenCaptureIntent(),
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

    // --------------------------------------------------
    // File transfer menu
    // --------------------------------------------------

    private void showFileTransferMenu() {

        if (!ScreenCaptureService.isConnected()) {

            Toast.makeText(
                this,
                "ابتدا به لپ‌تاپ متصل شوید",
                Toast.LENGTH_SHORT
            ).show();

            return;
        }

        new AlertDialog.Builder(this)

            .setTitle("انتقال فایل")

            .setMessage(
                "برای ارسال فایل از گوشی، گزینه زیر را انتخاب کنید.\n\n" +
                "فایل دریافتی از ویندوز نیز با درخواست جداگانه نمایش داده می‌شود."
            )

            .setPositiveButton(
                "انتخاب فایل برای ارسال",
                (dialog, which) ->
                    chooseFileToSend()
            )

            .setNegativeButton(
                "بستن",
                null
            )

            .show();
    }

    private void chooseFileToSend() {

        Intent intent = new Intent(
            Intent.ACTION_OPEN_DOCUMENT
        );

        intent.addCategory(
            Intent.CATEGORY_OPENABLE
        );

        intent.setType("*/*");

        intent.addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION |
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        );

        try {

            startActivityForResult(
                intent,
                REQUEST_PICK_FILE
            );

        } catch (Exception error) {

            Toast.makeText(
                this,
                "باز کردن انتخابگر فایل ناموفق بود",
                Toast.LENGTH_LONG
            ).show();
        }
    }

    private void sendSelectedFile(Uri uri, Intent resultData) {

        if (uri == null) {
            return;
        }

        try {

            int flags = resultData.getFlags() &
                Intent.FLAG_GRANT_READ_URI_PERMISSION;

            if (flags != 0) {

                getContentResolver()
                    .takePersistableUriPermission(
                        uri,
                        flags
                    );
            }

        } catch (SecurityException error) {

            android.util.Log.w(
                "PHONE_BRIDGE",
                "Persistent URI permission unavailable",
                error
            );
        }

        Intent serviceIntent = new Intent(
            this,
            ScreenCaptureService.class
        );

        serviceIntent.setAction(
            ScreenCaptureService.ACTION_FILE_SEND
        );

        serviceIntent.putExtra(
            ScreenCaptureService.EXTRA_FILE_URI,
            uri
        );

        try {

            startService(serviceIntent);

            updateFileDescription(
                "فایل برای ارسال آماده می‌شود"
            );

        } catch (Exception error) {

            Toast.makeText(
                this,
                "شروع ارسال فایل ناموفق بود",
                Toast.LENGTH_LONG
            ).show();
        }
    }

    // --------------------------------------------------
    // Incoming file offer
    // --------------------------------------------------

    private void handleFileEvent(Intent intent) {

        String eventType = intent.getStringExtra(
            ScreenCaptureService.EXTRA_FILE_EVENT_TYPE
        );

        if (eventType == null) {
            return;
        }

        switch (eventType) {

            case "FILE_OFFER":

                showIncomingFileOffer(intent);
                break;

            case "FILE_PROGRESS":

                long transferred = intent.getLongExtra(
                    ScreenCaptureService.EXTRA_FILE_TRANSFERRED,
                    0
                );

                long total = intent.getLongExtra(
                    ScreenCaptureService.EXTRA_FILE_TOTAL,
                    0
                );

                boolean sending = intent.getBooleanExtra(
                    ScreenCaptureService.EXTRA_FILE_SENDING,
                    false
                );

                showFileProgress(
                    transferred,
                    total,
                    sending
                );

                break;

            case "FILE_COMPLETED":

                String completedName =
                    intent.getStringExtra(
                        ScreenCaptureService.EXTRA_FILE_NAME
                    );

                updateFileDescription(
                    "انتقال کامل شد: " +
                    (completedName == null
                        ? ""
                        : completedName)
                );

                Toast.makeText(
                    this,
                    "انتقال فایل کامل شد",
                    Toast.LENGTH_LONG
                ).show();

                break;

            case "FILE_ERROR":

                String error =
                    intent.getStringExtra(
                        ScreenCaptureService.EXTRA_FILE_ERROR
                    );

                updateFileDescription(
                    "خطای انتقال فایل"
                );

                Toast.makeText(
                    this,
                    error == null
                        ? "انتقال فایل ناموفق بود"
                        : error,
                    Toast.LENGTH_LONG
                ).show();

                break;
        }
    }

    private void showIncomingFileOffer(Intent intent) {

        String id = intent.getStringExtra(
            ScreenCaptureService.EXTRA_FILE_ID
        );

        String name = intent.getStringExtra(
            ScreenCaptureService.EXTRA_FILE_NAME
        );

        long size = intent.getLongExtra(
            ScreenCaptureService.EXTRA_FILE_SIZE,
            0
        );

        String mime = intent.getStringExtra(
            ScreenCaptureService.EXTRA_FILE_MIME
        );

        if (
            id == null ||
            !id.matches("[0-9a-f]{32}") ||
            name == null ||
            size <= 0
        ) {
            return;
        }

        if (pendingIncomingFileId != null) {

            rejectIncomingFile(id);

            return;
        }

        pendingIncomingFileId = id;
        pendingIncomingFileName = name;

        pendingIncomingFileMime =
            isValidMimeType(mime)
                ? mime
                : "*/*";

        new AlertDialog.Builder(this)

            .setTitle("درخواست دریافت فایل")

            .setMessage(
                "یک دستگاه می‌خواهد فایلی به گوشی ارسال کند.\n\n" +
                "نام فایل: " + name + "\n" +
                "حجم: " + formatSize(size) + "\n" +
                "نوع: " + pendingIncomingFileMime + "\n\n" +
                "آیا دریافت این فایل را تأیید می‌کنید؟"
            )

            .setPositiveButton(
                "انتخاب محل ذخیره",
                (dialog, which) ->
                    chooseDestinationForIncomingFile()
            )

            .setNegativeButton(
                "رد درخواست",
                (dialog, which) ->
                    rejectPendingIncomingFile()
            )

            .setOnCancelListener(
                dialog ->
                    rejectPendingIncomingFile()
            )

            .show();
    }

    private boolean isValidMimeType(String mime) {

        if (mime == null || mime.length() > 127) {
            return false;
        }

        return mime.matches(
            "[A-Za-z0-9!#$&^_.+-]+/[A-Za-z0-9!#$&^_.+*-]+"
        );
    }

    private void chooseDestinationForIncomingFile() {

        if (pendingIncomingFileId == null) {
            return;
        }

        Intent intent = new Intent(
            Intent.ACTION_CREATE_DOCUMENT
        );

        intent.addCategory(
            Intent.CATEGORY_OPENABLE
        );

        intent.setType(
            pendingIncomingFileMime == null
                ? "*/*"
                : pendingIncomingFileMime
        );

        intent.putExtra(
            Intent.EXTRA_TITLE,
            pendingIncomingFileName == null
                ? "received_file"
                : pendingIncomingFileName
        );

        intent.addFlags(
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION |
            Intent.FLAG_GRANT_READ_URI_PERMISSION |
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        );

        try {

            startActivityForResult(
                intent,
                REQUEST_SAVE_FILE
            );

        } catch (Exception error) {

            rejectPendingIncomingFile();

            Toast.makeText(
                this,
                "انتخاب محل ذخیره ناموفق بود",
                Toast.LENGTH_LONG
            ).show();
        }
    }

    private void acceptIncomingFile(
        Uri uri,
        Intent resultData
    ) {

        String id = pendingIncomingFileId;

        if (id == null || uri == null) {
            rejectPendingIncomingFile();
            return;
        }

        try {

            int flags = resultData.getFlags() &
                (
                    Intent.FLAG_GRANT_READ_URI_PERMISSION |
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                );

            if (flags != 0) {

                getContentResolver()
                    .takePersistableUriPermission(
                        uri,
                        flags
                    );
            }

        } catch (SecurityException error) {

            android.util.Log.w(
                "PHONE_BRIDGE",
                "Persistent destination permission unavailable",
                error
            );
        }

        Intent serviceIntent = new Intent(
            this,
            ScreenCaptureService.class
        );

        serviceIntent.setAction(
            ScreenCaptureService.ACTION_FILE_ACCEPT
        );

        serviceIntent.putExtra(
            ScreenCaptureService.EXTRA_FILE_ID,
            id
        );

        serviceIntent.putExtra(
            ScreenCaptureService.EXTRA_FILE_URI,
            uri
        );

        try {

            startService(serviceIntent);

            updateFileDescription(
                "دریافت فایل آغاز می‌شود..."
            );

        } catch (Exception error) {

            Toast.makeText(
                this,
                "شروع دریافت فایل ناموفق بود",
                Toast.LENGTH_LONG
            ).show();

            rejectIncomingFile(id);
        }

        clearIncomingFileState();
    }

    private void rejectPendingIncomingFile() {

        String id = pendingIncomingFileId;

        clearIncomingFileState();

        if (id != null) {
            rejectIncomingFile(id);
        }
    }

    private void rejectIncomingFile(String id) {

        Intent serviceIntent = new Intent(
            this,
            ScreenCaptureService.class
        );

        serviceIntent.setAction(
            ScreenCaptureService.ACTION_FILE_REJECT
        );

        serviceIntent.putExtra(
            ScreenCaptureService.EXTRA_FILE_ID,
            id
        );

        try {
            startService(serviceIntent);
        } catch (Exception error) {
            android.util.Log.e(
                "PHONE_BRIDGE",
                "Could not reject file",
                error
            );
        }
    }

    private void clearIncomingFileState() {

        pendingIncomingFileId = null;
        pendingIncomingFileName = null;
        pendingIncomingFileMime = null;
    }

    // --------------------------------------------------
    // File progress
    // --------------------------------------------------

    private void showFileProgress(
        long transferred,
        long total,
        boolean sending
    ) {

        int percentage = total > 0
            ? (int) Math.min(
                100,
                transferred * 100 / total
            )
            : 0;

        updateFileDescription(
            (sending ? "ارسال فایل: " : "دریافت فایل: ") +
            percentage + "%  (" +
            formatSize(transferred) + " / " +
            formatSize(total) + ")"
        );
    }

    private String formatSize(long size) {

        if (size < 1024) {
            return size + " bytes";
        }

        if (size < 1024 * 1024) {

            return String.format(
                Locale.ROOT,
                "%.1f KB",
                size / 1024.0
            );
        }

        return String.format(
            Locale.ROOT,
            "%.2f MB",
            size / (1024.0 * 1024.0)
        );
    }

    private void updateFileDescription(String message) {

        if (fileFeatureDescription != null) {
            fileFeatureDescription.setText(message);
        }
    }

    // --------------------------------------------------
    // Activity results
    // --------------------------------------------------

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

        // QR scanner result
        IntentResult qrResult =
            IntentIntegrator.parseActivityResult(
                requestCode,
                resultCode,
                data
            );

        if (qrResult != null) {

            handleQrScanResult(qrResult);
            return;
        }

        if (requestCode == REQUEST_PICK_FILE) {

            if (resultCode != RESULT_OK ||
                data == null ||
                data.getData() == null) {

                return;
            }

            sendSelectedFile(
                data.getData(),
                data
            );

            return;
        }

        if (requestCode == REQUEST_SAVE_FILE) {

            if (resultCode != RESULT_OK ||
                data == null ||
                data.getData() == null) {

                rejectPendingIncomingFile();
                return;
            }

            acceptIncomingFile(
                data.getData(),
                data
            );

            return;
        }

        if (requestCode == REQUEST_SCREEN_CAPTURE) {

            handleScreenCaptureResult(
                resultCode,
                data
            );
        }
    }

    private void handleScreenCaptureResult(
        int resultCode,
        Intent data
    ) {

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

    private void updateStatus(
        String message,
        int colorCode
    ) {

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

                detail.setText(
                    "دستگاه به PHONE BRIDGE متصل است."
                );

            } else if (colorCode == 1) {

                detail.setText(
                    "در انتظار تکمیل عملیات..."
                );

            } else {

                detail.setText(
                    "اتصال فعال نیست."
                );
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
        int color
    ) {

        LinearLayout item = card();

        item.setOrientation(
            LinearLayout.HORIZONTAL
        );

        item.setGravity(
            Gravity.CENTER_VERTICAL
        );

        TextView symbol = text(
            icon,
            30,
            color
        );

        symbol.setGravity(
            Gravity.CENTER
        );

        item.addView(
            symbol,
            new LinearLayout.LayoutParams(
                dp(55),
                dp(65)
            )
        );

        LinearLayout info = new LinearLayout(this);

        info.setOrientation(
            LinearLayout.VERTICAL
        );

        info.setPadding(
            dp(12),
            0,
            0,
            0
        );

        TextView title = text(
            name,
            16,
            Color.WHITE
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

        if ("انتقال فایل".equals(name)) {
            fileFeatureDescription = desc;
        }

        info.addView(title);
        info.addView(desc);

        item.addView(info);

        if ("نمایش صفحه گوشی".equals(name)) {

            item.setOnClickListener(
                v -> requestScreenCapture()
            );

        } else if ("کنترل لمسی".equals(name)) {

            item.setOnClickListener(
                v -> openAccessibilitySettings()
            );

        } else if ("انتقال فایل".equals(name)) {

            item.setOnClickListener(
                v -> showFileTransferMenu()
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

        box.setOrientation(
            LinearLayout.VERTICAL
        );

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

    private Button button(
        String label,
        int color
    ) {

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
            new LinearLayout.LayoutParams(
                -1,
                dp(52)
            );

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

            try {
                unregisterReceiver(statusReceiver);
            } catch (IllegalArgumentException error) {
                android.util.Log.w(
                    "PHONE_BRIDGE",
                    "Receiver was already unregistered",
                    error
                );
            }

            receiverRegistered = false;
        }

        super.onDestroy();
    }
}
