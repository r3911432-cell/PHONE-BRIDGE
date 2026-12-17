
package com.phonebridge;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private LinearLayout root;
    private TextView status;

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

        // Logo
        TextView logo = new TextView(this);
        logo.setText("◈ PHONE BRIDGE");
        logo.setTextSize(27);
        logo.setTextColor(blue);
        logo.setTypeface(Typeface.DEFAULT_BOLD);
        logo.setGravity(Gravity.CENTER);
        root.addView(logo);

        TextView subtitle = text("YOUR DEVICES. ONE BRIDGE.", 11,
                Color.LTGRAY);
        subtitle.setGravity(Gravity.CENTER);
        root.addView(subtitle);

        space(30);

        // Connection card
        LinearLayout connection = card();

        TextView connectionTitle = text("وضعیت اتصال", 20, Color.WHITE);
        connectionTitle.setTypeface(null, Typeface.BOLD);
        connection.addView(connectionTitle);

        spaceIn(connection, 12);

        status = text("●  قطع اتصال", 17,
                Color.rgb(255, 110, 130));
        connection.addView(status);

        TextView detail = text(
                "هنوز هیچ گوشی‌ای متصل نشده است.", 13,
                Color.LTGRAY);
        connection.addView(detail);

        Button connect = button("اتصال به گوشی  +", blue);
        connection.addView(connect);

        connect.setOnClickListener(v -> {
            status.setText("●  آماده جفت‌سازی");
            status.setTextColor(blue);
            Toast.makeText(this,
                    "مرحله اتصال در حال توسعه است",
                    Toast.LENGTH_SHORT).show();
        });

        root.addView(connection);

        space(22);

        TextView featuresTitle = text("امکانات اصلی", 21, Color.WHITE);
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
                "مشاهده اعلان‌های گوشی با اجازه کاربر", blue);

        space(22);

        TextView footer = text(
                "PHONE BRIDGE  •  VERSION 1.0",
                11, Color.GRAY);
        footer.setGravity(Gravity.CENTER);
        root.addView(footer);

        setContentView(scroll);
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
                        "این قابلیت در مرحله بعد پیاده‌سازی می‌شود",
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
                new int[] {
                        Color.rgb(28, 38, 65),
                        Color.rgb(20, 23, 45)
                });

        bg.setCornerRadius(dp(20));
        bg.setStroke(dp(1), Color.rgb(55, 90, 145));

        box.setBackground(bg);

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(
                        -1, -2);

        box.setLayoutParams(params);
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
                new int[] { color, purple });

        bg.setCornerRadius(dp(15));
        b.setBackground(bg);

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(
                        -1, dp(52));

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
}
