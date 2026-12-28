package com.wallmaster.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import android.widget.Switch;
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
 * WallMaster main screen (built programmatically — no layout XML needed).
 *
 * <p>Professional layout on a dark gradient background:
 * <ul>
 *   <li>A dedicated card per screen — home and lock each have their OWN image
 *       set, thumbnail strip (tap a thumbnail to apply it instantly, ✕ to
 *       delete), and apply/clear actions.</li>
 *   <li>A rotation card with independent home/lock switches, interval picker,
 *       and start/stop controls.</li>
 *   <li>A live status card summarising both sets and the scheduler.</li>
 * </ul>
 * Picked images are copied into {@code files/home} / {@code files/lock} by
 * {@link WallpaperApplier} so rotation works even if originals move.
 */
public class MainActivity extends Activity {

    private static final int REQ_PICK_HOME = 42;
    private static final int REQ_PICK_LOCK = 43;

    private static final long[] INTERVALS_MS = {
            3_600_000L,                 // hourly
            6 * 3_600_000L,             // every 6 hours
            24 * 3_600_000L,            // daily
            7 * 24 * 3_600_000L         // weekly
    };
    private static final String[] INTERVAL_LABELS = {
            "كل ساعة", "كل 6 ساعات", "يوميًا", "أسبوعيًا"
    };

    // Palette (kept in code so the app needs zero resources beyond the icon).
    private static final int WHITE = Color.WHITE;
    private static final int MUTED = Color.argb(185, 255, 255, 255);
    private static final int VIOLET_1 = Color.rgb(108, 123, 255);
    private static final int VIOLET_2 = Color.rgb(139, 91, 255);
    private static final int GREEN_1 = Color.rgb(23, 166, 115);
    private static final int GREEN_2 = Color.rgb(34, 197, 139);
    private static final int RED = Color.rgb(255, 90, 107);

    private SharedPreferences prefs;

    private LinearLayout homePreview;
    private LinearLayout lockPreview;
    private TextView homeEmpty;
    private TextView lockEmpty;
    private TextView homeCount;
    private TextView lockCount;
    private Switch rotateHomeSwitch;
    private Switch rotateLockSwitch;
    private Spinner intervalSpinner;
    private TextView statusView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = WallpaperApplier.prefs(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackground(gradient(
                new int[]{Color.rgb(18, 20, 42), Color.rgb(43, 32, 84)},
                GradientDrawable.Orientation.TOP_BOTTOM, 0));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(18);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        TextView title = text("WallMaster", 30, WHITE, true);
        root.addView(title);
        root.addView(text("خلفيات الشاشة الرئيسية والقفل — تلقائيًا وباحترافية",
                14, MUTED, false));
        root.addView(spacer(16));

        root.addView(buildTargetCard(WallpaperApplier.TARGET_HOME, "🏠 صور الشاشة الرئيسية"));
        root.addView(buildTargetCard(WallpaperApplier.TARGET_LOCK, "🔒 صور شاشة القفل"));
        root.addView(buildRotationCard());
        root.addView(buildStatusCard());

        setContentView(scroll);
        refreshAll();
    }

    // -- cards -----------------------------------------------------------------

