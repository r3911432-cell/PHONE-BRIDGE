
package com.phonebridge;

import android.app.Activity;
import android.app.AlertDialog;
import android.media.projection.MediaProjectionManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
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

    private static final int REQUEST_SCREEN_CAPTURE = 7001;

    private LinearLayout root;
    private TextView status;
    private Button connectButton;

    private boolean connected = false;
    private boolean connecting = false;
    private boolean receiverRegistered = false;

    private final int blue = Color.rgb(35, 170, 255);
    private final int purple = Color.rgb(145, 85, 255);
    private final int background = Color.rgb(10, 13, 28);
    private final int red = Color.rgb(255, 110, 130);
    private final int green = Color.rgb(80, 220, 140);
    private final int orange = Color.rgb(255, 190, 80);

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

                if (message == null) return;

                if (message.equals("اتصال برقرار است")) {
                    connected = true;
                    connecting = false;
                }

                if (message.equals("اتصال قطع شد") ||
                    message.equals("سرور اتصال را قطع کرد") ||
                    message.equals("درخواست اتصال رد شد")) {

                    connected = false;
                    connecting = false;
                }

                if (message.startsWith("خطا:") ||
                    message.startsWith("خطا در راه‌اندازی")) {

                    connected = false;
                    connecting = false;
                }

                updateStatus(message, color);
            }
        };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().setStatusBarColor(background);
        getWindow().setNavigationBarColor(background);

        registerStatusReceiver();

        buildInterface();

        connected = ScreenCaptureService.isConnected();
        connecting = ScreenCaptureService.isConnecting();

        if (connected) {
            updateStatus("اتصال برقرار است", 2);
        } else if (connecting) {
            updateStatus("در حال اتصال...", 1);
        }
    }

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
            registerReceiver(statusReceiver, filter);
        }

        receiverRegistered = true;
    }

    private void buildInterface() {

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(background);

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

        TextView title = text(
            "وضعیت اتصال",
            20,
            Color.WHITE
        );

        title.setTypeface(null, Typeface.BOLD);
        connection.addView(title);

        spaceIn(connection, 12);

        status = text(
            "●  قطع اتصال",
            17,
            red
        );

        connection.addView(status);

        TextView detail = text(
            "برای شروع، گوشی را به لپ‌تاپ متصل کنید.",
            13,
            Color.LTGRAY
        );

        detail.setPadding(0, dp(5), 0, 0);
        connection.addView(detail);

        connectButton = button(
            "اتصال به لپ‌تاپ  +",
            blue
        );

        connection.addView(connectButton);

        connectButton.setOnClickListener(v -> {

            if (connected || connecting) {
                disconnect();
            } else {
                showPairDialog();
            }
        });

        root.addView(connection);

        space(22);

        TextView featuresTitle = text(
            "امکانات اصلی",
            21,
            Color.WHITE
        );

        featuresTitle.setTypeface(null, Typeface.BOLD);
        root.addView(featuresTitle);

        space(12);

        addFeature(
            "▣",
            "نمایش صفحه گوشی",
            "نمایش تصویر زنده گوشی روی کامپیوتر",
            blue,
            true
        );

        addFeature(
            "⌁",
            "کنترل لمسی",
            "کنترل گوشی با موس و کیبورد",
            purple,
            false
        );

        addFeature(
            "♫",
            "انتقال صدا",
            "انتقال صدای گوشی به کامپیوتر",
            blue,
            false
        );

        addFeature(
            "⇄",
            "انتقال فایل",
            "ارسال و دریافت فایل‌ها",
            purple,
            false
        );

        addFeature(
            "♧",
            "اعلان‌ها",
            "مشاهده اعلان‌ها با اجازه کاربر",
            blue,
            false
        );

        space(22);

        TextView footer = text(
            "PHONE BRIDGE • VERSION 1.0",
            11,
            Color.GRAY
        );

        footer.setGravity(Gravity.CENTER);
        root.addView(footer);

        setContentView(scroll);
    }

    private void showPairDialog() {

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

        description.setPadding(0, dp(12), 0, dp(15));
        layout.addView(description);

        EditText ipInput = new EditText(this);

        ipInput.setHint("IP لپ‌تاپ");
        ipInput.setTextColor(Color.WHITE);
        ipInput.setHintTextColor(Color.GRAY);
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

        codeInput.setFilters(new InputFilter[] {
            new InputFilter.LengthFilter(6)
        });

        LinearLayout.LayoutParams codeParams =
            new LinearLayout.LayoutParams(-1, -2);

        codeParams.topMargin = dp(12);
        codeInput.setLayoutParams(codeParams);

        layout.addView(codeInput);

        AlertDialog dialog = new AlertDialog.Builder(this)
            .setView(layout)
            .setNegativeButton("لغو", (d, w) -> d.dismiss())
            .setPositiveButton("اتصال", null)
            .create();

        dialog.setOnShowListener(d -> {

            Button confirm = dialog.getButton(
                AlertDialog.BUTTON_POSITIVE
            );

            confirm.setOnClickListener(v -> {

                String ip = ipInput.getText()
                    .toString().trim();

                String code = codeInput.getText()
                    .toString().trim();

                if (ip.isEmpty()) {
                    ipInput.setError("آدرس IP را وارد کنید");
                    return;
                }

                if (!code.matches("\\d{6}")) {
                    codeInput.setError(
                        "کد باید دقیقاً ۶ رقم باشد"
                    );
                    return;
                }

                dialog.dismiss();
                connect(ip, code);
            });
        });

        dialog.show();
    }

    private void connect(String ip, String code) {

        if (connected || connecting) return;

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

        connecting = true;

        updateStatus("در حال اتصال...", 1);

        try {

            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(intent);
            } else {
                startService(intent);
            }

        } catch (Exception error) {

            connecting = false;

            updateStatus(
                "خطا در شروع اتصال: " + error.getMessage(),
                0
            );
        }
    }

    private void disconnect() {

        Intent intent = new Intent(
            this,
            ScreenCaptureService.class
        );

        intent.setAction(
            ScreenCaptureService.ACTION_DISCONNECT
        );

        startService(intent);

        connected = false;
        connecting = false;

        updateStatus("در حال قطع اتصال...", 1);
    }

    private void requestScreenCapture() {

        if (!connected ||
            !ScreenCaptureService.isConnected()) {

            Toast.makeText(
                this,
                "ابتدا اتصال به لپ‌تاپ را برقرار کنید",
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
                    "امکان درخواست ضبط صفحه وجود ندارد",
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
                "مجوز نمایش صفحه داده نشد",
                Toast.LENGTH_SHORT
            ).show();

            return;
        }

        if (!ScreenCaptureService.isConnected()) {

            Toast.makeText(
                this,
                "اتصال لپ‌تاپ قطع شده است",
                Toast.LENGTH_SHORT
            ).show();

            return;
        }

        Intent intent = new Intent(
            this,
            ScreenCaptureService.class
        );

        intent.setAction(
            ScreenCaptureService.ACTION_START_CAPTURE
        );

        intent.putExtra(
            ScreenCaptureService.EXTRA_RESULT_CODE,
            resultCode
        );

        intent.putExtra(
            ScreenCaptureService.EXTRA_RESULT_DATA,
            data
        );

        try {

            startService(intent);

            Toast.makeText(
                this,
                "درخواست نمایش صفحه ارسال شد",
                Toast.LENGTH_SHORT
            ).show();

        } catch (Exception error) {

            Toast.makeText(
                this,
                "خطا: " + error.getMessage(),
                Toast.LENGTH_LONG
            ).show();
        }
    }

    private void updateStatus(String message, int color) {

        if (status != null) {

            status.setText("●  " + message);

            if (color == 2) {
                status.setTextColor(green);
            } else if (color == 1) {
                status.setTextColor(orange);
            } else {
                status.setTextColor(red);
            }
        }

        if (connectButton != null) {

            if (connected) {
                connectButton.setText("قطع اتصال  ×");
                connectButton.setEnabled(true);
            } else if (connecting) {
                connectButton.setText("لغو اتصال  ×");
                connectButton.setEnabled(true);
            } else {
                connectButton.setText("اتصال به لپ‌تاپ  +");
                connectButton.setEnabled(true);
            }
        }
    }

    private void addFeature(
        String icon,
        String name,
        String description,
        int color,
        boolean active
    ) {

        LinearLayout item = card();
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);

        TextView symbol = text(icon, 30, color);
        symbol.setGravity(Gravity.CENTER);

        item.addView(
            symbol,
            new LinearLayout.LayoutParams(dp(55), dp(65))
        );

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(dp(12), 0, 0, 0);

        TextView title = text(name, 16, Color.WHITE);
        title.setTypeface(null, Typeface.BOLD);

        TextView desc = text(
            description,
            11,
            Color.LTGRAY
        );

        info.addView(title);
        info.addView(desc);

        if (!active) {
            TextView label = text(
                "هنوز فعال نیست",
                10,
                Color.GRAY
            );

            info.addView(label);
        }

        item.addView(info);

        if (active) {
            item.setOnClickListener(v -> requestScreenCapture());
        } else {
            item.setAlpha(0.65f);
        }

        root.addView(item);
        space(10);
    }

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
            new int[] {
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
            new int[] { color, purple }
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
            new LinearLayout.LayoutParams(1, dp(height))
        );
    }

    private void spaceIn(LinearLayout box, int height) {

        View v = new View(this);

        box.addView(
            v,
            new LinearLayout.LayoutParams(1, dp(height))
        );
    }

    private int dp(int value) {

        return (int) (
            value *
            getResources().getDisplayMetrics().density
        );
    }

    @Override
    protected void onDestroy() {

        if (receiverRegistered) {
            unregisterReceiver(statusReceiver);
            receiverRegistered = false;
        }

        super.onDestroy();
    }
}
