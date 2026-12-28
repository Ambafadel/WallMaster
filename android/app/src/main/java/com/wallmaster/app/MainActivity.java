package com.wallmaster.app;

import android.app.Activity;
import android.app.WallpaperManager;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * WallMaster main screen (built programmatically — no layout XML needed):
 * pick images, apply now to home / lock / both, and start automatic rotation.
 *
 * <p>Picked images are copied into the app's internal storage so rotation can
 * keep working after the originals move or the picker permission fades.
 */
public class MainActivity extends Activity {

    private static final int REQ_PICK_IMAGES = 42;

    private static final long[] INTERVALS_MS = {
            3_600_000L,                 // hourly
            6 * 3_600_000L,             // every 6 hours
            24 * 3_600_000L,            // daily
            7 * 24 * 3_600_000L         // weekly
    };
    private static final String[] INTERVAL_LABELS = {
            "كل ساعة", "كل 6 ساعات", "يوميًا", "أسبوعيًا"
    };

    private SharedPreferences prefs;
    private TextView statusView;
    private Spinner intervalSpinner;
    private RadioGroup targetGroup;
    private int homeRadioId;
    private int lockRadioId;
    private int bothRadioId;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = WallpaperApplier.prefs(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("WallMaster — خلفيات تلقائية");
        title.setTextSize(20);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("اختر صورك، ثم طبّقها على الشاشة الرئيسية و/أو شاشة القفل — الآن أو تلقائيًا على مدار الساعة.");
        root.addView(subtitle);
        root.addView(spacer());

        Button pickButton = new Button(this);
        pickButton.setText("📷 اختيار صور الخلفيات");
        pickButton.setOnClickListener(v -> pickImages());
        root.addView(pickButton);
        root.addView(spacer());

        TextView targetLabel = new TextView(this);
        targetLabel.setText("الشاشات المستهدفة:");
        root.addView(targetLabel);

        targetGroup = new RadioGroup(this);
        homeRadioId = View.generateViewId();
        lockRadioId = View.generateViewId();
        bothRadioId = View.generateViewId();
        targetGroup.addView(radio(homeRadioId, "الشاشة الرئيسية فقط"));
        targetGroup.addView(radio(lockRadioId, "شاشة القفل فقط"));
        targetGroup.addView(radio(bothRadioId, "الشاشتان معًا"));
        targetGroup.check(bothRadioId);
        root.addView(targetGroup);
        root.addView(spacer());

        Button applyHome = new Button(this);
        applyHome.setText("تطبيق الآن على الرئيسية");
        applyHome.setOnClickListener(v -> applyNow(WallpaperManager.FLAG_SYSTEM));
        root.addView(applyHome);

        Button applyLock = new Button(this);
        applyLock.setText("تطبيق الآن على شاشة القفل");
        applyLock.setOnClickListener(v -> applyNow(WallpaperManager.FLAG_LOCK));
        root.addView(applyLock);

        Button applyBoth = new Button(this);
        applyBoth.setText("تطبيق الآن على الشاشتين");
        applyBoth.setOnClickListener(
                v -> applyNow(WallpaperManager.FLAG_SYSTEM | WallpaperManager.FLAG_LOCK));
        root.addView(applyBoth);
        root.addView(spacer());

        TextView intervalLabel = new TextView(this);
        intervalLabel.setText("التدوير التلقائي كل:");
        root.addView(intervalLabel);

        intervalSpinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, INTERVAL_LABELS);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        intervalSpinner.setAdapter(adapter);
        root.addView(intervalSpinner);

        Button startButton = new Button(this);
        startButton.setText("▶ بدء التدوير التلقائي");
        startButton.setOnClickListener(v -> startRotation());
        root.addView(startButton);

        Button stopButton = new Button(this);
        stopButton.setText("⏹ إيقاف التدوير التلقائي");
        stopButton.setOnClickListener(v -> stopRotation());
        root.addView(stopButton);
        root.addView(spacer());

        statusView = new TextView(this);
        root.addView(statusView);

