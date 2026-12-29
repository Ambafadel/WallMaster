package com.wallmaster.app;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

/**
 * Full-screen preview of one stored image, with the fit mode picker for its
 * screen (fill / fit / stretch) and an "apply to this screen" action.
 * Reached by tapping a thumbnail in {@link MainActivity}.
 */
public class PreviewActivity extends Activity {

    public static final String EXTRA_TARGET = "target";
    public static final String EXTRA_NAME = "name";

    private int target;
    private String name;
    private ImageView imageView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        target = getIntent().getIntExtra(EXTRA_TARGET, WallpaperApplier.TARGET_HOME);
        name = getIntent().getStringExtra(EXTRA_NAME);
        if (name == null) {
            finish();
            return;
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(8, 8, 14));
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);

        TextView heading = new TextView(this);
        heading.setText(target == WallpaperApplier.TARGET_LOCK
                ? "🔒 معاينة — شاشة القفل" : "🏠 معاينة — الشاشة الرئيسية");
        heading.setTextSize(18);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setTextColor(Color.WHITE);
        root.addView(heading);

        TextView fileName = new TextView(this);
        fileName.setText(name);
        fileName.setTextSize(12);
        fileName.setTextColor(Color.argb(170, 255, 255, 255));
        root.addView(fileName);
        root.addView(spacer(dp(10)));

        imageView = new ImageView(this);
        imageView.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        imageView.setBackgroundColor(Color.rgb(20, 20, 30));
        File file = new File(WallpaperApplier.folderFor(this, target), name);
        Bitmap bitmap = WallpaperApplier.decodePreview(file);
        if (bitmap != null) {
            imageView.setImageBitmap(bitmap);
        }
        applyFitScale(WallpaperApplier.fitFor(this, target));
        root.addView(imageView);
        root.addView(spacer(dp(12)));

        TextView fitLabel = new TextView(this);
        fitLabel.setText("ملاءمة الصورة لهذه الشاشة:");
        fitLabel.setTextSize(14);
        fitLabel.setTextColor(Color.WHITE);
        root.addView(fitLabel);

        RadioGroup fitGroup = new RadioGroup(this);
        fitGroup.setOrientation(LinearLayout.HORIZONTAL);
        fitGroup.addView(fitRadio(WallpaperApplier.FIT_FILL, "ملء (قصّ ذكي)"));
        fitGroup.addView(fitRadio(WallpaperApplier.FIT_FIT, "احتواء كامل"));
        fitGroup.addView(fitRadio(WallpaperApplier.FIT_STRETCH, "تمديد"));
        String currentFit = WallpaperApplier.fitFor(this, target);
        for (int i = 0; i < fitGroup.getChildCount(); i++) {
            RadioButton rb = (RadioButton) fitGroup.getChildAt(i);
            if (currentFit.equals(rb.getTag())) {
                fitGroup.check(rb.getId());
            }
        }
        fitGroup.setOnCheckedChangeListener((group, checkedId) -> {
            RadioButton rb = (RadioButton) group.findViewById(checkedId);
            if (rb != null && rb.getTag() != null) {
                WallpaperApplier.setFitFor(this, target, String.valueOf(rb.getTag()));
                applyFitScale(String.valueOf(rb.getTag()));
            }
        });
        root.addView(fitGroup);
        root.addView(spacer(dp(10)));

        Button apply = button("✅ تطبيق هذه الصورة على هذه الشاشة", true);
        apply.setOnClickListener(v -> {
            String applied = WallpaperApplier.applySpecific(this, target, name);
            Toast.makeText(this,
                    applied != null ? "تم تطبيق الخلفية ✓" : "تعذّر تطبيق الصورة",
                    Toast.LENGTH_LONG).show();
            if (applied != null) {
                NotificationHelper.show(this);
                WallpaperWidgetProvider.updateAll(this);
                finish();
            }
        });
        root.addView(apply);

        Button back = button("↩ رجوع", false);
        back.setOnClickListener(v -> finish());
        root.addView(back);

        setContentView(root);
    }

    private RadioButton fitRadio(final String tag, String label) {
        RadioButton rb = new RadioButton(this);
        rb.setId(View.generateViewId());
        rb.setTag(tag);
        rb.setText(label);
        rb.setTextSize(14);
        rb.setTextColor(Color.WHITE);
        rb.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, dp(18), 0);
        rb.setLayoutParams(params);
        return rb;
    }

    private void applyFitScale(String fit) {
        if (WallpaperApplier.FIT_FIT.equals(fit)) {
            imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        } else if (WallpaperApplier.FIT_STRETCH.equals(fit)) {
            imageView.setScaleType(ImageView.ScaleType.FIT_XY);
        } else {
            imageView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        }
    }

    private Button button(String label, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(15);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        b.setMinHeight(dp(52));
        b.setPadding(dp(14), dp(10), dp(14), dp(10));
        b.setTextColor(Color.WHITE);
        GradientDrawable bg = new GradientDrawable();
        if (primary) {
            bg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{Color.rgb(23, 166, 115), Color.rgb(34, 197, 139)});
        } else {
            bg.setColor(Color.argb(28, 255, 255, 255));
            bg.setStroke(dp(1), Color.argb(90, 255, 255, 255));
        }
        bg.setCornerRadius(dp(14));
        b.setBackground(bg);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, dp(8), 0, 0);
        b.setLayoutParams(params);
        return b;
    }

    private View spacer(int px) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, px));
        return v;
    }

    private int dp(int value) {
        float scale = getResources().getDisplayMetrics().density;
        return Math.round(value * scale);
    }
}