    private LinearLayout buildTargetCard(final int target, String titleText) {
        LinearLayout card = cardLayout();
        card.addView(text(titleText, 17, WHITE, true));

        TextView count = text("", 13, MUTED, false);
        card.addView(count);
        card.addView(spacer(8));

        HorizontalScrollView strip = new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        LinearLayout preview = new LinearLayout(this);
        preview.setOrientation(LinearLayout.HORIZONTAL);
        strip.addView(preview);
        card.addView(strip);

        TextView empty = text("لا توجد صور بعد — أضف صور هذه الشاشة من الزر بالأسفل.",
                13, MUTED, false);
        card.addView(empty);
        card.addView(spacer(6));

        Button pick = primaryButton("📷 اختيار صور لهذه الشاشة", VIOLET_1, VIOLET_2);
        pick.setOnClickListener(v -> pickImages(target));
        card.addView(pick);

        Button apply = ghostButton("▶ تطبيق الصورة التالية على هذه الشاشة", GREEN_2);
        apply.setOnClickListener(v -> applyNextFor(target));
        card.addView(apply);

        Button clear = ghostButton("🗑 مسح كل صور هذه الشاشة", RED);
        clear.setOnClickListener(v -> {
            WallpaperApplier.clearImages(this, target);
            refreshAll();
            Toast.makeText(this, "تم مسح صور هذه الشاشة", Toast.LENGTH_SHORT).show();
        });
        card.addView(clear);

        if (target == WallpaperApplier.TARGET_HOME) {
            homePreview = preview;
            homeEmpty = empty;
            homeCount = count;
        } else {
            lockPreview = preview;
            lockEmpty = empty;
            lockCount = count;
        }
        return card;
    }

    private LinearLayout buildRotationCard() {
        LinearLayout card = cardLayout();
        card.addView(text("🔄 التدوير التلقائي", 17, WHITE, true));
        card.addView(spacer(4));
        card.addView(text("كل شاشة تُدوَّر من مجموعتها الخاصة فقط.",
                13, MUTED, false));
        card.addView(spacer(8));

        rotateHomeSwitch = switchRow("تدوير الشاشة الرئيسية", WallpaperApplier.KEY_ROTATE_HOME);
        card.addView(rotateHomeSwitch);

        rotateLockSwitch = switchRow("تدوير شاشة القفل", WallpaperApplier.KEY_ROTATE_LOCK);
        card.addView(rotateLockSwitch);
        card.addView(spacer(8));

        card.addView(text("الفاصل الزمني بين كل تغيير:", 14, WHITE, false));
        intervalSpinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, INTERVAL_LABELS);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        intervalSpinner.setAdapter(adapter);
        intervalSpinner.setBackground(roundRect(Color.argb(255, 244, 245, 255), 12, 0, 0));
        intervalSpinner.setPadding(dp(8), dp(4), dp(8), dp(4));
        LinearLayout.LayoutParams spinnerParams = matchWrapParams();
        spinnerParams.setMargins(0, dp(6), 0, dp(4));
        intervalSpinner.setLayoutParams(spinnerParams);
        card.addView(intervalSpinner);
        card.addView(spacer(8));

        Button start = primaryButton("▶ بدء التدوير التلقائي", GREEN_1, GREEN_2);
        start.setOnClickListener(v -> startRotation());
        card.addView(start);

        Button applyNow = ghostButton("⚡ تطبيق التالية الآن للشاشات المفعّلة", VIOLET_1);
        applyNow.setOnClickListener(v -> applyEnabledNext());
        card.addView(applyNow);

        Button stop = ghostButton("⏹ إيقاف التدوير التلقائي", RED);
        stop.setOnClickListener(v -> stopRotation());
        card.addView(stop);

