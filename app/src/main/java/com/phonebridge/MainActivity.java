
package com.phonebridge;

import android.app.Activity;
import android.app.AlertDialog;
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

import org.json.JSONObject;

public class MainActivity extends Activity {

    private LinearLayout root;
    private TextView status;
    private Button connectButton;

    private PhoneBridgeClient bridgeClient;

    private int blue = Color.rgb(35, 170, 255);
    private int purple = Color.rgb(145, 85, 255);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().setStatusBarColor(Color.rgb(10, 13, 28));
        getWindow().setNavigationBarColor(Color.rgb(10, 13, 28));

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(10, 13, 28));

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(28), dp(20), dp(25));

        scroll.addView(root);

        TextView logo = new TextView(this);
        logo.setText("◈ PHONE BRIDGE");
        logo.setTextSize(27);
        logo.setTextColor(blue);
        logo.setTypeface(Typeface.DEFAULT_BOLD);
        logo.setGravity(Gravity.CENTER);
        root.addView(logo);

        TextView subtitle = text(
                "YOUR DEVICES. ONE BRIDGE.", 11, Color.LTGRAY);
        subtitle.setGravity(Gravity.CENTER);
        root.addView(subtitle);

        space(30);

        LinearLayout connection = card();

        TextView connectionTitle =
                text("وضعیت اتصال", 20, Color.WHITE);
        connectionTitle.setTypeface(null, Typeface.BOLD);
        connection.addView(connectionTitle);

        spaceIn(connection, 12);

        status = text("●  قطع اتصال", 17,
                Color.rgb(255, 110, 130));
        connection.addView(status);

        TextView detail = text(
                "هنوز هیچ گوشی‌ای متصل نشده است.",
                13, Color.LTGRAY);
        connection.addView(detail);

        connectButton = button("اتصال به لپ‌تاپ  +", blue);
        connection.addView(connectButton);

        connectButton.setOnClickListener(v -> showPairDialog());

        root.addView(connection);

        space(22);

        TextView featuresTitle =
                text("امکانات اصلی", 21, Color.WHITE);
        featuresTitle.setTypeface(null, Typeface.BOLD);
        root.addView(featuresTitle);

        space(12);

        addFeature("▣", "نمایش صفحه گوشی",
                "تصویر زنده گوشی روی کامپیوتر", blue);

        addFeature("⌁", "کنترل لمسی",
                "کنترل گوشی با موس و کیبورد", purple);

        addFeature("♫", "انتقال صدا",
                "پخش صدای گوشی روی لپ‌تاپ", blue);

        addFeature("⇄", "انتقال فایل",
                "ارسال و دریافت فایل‌ها", purple);

        addFeature("♧", "اعلان‌ها",
                "مشاهده اعلان‌ها با اجازه کاربر", blue);

        space(22);

        TextView footer = text(
                "PHONE BRIDGE • VERSION 1.0",
                11, Color.GRAY);
        footer.setGravity(Gravity.CENTER);
        root.addView(footer);

        setContentView(scroll);
    }

    private void showPairDialog() {

        if (bridgeClient != null &&
                bridgeClient.isPaired()) {

            Toast.makeText(
                    this,
                    "اتصال در حال حاضر برقرار است",
                    Toast.LENGTH_SHORT
            ).show();

            return;
        }

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(22), dp(18), dp(22), dp(10));

        TextView title = text(
                "جفت‌سازی دستگاه", 20, Color.WHITE);
        title.setTypeface(null, Typeface.BOLD);
        layout.addView(title);

        TextView description = text(
                "آدرس IP لپ‌تاپ و کد ۶ رقمی نمایش‌داده‌شده در ویندوز را وارد کنید.",
                14, Color.LTGRAY);
        description.setPadding(0, dp(12), 0, dp(15));
        layout.addView(description);

        EditText ipInput = new EditText(this);
        ipInput.setHint("IP لپ‌تاپ، مثال: 192.168.1.104");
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
                .setNegativeButton("لغو", (d, w) -> d.dismiss())
                .setPositiveButton("اتصال", null)
                .create();

        dialog.setOnShowListener(d -> {

            Button confirm = dialog.getButton(
                    AlertDialog.BUTTON_POSITIVE);

            confirm.setOnClickListener(v -> {

                String ip = ipInput.getText()
                        .toString().trim();

                String code = codeInput.getText()
                        .toString().trim();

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

    private void startConnection(String ip, String code) {

        try {

            if (bridgeClient != null) {
                bridgeClient.disconnect();
                bridgeClient = null;
            }

            bridgeClient = new PhoneBridgeClient(this);

            setStatus(
                    "●  در حال اتصال...",
                    Color.rgb(255, 190, 80)
            );

            connectButton.setEnabled(false);

            bridgeClient.connect(
                    ip,
                    code,
                    new PhoneBridgeClient.MessageListener() {

                        @Override
                        public void onConnected() {
                            runOnUiThread(() -> {
                                setStatus(
                                        "●  ارتباط اولیه برقرار شد",
                                        blue
                                );
                            });
                        }

                        @Override
                        public void onMessage(JSONObject message) {

                            String type = message.optString(
                                    "type", ""
                            );

                            runOnUiThread(() -> {

                                switch (type) {

                                    case "PAIR_PENDING":

                                        setStatus(
                                                "●  منتظر تأیید ویندوز...",
                                                Color.rgb(255, 190, 80)
                                        );
                                        break;

                                    case "PAIR_APPROVED":

                                        setStatus(
                                                "●  درخواست تأیید شد",
                                                blue
                                        );
                                        break;

                                    case "SESSION_READY":

                                        setStatus(
                                                "●  اتصال برقرار است",
                                                Color.rgb(80, 220, 140)
                                        );

                                        Toast.makeText(
                                                MainActivity.this,
                                                "گوشی با موفقیت جفت شد!",
                                                Toast.LENGTH_LONG
                                        ).show();
                                        break;

                                    case "PAIR_REJECTED":

                                        setStatus(
                                                "●  درخواست اتصال رد شد",
                                                Color.rgb(255, 110, 130)
                                        );

                                        Toast.makeText(
                                                MainActivity.this,
                                                "درخواست اتصال پذیرفته نشد",
                                                Toast.LENGTH_LONG
                                        ).show();

                                        if (bridgeClient != null) {
                                            bridgeClient.disconnect();
                                        }

                                        break;

                                    case "SERVER_INFO":

                                        break;

                                    default:

                                        break;
                                }
                            });
                        }

                        @Override
                        public void onError(String error) {

                            runOnUiThread(() -> {

                                setStatus(
                                        "●  خطا در اتصال",
                                        Color.rgb(255, 110, 130)
                                );

                                connectButton.setEnabled(true);

                                Toast.makeText(
                                        MainActivity.this,
                                        error,
                                        Toast.LENGTH_LONG
                                ).show();
                            });
                        }

                        @Override
                        public void onDisconnected() {

                            runOnUiThread(() -> {

                                setStatus(
                                        "●  قطع اتصال",
                                        Color.rgb(255, 110, 130)
                                );

                                connectButton.setEnabled(true);
                            });
                        }
                    }
            );

        } catch (Exception error) {

            setStatus(
                    "●  خطا در راه‌اندازی",
                    Color.rgb(255, 110, 130)
            );

            connectButton.setEnabled(true);

            Toast.makeText(
                    this,
                    "خطا: " + error.getMessage(),
                    Toast.LENGTH_LONG
            ).show();
        }
    }

    private void setStatus(String message, int color) {

        if (status != null) {
            status.setText(message);
            status.setTextColor(color);
        }
    }

    private void addFeature(String icon, String name,
                            String description, int color) {

        LinearLayout item = card();
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);

        TextView symbol = text(icon, 30, color);
        symbol.setGravity(Gravity.CENTER);
        item.addView(symbol, new LinearLayout.LayoutParams(
                dp(55), dp(65)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(dp(12), 0, 0, 0);

        TextView title = text(name, 16, Color.WHITE);
        title.setTypeface(null, Typeface.BOLD);

        TextView desc = text(description, 11, Color.LTGRAY);

        info.addView(title);
        info.addView(desc);
        item.addView(info);

        item.setOnClickListener(v ->
                Toast.makeText(this,
                        "این قابلیت هنوز پیاده‌سازی نشده است",
                        Toast.LENGTH_SHORT).show());

        root.addView(item);
        space(10);
    }

    private LinearLayout card() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(18), dp(18), dp(18));

        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{
                        Color.rgb(28, 38, 65),
                        Color.rgb(20, 23, 45)
                });

        bg.setCornerRadius(dp(20));
        bg.setStroke(dp(1), Color.rgb(55, 90, 145));
        box.setBackground(bg);

        box.setLayoutParams(
                new LinearLayout.LayoutParams(-1, -2));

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
                new int[]{color, purple});

        bg.setCornerRadius(dp(15));
        b.setBackground(bg);

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(-1, dp(52));
        params.topMargin = dp(18);
        b.setLayoutParams(params);

        return b;
    }

    private TextView text(String value, int size, int color) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private void space(int height) {
        View v = new View(this);
        root.addView(v, new LinearLayout.LayoutParams(
                1, dp(height)));
    }

    private void spaceIn(LinearLayout box, int height) {
        View v = new View(this);
        box.addView(v, new LinearLayout.LayoutParams(
                1, dp(height)));
    }

    private int dp(int value) {
        return (int) (value *
                getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {

        if (bridgeClient != null) {
            bridgeClient.disconnect();
            bridgeClient = null;
        }

        super.onDestroy();
    }
}