        setContentView(root);
        refreshStatus();
    }

    private RadioButton radio(int id, String label) {
        RadioButton button = new RadioButton(this);
        button.setId(id);
        button.setText(label);
        return button;
    }

    private View spacer() {
        View view = new View(this);
        view.setLayoutParams(new LinearLayout.LayoutParams(1, dp(12)));
        return view;
    }

    private int dp(int value) {
        float scale = getResources().getDisplayMetrics().density;
        return Math.round(value * scale);
    }

    private int currentTargetFlag() {
        int checked = targetGroup.getCheckedRadioButtonId();
        if (checked == homeRadioId) {
            return WallpaperManager.FLAG_SYSTEM;
        }
        if (checked == lockRadioId) {
            return WallpaperManager.FLAG_LOCK;
        }
        return WallpaperManager.FLAG_SYSTEM | WallpaperManager.FLAG_LOCK;
    }

    private void pickImages() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(
                Intent.createChooser(intent, "اختر صور الخلفيات"), REQ_PICK_IMAGES);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK_IMAGES || resultCode != RESULT_OK || data == null) {
            return;
        }
        List<Uri> uris = new ArrayList<>();
        if (data.getData() != null) {
            uris.add(data.getData());
        }
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                uris.add(clip.getItemAt(i).getUri());
            }
        }
        int copied = copyImages(uris);
        refreshStatus();
        Toast.makeText(this,
                copied > 0 ? ("تمت إضافة " + copied + " صورة ✓")
                        : "تعذّر نسخ الصور المختارة",
                Toast.LENGTH_LONG).show();
    }

    /** Copies picked images into internal storage; returns how many succeeded. */
    private int copyImages(List<Uri> uris) {
        File folder = WallpaperApplier.imageFolder(this);
        folder.mkdirs();
        // Copy into a NEW set: mutating the set returned by getStringSet()
        // in place is not guaranteed to persist.
        Set<String> images = new HashSet<>(
                prefs.getStringSet(WallpaperApplier.KEY_IMAGES, Collections.emptySet()));
        int copied = 0;
        byte[] buffer = new byte[8192];
        for (Uri uri : uris) {
            String name = "img_" + System.currentTimeMillis() + "_" + copied + ".jpg";
            try (InputStream in = getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(new File(folder, name))) {
                if (in == null) {
                    continue;
                }
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                }
                images.add(name);
                copied++;
            } catch (Exception ignored) {
                // Skip unreadable images; the rest still get copied.
            }
        }
        if (copied > 0) {
            prefs.edit().putStringSet(WallpaperApplier.KEY_IMAGES, images).apply();
        }
        return copied;
    }

    private void applyNow(int which) {
        prefs.edit().putInt(WallpaperApplier.KEY_TARGETS_FLAG, which).apply();
        String applied = WallpaperApplier.applyNext(this, which);
        refreshStatus();
        Toast.makeText(this,
                applied != null ? ("تم تطبيق الخلفية ✓")
                        : "لا توجد صور بعد — اختر صور الخلفيات أولًا",
                Toast.LENGTH_LONG).show();
    }

    private void startRotation() {
        long intervalMs = INTERVALS_MS[intervalSpinner.getSelectedItemPosition()];
        prefs.edit()
                .putLong(WallpaperApplier.KEY_INTERVAL_MS, intervalMs)
                .putInt(WallpaperApplier.KEY_TARGETS_FLAG, currentTargetFlag())
                .apply();
        RotationScheduler.schedule(this, intervalMs);
        refreshStatus();
        Toast.makeText(this, "بدأ التدوير التلقائي ✓", Toast.LENGTH_SHORT).show();
    }

    private void stopRotation() {
        prefs.edit().putLong(WallpaperApplier.KEY_INTERVAL_MS, -1L).apply();
        RotationScheduler.cancel(this);
        refreshStatus();
        Toast.makeText(this, "تم إيقاف التدوير التلقائي", Toast.LENGTH_SHORT).show();
    }

    private void refreshStatus() {
        Set<String> images = prefs.getStringSet(
                WallpaperApplier.KEY_IMAGES, Collections.emptySet());
        long intervalMs = prefs.getLong(WallpaperApplier.KEY_INTERVAL_MS, -1L);
        String last = prefs.getString(WallpaperApplier.KEY_LAST_IMAGE, null);

        StringBuilder text = new StringBuilder();
        text.append("الصور المحفوظة: ").append(images.size()).append("\n");
        text.append("آخر خلفية مطبقة: ").append(last == null ? "—" : last).append("\n");
        if (intervalMs > 0) {
            text.append("التدوير التلقائي: يعمل (كل ")
                    .append(intervalMs / 3_600_000L)
                    .append(" ساعة تقريبًا)\n");
        } else {
            text.append("التدوير التلقائي: متوقف\n");
        }
        statusView.setText(text.toString());
    }
}