        return card;
    }

    private LinearLayout buildStatusCard() {
        LinearLayout card = cardLayout();
        card.addView(text("📊 الحالة", 17, WHITE, true));
        card.addView(spacer(6));
        statusView = text("", 14, WHITE, false);
        card.addView(statusView);
        return card;
    }

    private Switch switchRow(String label, final String prefKey) {
        Switch toggle = new Switch(this);
        toggle.setText(label);
        toggle.setTextSize(15);
        toggle.setTextColor(WHITE);
        toggle.setChecked(prefs.getBoolean(prefKey, true));
        toggle.setOnCheckedChangeListener((button, isChecked) ->
                prefs.edit().putBoolean(prefKey, isChecked).apply());
        LinearLayout.LayoutParams params = matchWrapParams();
        params.setMargins(0, dp(4), 0, dp(4));
        toggle.setLayoutParams(params);
        return toggle;
    }

    // -- actions -----------------------------------------------------------------

    private void pickImages(int target) {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        int requestCode = target == WallpaperApplier.TARGET_LOCK ? REQ_PICK_LOCK : REQ_PICK_HOME;
        startActivityForResult(
                Intent.createChooser(intent, "اختر صور الخلفيات"), requestCode);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        int target = requestCode == REQ_PICK_LOCK
                ? WallpaperApplier.TARGET_LOCK : WallpaperApplier.TARGET_HOME;
        if (requestCode != REQ_PICK_HOME && requestCode != REQ_PICK_LOCK) {
            return;
        }
        if (resultCode != RESULT_OK || data == null) {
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
        int copied = copyImages(uris, target);
        refreshAll();
        Toast.makeText(this,
                copied > 0 ? ("تمت إضافة " + copied + " صورة ✓ لهذه الشاشة")
                        : "تعذّر نسخ الصور المختارة",
                Toast.LENGTH_LONG).show();
    }

    /** Copies picked images into this target's own folder; returns the count. */
    private int copyImages(List<Uri> uris, int target) {
        File folder = WallpaperApplier.folderFor(this, target);
        Set<String> images = new HashSet<>(WallpaperApplier.imagesFor(this, target));
        int copied = 0;
        byte[] buffer = new byte[8192];
        for (Uri uri : uris) {
            String prefix = target == WallpaperApplier.TARGET_LOCK ? "lock_" : "home_";
            String name = prefix + System.currentTimeMillis() + "_" + copied + ".jpg";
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
            prefs.edit()
                    .putStringSet(WallpaperApplier.keyFor(target), new HashSet<>(images))
                    .apply();
        }
        return copied;
    }

    private void applyNextFor(int target) {
        String applied = WallpaperApplier.applyNext(this, target);
        refreshAll();
        Toast.makeText(this,
                applied != null ? "تم تطبيق الخلفية على هذه الشاشة ✓"
                        : "لا توجد صور في مجموعة هذه الشاشة بعد",
                Toast.LENGTH_LONG).show();
    }

    private void applyEnabledNext() {
        boolean homeOn = rotateHomeSwitch.isChecked();
        boolean lockOn = rotateLockSwitch.isChecked();
        String home = homeOn ? WallpaperApplier.applyNext(this, WallpaperApplier.TARGET_HOME) : null;
        String lock = lockOn ? WallpaperApplier.applyNext(this, WallpaperApplier.TARGET_LOCK) : null;
        refreshAll();
        if (home == null && lock == null) {
            Toast.makeText(this, "لا توجد صور للشاشات المفعّلة — أضف صورًا أو فعّل شاشة أخرى",
                    Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, "تم التطبيق ✓", Toast.LENGTH_SHORT).show();
        }
    }

    private void startRotation() {
        long intervalMs = INTERVALS_MS[intervalSpinner.getSelectedItemPosition()];
        prefs.edit()
                .putLong(WallpaperApplier.KEY_INTERVAL_MS, intervalMs)
                .putBoolean(WallpaperApplier.KEY_ROTATE_HOME, rotateHomeSwitch.isChecked())
                .putBoolean(WallpaperApplier.KEY_ROTATE_LOCK, rotateLockSwitch.isChecked())
                .apply();
        RotationScheduler.schedule(this, intervalMs);
        refreshAll();
        Toast.makeText(this, "بدأ التدوير التلقائي ✓", Toast.LENGTH_SHORT).show();
    }

    private void stopRotation() {
        prefs.edit().putLong(WallpaperApplier.KEY_INTERVAL_MS, -1L).apply();
        RotationScheduler.cancel(this);
        refreshAll();
        Toast.makeText(this, "تم إيقاف التدوير التلقائي", Toast.LENGTH_SHORT).show();
    }

    // -- rendering -------------------------------------------------------------

    private void refreshAll() {
        refreshPreview(WallpaperApplier.TARGET_HOME);
        refreshPreview(WallpaperApplier.TARGET_LOCK);

        // Sync rotation controls from prefs (listeners re-save harmlessly).
        rotateHomeSwitch.setChecked(prefs.getBoolean(WallpaperApplier.KEY_ROTATE_HOME, true));
        rotateLockSwitch.setChecked(prefs.getBoolean(WallpaperApplier.KEY_ROTATE_LOCK, true));

        long intervalMs = prefs.getLong(WallpaperApplier.KEY_INTERVAL_MS, -1L);
        for (int i = 0; i < INTERVALS_MS.length; i++) {
            if (INTERVALS_MS[i] == intervalMs) {
                intervalSpinner.setSelection(i);
                break;
            }
        }
        refreshStatus(intervalMs);
    }

    private void refreshPreview(final int target) {
        LinearLayout container = target == WallpaperApplier.TARGET_LOCK ? lockPreview : homePreview;
        TextView empty = target == WallpaperApplier.TARGET_LOCK ? lockEmpty : homeEmpty;
        TextView count = target == WallpaperApplier.TARGET_LOCK ? lockCount : homeCount;
        if (container == null) {
            return;
        }
        container.removeAllViews();
        List<String> names = WallpaperApplier.sortedImagesFor(this, target);
        String last = WallpaperApplier.lastFor(this, target);

        empty.setVisibility(names.isEmpty() ? View.VISIBLE : View.GONE);
        count.setText(names.size() + " صورة محفوظة"
                + (last != null ? " • آخر مطبقة الآن: " + shortName(last) : ""));

        for (String name : names) {
            container.addView(thumbnailView(target, name, name.equals(last)));
        }
    }

    /**
     * One gallery thumbnail: tap applies that exact image to its screen,
     * the ✕ badge deletes it, and a green ring marks the currently applied one.
     */
    private View thumbnailView(final int target, final String name, boolean isCurrent) {
        FrameLayout frame = new FrameLayout(this);
        int size = dp(78);
        LinearLayout.LayoutParams frameParams = new LinearLayout.LayoutParams(size, size);
        frameParams.setMargins(0, 0, dp(10), dp(4));
        frame.setLayoutParams(frameParams);
        frame.setPadding(dp(3), dp(3), dp(3), dp(3));
        frame.setBackground(isCurrent
                ? roundRect(Color.TRANSPARENT, 14, GREEN_2, 2)
                : roundRect(Color.argb(45, 255, 255, 255), 14, Color.TRANSPARENT, 0));

        ImageView image = new ImageView(this);
        image.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap thumb = WallpaperApplier.decodeThumbnail(
                new File(WallpaperApplier.folderFor(this, target), name));
        if (thumb != null) {
            image.setImageBitmap(thumb);
        }
        image.setContentDescription(name);
        image.setOnClickListener(v -> {
            String applied = WallpaperApplier.applySpecific(this, target, name);
            refreshAll();
            Toast.makeText(this,
                    applied != null ? "تم تطبيق هذه الصورة الآن ✓" : "تعذّر تطبيق الصورة",
                    Toast.LENGTH_SHORT).show();
        });
        frame.addView(image);

        TextView delete = text("✕", 11, WHITE, true);
        delete.setGravity(Gravity.CENTER);
        GradientDrawable badge = new GradientDrawable();
        badge.setShape(GradientDrawable.OVAL);
        badge.setColor(RED);
        delete.setBackground(badge);
        delete.setLayoutParams(new FrameLayout.LayoutParams(
                dp(22), dp(22), Gravity.TOP | Gravity.END));
        delete.setOnClickListener(v -> {
            WallpaperApplier.deleteImage(this, target, name);
            refreshAll();
            Toast.makeText(this, "تم حذف الصورة", Toast.LENGTH_SHORT).show();
        });
        frame.addView(delete);

        return frame;
    }

    private void refreshStatus(long intervalMs) {
        int homeCountValue = WallpaperApplier.imagesFor(this, WallpaperApplier.TARGET_HOME).size();
        int lockCountValue = WallpaperApplier.imagesFor(this, WallpaperApplier.TARGET_LOCK).size();
        String lastHome = WallpaperApplier.lastFor(this, WallpaperApplier.TARGET_HOME);
        String lastLock = WallpaperApplier.lastFor(this, WallpaperApplier.TARGET_LOCK);

        StringBuilder sb = new StringBuilder();
        sb.append("🏠 الشاشة الرئيسية: ").append(homeCountValue).append(" صورة");
        if (lastHome != null) {
            sb.append(" — الحالية: ").append(shortName(lastHome));
        }
        sb.append("\n🔒 شاشة القفل: ").append(lockCountValue).append(" صورة");
        if (lastLock != null) {
            sb.append(" — الحالية: ").append(shortName(lastLock));
        }
        sb.append("\n🔄 التدوير التلقائي: ");
        if (intervalMs > 0) {
            sb.append("يعمل كل ").append(labelForInterval(intervalMs));
            sb.append(" للشاشات المفعّلة أعلاه (لكل شاشة مجموعتها الخاصة)");
        } else {
            sb.append("متوقف — فعّله من البطاقة أعلاه");
        }
        statusView.setText(sb.toString());
    }

    // -- small builders / helpers ------------------------------------------------

    private LinearLayout cardLayout() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        card.setPadding(pad, pad, pad, pad);
        card.setBackground(roundRect(Color.argb(32, 255, 255, 255), 18,
                Color.argb(55, 255, 255, 255), 1));
        card.setElevation(dp(4));
        LinearLayout.LayoutParams params = matchWrapParams();
        params.setMargins(0, 0, 0, dp(14));
        card.setLayoutParams(params);
        return card;
    }

    private Button primaryButton(String label, int color1, int color2) {
        Button button = baseButton(label);
        button.setTextColor(WHITE);
        button.setBackground(gradient(
                new int[]{color1, color2}, GradientDrawable.Orientation.LEFT_RIGHT, 14));
        return button;
    }

    private Button ghostButton(String label, int color) {
        Button button = baseButton(label);
        button.setTextColor(color);
        button.setBackground(roundRect(
                Color.argb(28, 255, 255, 255), 14, withAlpha(color, 110), 1));
        return button;
    }

    private Button baseButton(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(15);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setAllCaps(false);
        button.setMinHeight(dp(50));
        button.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams params = matchWrapParams();
        params.setMargins(0, dp(8), 0, 0);
        button.setLayoutParams(params);
        return button;
    }

    private TextView text(String value, int sp, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color);
        if (bold) {
            view.setTypeface(Typeface.DEFAULT_BOLD);
        }
        return view;
    }

    private View spacer(int heightDp) {
        View view = new View(this);
        view.setLayoutParams(new LinearLayout.LayoutParams(1, dp(heightDp)));
        return view;
    }

    private LinearLayout.LayoutParams matchWrapParams() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private GradientDrawable gradient(int[] colors, GradientDrawable.Orientation orientation,
                                      int cornerDp) {
        GradientDrawable drawable = new GradientDrawable(orientation, colors);
        if (cornerDp > 0) {
            drawable.setCornerRadius(dp(cornerDp));
        }
        return drawable;
    }

    private GradientDrawable roundRect(int fill, int cornerDp, int strokeColor, int strokeDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(cornerDp));
        if (strokeDp > 0 && strokeColor != Color.TRANSPARENT) {
            drawable.setStroke(dp(strokeDp), strokeColor);
        }
        return drawable;
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    private int dp(int value) {
        float scale = getResources().getDisplayMetrics().density;
        return Math.round(value * scale);
    }

    private static String shortName(String name) {
        return name.length() <= 24 ? name : name.substring(0, 24) + "…";
    }

    private static String labelForInterval(long intervalMs) {
        for (int i = 0; i < INTERVALS_MS.length; i++) {
            if (INTERVALS_MS[i] == intervalMs) {
                return INTERVAL_LABELS[i];
            }
        }
        return "—";
    }
}
