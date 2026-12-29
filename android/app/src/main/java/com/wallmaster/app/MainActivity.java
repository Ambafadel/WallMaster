package com.wallmaster.app;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * WallMaster main screen (built programmatically — no layout XML needed).
 *
 * <p>Professional dark-gradient card UI, in Arabic:
 * <ul>
 *   <li>One card per screen (home / lock), each with its OWN image set:
 *       pick individual images or link a whole folder (SAF tree, re-synced
 *       automatically as new images appear), a thumbnail strip (tap →
 *       full-screen preview with per-screen fit mode, ✕ → delete, green
 *       ring → currently applied), and apply-next / undo / clear actions.</li>
 *   <li>A rotation card with independent enable-switches and intervals per
 *       screen, plus a persistent notification and home-screen widget.</li>
 *   <li>An online library card (Picsum) to download fresh wallpapers into
 *       either set, and a backup card to export/import everything as zip.</li>
 *   <li>A live status card summarising both sets and both schedules.</li>
 * </ul>
 */
public class MainActivity extends Activity {

    private static final int REQ_PICK_HOME = 42;
    private static final int REQ_PICK_LOCK = 43;
    private static final int REQ_TREE_HOME = 44;
    private static final int REQ_TREE_LOCK = 45;
    private static final int REQ_NOTIFICATIONS = 46;
    private static final int REQ_EXPORT = 47;
    private static final int REQ_IMPORT = 48;

    private static final long[] INTERVALS_MS = {
            3_600_000L,                 // hourly
            6 * 3_600_000L,             // every 6 hours
            24 * 3_600_000L,            // daily
            7 * 24 * 3_600_000L         // weekly
    };
    private static final String[] INTERVAL_LABELS = {
            "كل ساعة", "كل 6 ساعات", "يوميًا", "أسبوعيًا"
    };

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
    private Button homeSyncButton;
    private Button lockSyncButton;
    private Button homeUnlinkButton;
    private Button lockUnlinkButton;

    private Switch rotateHomeSwitch;
    private Switch rotateLockSwitch;
    private Spinner homeIntervalSpinner;
    private Spinner lockIntervalSpinner;
    private TextView statusView;
    // True while refreshAll() sets spinner selections programmatically, so
    // the selection listener does not overwrite the saved choice (1.2.1 fix).
    private boolean suppressIntervalListener;

    private LinearLayout onlinePreview;
    private TextView onlineStatus;
    private RadioGroup onlineTargetGroup;
    private int onlineHomeRadioId;
    private int onlineLockRadioId;
    private final List<OnlineItem> onlineItems = new ArrayList<>();

    private static final class OnlineItem {
        final String id;
        final String author;
        final String thumbUrl;
        final String fullUrl;

        OnlineItem(String id, String author, String thumbUrl, String fullUrl) {
            this.id = id;
            this.author = author;
            this.thumbUrl = thumbUrl;
            this.fullUrl = fullUrl;
        }
    }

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

        root.addView(text("WallMaster", 30, WHITE, true));
        root.addView(text("خلفيات الشاشة الرئيسية والقفل — كلٌّ بمجموعته وجدوله الخاص",
                14, MUTED, false));
        root.addView(spacer(16));

        root.addView(buildTargetCard(WallpaperApplier.TARGET_HOME, "🏠 صور الشاشة الرئيسية"));
        root.addView(buildTargetCard(WallpaperApplier.TARGET_LOCK, "🔒 صور شاشة القفل"));
        root.addView(buildRotationCard());
        root.addView(buildOnlineCard());
        root.addView(buildBackupCard());
        root.addView(buildStatusCard());

        setContentView(scroll);
        refreshAll();
        loadOnlineListAsync();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Catch up linked folders (new images added while the app was away)
        // and reflect applies made from the notification/widget meanwhile.
        syncFoldersAsync();
        if (homePreview != null) {
            refreshAll();
        }
    }

    // -- per-screen card ---------------------------------------------------------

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

        TextView empty = text("لا توجد صور بعد — اختر صورًا محددة أو اربط مجلدًا كاملًا من الأزرار بالأسفل.",
                13, MUTED, false);
        card.addView(empty);
        card.addView(spacer(4));
        card.addView(text("اضغط أي صورة مصغّرة للمعاينة والتطبيق، و✕ للحذف.",
                12, MUTED, false));
        card.addView(spacer(6));

        Button pick = primaryButton("📷 اختيار صور محددة لهذه الشاشة", VIOLET_1, VIOLET_2);
        pick.setOnClickListener(v -> pickImages(target));
        card.addView(pick);

        Button linkFolder = ghostButton("📁 ربط مجلد صور كامل بهذه الشاشة", VIOLET_1);
        linkFolder.setOnClickListener(v -> pickFolder(target));
        card.addView(linkFolder);

        Button syncButton = ghostButton("🔄 مزامنة المجلد المرتبط الآن", GREEN_2);
        syncButton.setVisibility(View.GONE);
        syncButton.setOnClickListener(v -> syncFolderWithFeedback(target));
        card.addView(syncButton);

        Button unlinkButton = ghostButton("🔗 إلغاء ربط المجلد", RED);
        unlinkButton.setVisibility(View.GONE);
        unlinkButton.setOnClickListener(v -> {
            WallpaperApplier.unlinkFolder(this, target);
            refreshAll();
            Toast.makeText(this, "تم إلغاء ربط المجلد (حُذفت نسخه الداخلية)", Toast.LENGTH_LONG).show();
        });
        card.addView(unlinkButton);

        Button apply = ghostButton("▶ تطبيق الصورة التالية على هذه الشاشة", GREEN_2);
        apply.setOnClickListener(v -> applyNextFor(target));
        card.addView(apply);

        Button undo = ghostButton("↩ التراجع (الصورة السابقة لهذه الشاشة)", MUTED);
        undo.setOnClickListener(v -> applyPreviousFor(target));
        card.addView(undo);

        Button clear = ghostButton("🗑 مسح كل صور هذه الشاشة", RED);
        clear.setOnClickListener(v -> {
            WallpaperApplier.clearImages(this, target);
            refreshAll();
            NotificationHelper.show(this);
            WallpaperWidgetProvider.updateAll(this);
            Toast.makeText(this, "تم مسح صور هذه الشاشة", Toast.LENGTH_SHORT).show();
        });
        card.addView(clear);

        if (target == WallpaperApplier.TARGET_HOME) {
            homePreview = preview;
            homeEmpty = empty;
            homeCount = count;
            homeSyncButton = syncButton;
            homeUnlinkButton = unlinkButton;
        } else {
            lockPreview = preview;
            lockEmpty = empty;
            lockCount = count;
            lockSyncButton = syncButton;
            lockUnlinkButton = unlinkButton;
        }
        return card;
    }

    // -- rotation card -------------------------------------------------------------

    private LinearLayout buildRotationCard() {
        LinearLayout card = cardLayout();
        card.addView(text("🔄 التدوير التلقائي", 17, WHITE, true));
        card.addView(spacer(4));
        card.addView(text("لكل شاشة مفتاحها وفاصلها الزمني الخاصان، وتُدوَّر من مجموعتها هي فقط.",
                13, MUTED, false));
        card.addView(spacer(8));

        rotateHomeSwitch = switchRow("تدوير الشاشة الرئيسية 🏠", WallpaperApplier.KEY_ROTATE_HOME);
        card.addView(rotateHomeSwitch);
        homeIntervalSpinner = intervalSpinner(WallpaperApplier.TARGET_HOME);
        card.addView(homeIntervalSpinner);

        rotateLockSwitch = switchRow("تدوير شاشة القفل 🔒", WallpaperApplier.KEY_ROTATE_LOCK);
        card.addView(rotateLockSwitch);
        lockIntervalSpinner = intervalSpinner(WallpaperApplier.TARGET_LOCK);
        card.addView(lockIntervalSpinner);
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

    private Spinner intervalSpinner(final int target) {
        Spinner spinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, INTERVAL_LABELS);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setBackground(roundRect(Color.argb(255, 244, 245, 255), 12, 0, 0));
        spinner.setPadding(dp(8), dp(4), dp(8), dp(4));
        LinearLayout.LayoutParams params = matchWrapParams();
        params.setMargins(dp(8), dp(2), dp(8), dp(6));
        spinner.setLayoutParams(params);
        // Save the choice immediately (1.2.1 fix): previously it was only
        // persisted on Start, so any screen refresh silently reset it.
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (!suppressIntervalListener && position >= 0 && position < INTERVALS_MS.length) {
                    WallpaperApplier.setPendingIntervalFor(
                            MainActivity.this, target, INTERVALS_MS[position]);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        return spinner;
    }

    // -- online library card (Picsum) -------------------------------------------

    private LinearLayout buildOnlineCard() {
        LinearLayout card = cardLayout();
        card.addView(text("🌐 مكتبة إنترنت — خلفيات جاهزة", 17, WHITE, true));
        card.addView(spacer(4));
        card.addView(text("صور مجانية من Picsum. اختر الوجهة ثم اضغط أي صورة لتنزيلها في مجموعة تلك الشاشة.",
                13, MUTED, false));
        card.addView(spacer(8));

        onlineTargetGroup = new RadioGroup(this);
        onlineTargetGroup.setOrientation(LinearLayout.HORIZONTAL);
        onlineHomeRadioId = View.generateViewId();
        onlineLockRadioId = View.generateViewId();
        onlineTargetGroup.addView(onlineRadio(onlineHomeRadioId, "🏠 للشاشة الرئيسية"));
        onlineTargetGroup.addView(onlineRadio(onlineLockRadioId, "🔒 لشاشة القفل"));
        onlineTargetGroup.check(onlineHomeRadioId);
        card.addView(onlineTargetGroup);
        card.addView(spacer(8));

        HorizontalScrollView strip = new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        onlinePreview = new LinearLayout(this);
        onlinePreview.setOrientation(LinearLayout.HORIZONTAL);
        strip.addView(onlinePreview);
        card.addView(strip);

        onlineStatus = text("جارٍ تحميل صور…", 12, MUTED, false);
        card.addView(onlineStatus);

        Button refresh = ghostButton("🔄 صور أخرى عشوائية", VIOLET_1);
        refresh.setOnClickListener(v -> loadOnlineListAsync());
        card.addView(refresh);

        return card;
    }

    private RadioButton onlineRadio(int id, String label) {
        RadioButton rb = new RadioButton(this);
        rb.setId(id);
        rb.setText(label);
        rb.setTextSize(14);
        rb.setTextColor(WHITE);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, dp(16), 0);
        rb.setLayoutParams(params);
        return rb;
    }

    private void loadOnlineListAsync() {
        if (onlinePreview == null) {
            return;
        }
        onlineStatus.setText("جارٍ تحميل صور جديدة…");
        Thread thread = new Thread(() -> {
            try {
                int page = 1 + new Random().nextInt(10);
                String body = httpGetText("https://picsum.photos/v2/list?page=" + page + "&limit=24");
                JSONArray array = new JSONArray(body);
                List<OnlineItem> items = new ArrayList<>();
                for (int i = 0; i < array.length(); i++) {
                    JSONObject obj = array.getJSONObject(i);
                    String id = obj.getString("id");
                    String author = obj.optString("author", "");
                    items.add(new OnlineItem(
                            id, author,
                            "https://picsum.photos/id/" + id + "/320/200",
                            "https://picsum.photos/id/" + id + "/1920/1200"));
                }
                runOnUiThread(() -> {
                    onlineItems.clear();
                    onlineItems.addAll(items);
                    renderOnlineStrip();
                    onlineStatus.setText("اضغط أي صورة لتنزيلها في المجموعة المختارة أعلاه.");
                });
            } catch (Exception e) {
                runOnUiThread(() -> onlineStatus.setText("تعذّر تحميل الصور — تحقق من الاتصال ثم اضغط «صور أخرى»."));
            }
        });
        thread.setName("wallmaster-online-list");
        thread.start();
    }

    private void renderOnlineStrip() {
        onlinePreview.removeAllViews();
        for (final OnlineItem item : onlineItems) {
            FrameLayout frame = new FrameLayout(this);
            int w = dp(128);
            int h = dp(82);
            LinearLayout.LayoutParams frameParams = new LinearLayout.LayoutParams(w, h);
            frameParams.setMargins(0, 0, dp(10), dp(4));
            frame.setLayoutParams(frameParams);
            frame.setPadding(dp(2), dp(2), dp(2), dp(2));
            frame.setBackground(roundRect(Color.argb(45, 255, 255, 255), 12, Color.TRANSPARENT, 0));

            final ImageView image = new ImageView(this);
            image.setLayoutParams(new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setContentDescription(item.author);
            image.setOnClickListener(v -> downloadOnlineItem(item));
            frame.addView(image);
            onlinePreview.addView(frame);

            // Lazy thumbnail load on a background thread.
            new Thread(() -> {
                Bitmap bmp = httpGetBitmap(item.thumbUrl);
                if (bmp != null) {
                    runOnUiThread(() -> image.setImageBitmap(bmp));
                }
            }).start();
        }
    }

    private void downloadOnlineItem(final OnlineItem item) {
        final int target = onlineTargetGroup.getCheckedRadioButtonId() == onlineLockRadioId
                ? WallpaperApplier.TARGET_LOCK : WallpaperApplier.TARGET_HOME;
        onlineStatus.setText("جارٍ تنزيل الصورة…");
        new Thread(() -> {
            boolean ok = false;
            String savedName = null;
            try {
                File folder = WallpaperApplier.folderFor(this, target);
                savedName = (target == WallpaperApplier.TARGET_LOCK ? "lock_" : "home_")
                        + "online_" + item.id + "_" + System.currentTimeMillis() + ".jpg";
                File dst = new File(folder, savedName);
                HttpURLConnection conn = openConnection(item.fullUrl);
                try (InputStream in = conn.getInputStream();
                     OutputStream out = new FileOutputStream(dst)) {
                    ok = WallpaperApplier.copyStream(in, out);
                } finally {
                    conn.disconnect();
                }
                if (ok) {
                    Set<String> images = new HashSet<>(WallpaperApplier.imagesFor(this, target));
                    images.add(savedName);
                    prefs.edit()
                            .putStringSet(WallpaperApplier.keyFor(target), new HashSet<>(images))
                            .apply();
                }
            } catch (Exception ignored) {
                ok = false;
            }
            final boolean success = ok;
            runOnUiThread(() -> {
                onlineStatus.setText(success
                        ? "تم تنزيل الصورة وإضافتها إلى مجموعة الشاشة المختارة ✓"
                        : "فشل التنزيل — تحقق من الاتصال وحاول مجددًا.");
                if (success) {
                    refreshAll();
                    Toast.makeText(this, "أُضيفت الصورة إلى المجموعة ✓", Toast.LENGTH_SHORT).show();
                }
            });
        }).start();
    }

    private static HttpURLConnection openConnection(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "WallMaster-Android");
        return conn;
    }

    private static String httpGetText(String url) throws Exception {
        HttpURLConnection conn = openConnection(url);
        try (InputStream in = conn.getInputStream();
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                bos.write(buffer, 0, read);
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            conn.disconnect();
        }
    }

    private static Bitmap httpGetBitmap(String url) {
        HttpURLConnection conn = null;
        try {
            conn = openConnection(url);
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            InputStream in = conn.getInputStream();
            BitmapFactory.decodeStream(in, null, bounds);
            in.close();
            // Re-open for the sampled decode (streams cannot be rewound reliably).
            conn.disconnect();
            conn = openConnection(url);
            int longest = Math.max(bounds.outWidth, bounds.outHeight);
            int sample = 1;
            while (longest / (sample * 2) >= 320) {
                sample *= 2;
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            Bitmap bmp = BitmapFactory.decodeStream(conn.getInputStream(), null, options);
            conn.getInputStream().close();
            return bmp;
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    // -- backup card ---------------------------------------------------------------

    private LinearLayout buildBackupCard() {
        LinearLayout card = cardLayout();
        card.addView(text("💾 نسخة احتياطية", 17, WHITE, true));
        card.addView(spacer(4));
        card.addView(text("صدّر مجموعتي الصور والإعدادات كملف zip واحد، واستورده على أي جهاز لاستعادة كل شيء.",
                13, MUTED, false));
        card.addView(spacer(6));

        Button exportBtn = primaryButton("⬆ تصدير نسخة احتياطية (zip)", VIOLET_1, VIOLET_2);
        exportBtn.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("application/zip");
            intent.putExtra(Intent.EXTRA_TITLE, "wallmaster-backup.zip");
            startActivityForResult(intent, REQ_EXPORT);
        });
        card.addView(exportBtn);

        Button importBtn = ghostButton("⬇ استيراد نسخة احتياطية", GREEN_2);
        importBtn.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("application/zip");
            startActivityForResult(Intent.createChooser(intent, "اختر ملف النسخة الاحتياطية"), REQ_IMPORT);
        });
        card.addView(importBtn);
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
        params.setMargins(0, dp(4), 0, dp(2));
        toggle.setLayoutParams(params);
        return toggle;
    }

    // -- picking (images + folders) ------------------------------------------------

    private void pickImages(int target) {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        int requestCode = target == WallpaperApplier.TARGET_LOCK ? REQ_PICK_LOCK : REQ_PICK_HOME;
        startActivityForResult(
                Intent.createChooser(intent, "اختر صور الخلفيات"), requestCode);
    }

    private void pickFolder(int target) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        int requestCode = target == WallpaperApplier.TARGET_LOCK ? REQ_TREE_LOCK : REQ_TREE_HOME;
        startActivityForResult(intent, requestCode);
    }

    private void syncFolderWithFeedback(final int target) {
        Toast.makeText(this, "جارٍ مزامنة المجلد…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            int added = WallpaperApplier.syncFolder(this, target);
            runOnUiThread(() -> {
                refreshAll();
                Toast.makeText(this,
                        added > 0 ? ("تمت مزامنة المجلد — أُضيفت " + added + " صورة جديدة ✓")
                                : "المجلد محدّث بالفعل ولا جديد فيه",
                        Toast.LENGTH_LONG).show();
            });
        }).start();
    }

    private void syncFoldersAsync() {
        final int[] targets = {WallpaperApplier.TARGET_HOME, WallpaperApplier.TARGET_LOCK};
        boolean any = false;
        for (int target : targets) {
            any |= WallpaperApplier.hasLinkedFolder(this, target);
        }
        if (!any) {
            return;
        }
        new Thread(() -> {
            int added = 0;
            for (int target : targets) {
                added += WallpaperApplier.syncFolder(this, target);
            }
            final int totalAdded = added;
            runOnUiThread(() -> {
                refreshAll();
                if (totalAdded > 0) {
                    Toast.makeText(this,
                            "تمت مزامنة المجلدات المرتبطة — +" + totalAdded + " صورة",
                            Toast.LENGTH_SHORT).show();
                }
            });
        }).start();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) {
            return;
        }
        // Modern photo pickers may return results ONLY in ClipData with a
        // null data URI (1.2.1 fix) — never reject those outright.
        Uri uri = data.getData();

        if (requestCode == REQ_TREE_HOME || requestCode == REQ_TREE_LOCK) {
            if (uri == null) {
                return;
            }
            int target = requestCode == REQ_TREE_LOCK
                    ? WallpaperApplier.TARGET_LOCK : WallpaperApplier.TARGET_HOME;
            try {
                int flags = Intent.FLAG_GRANT_READ_URI_PERMISSION;
                if ((data.getFlags() & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0) {
                    flags |= Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
                }
                getContentResolver().takePersistableUriPermission(uri, flags);
            } catch (SecurityException ignored) {
                // Provider may only grant a temporary permission; sync will
                // simply return 0 and individual picking still works.
            }
            WallpaperApplier.linkFolder(this, target, uri.toString());
            refreshAll();
            syncFolderWithFeedback(target);
            return;
        }

        if (requestCode == REQ_EXPORT) {
            if (uri == null) {
                return;
            }
            exportBackupAsync(uri);
            return;
        }
        if (requestCode == REQ_IMPORT) {
            if (uri == null) {
                return;
            }
            importBackupAsync(uri);
            return;
        }

        if (requestCode != REQ_PICK_HOME && requestCode != REQ_PICK_LOCK) {
            return;
        }
        int target = requestCode == REQ_PICK_LOCK
                ? WallpaperApplier.TARGET_LOCK : WallpaperApplier.TARGET_HOME;
        List<Uri> uris = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (uri != null && seen.add(uri.toString())) {
            uris.add(uri);
        }
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                Uri clipUri = clip.getItemAt(i).getUri();
                if (clipUri != null && seen.add(clipUri.toString())) {
                    uris.add(clipUri);
                }
            }
        }
        if (uris.isEmpty()) {
            Toast.makeText(this, "لم يُستلم أي صورة من المنتقي — حاول مجددًا",
                    Toast.LENGTH_LONG).show();
            return;
        }
        int copied = copyImages(uris, target);
        refreshAll();
        String pickMessage;
        if (copied <= 0) {
            pickMessage = "تعذّر نسخ الصور المختارة — جرّب صورة أخرى أو اربط مجلدًا";
        } else if (copied < uris.size()) {
            pickMessage = "تمت إضافة " + copied + " من " + uris.size() + " صورة ✓ لهذه الشاشة";
        } else {
            pickMessage = "تمت إضافة " + copied + " صورة ✓ لهذه الشاشة";
        }
        Toast.makeText(this, pickMessage, Toast.LENGTH_LONG).show();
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
            InputStream in;
            try {
                in = getContentResolver().openInputStream(uri);
            } catch (Exception ignored) {
                continue;
            }
            if (in == null) {
                continue;
            }
            try (in; FileOutputStream out = new FileOutputStream(new File(folder, name))) {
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

    // -- master actions ------------------------------------------------------------

    private void applyNextFor(int target) {
        String applied = WallpaperApplier.applyNext(this, target);
        refreshAll();
        NotificationHelper.show(this);
        WallpaperWidgetProvider.updateAll(this);
        Toast.makeText(this,
                applied != null ? "تم تطبيق الخلفية على هذه الشاشة ✓"
                        : "لا توجد صور في مجموعة هذه الشاشة بعد",
                Toast.LENGTH_LONG).show();
    }

    private void applyPreviousFor(int target) {
        String applied = WallpaperApplier.applyPrevious(this, target);
        refreshAll();
        NotificationHelper.show(this);
        WallpaperWidgetProvider.updateAll(this);
        Toast.makeText(this,
                applied != null ? "تم الرجوع للصورة السابقة ✓"
                        : "لا توجد صورة سابقة لهذه الشاشة",
                Toast.LENGTH_LONG).show();
    }

    private void applyEnabledNext() {
        boolean homeOn = rotateHomeSwitch.isChecked();
        boolean lockOn = rotateLockSwitch.isChecked();
        String home = homeOn ? WallpaperApplier.applyNext(this, WallpaperApplier.TARGET_HOME) : null;
        String lock = lockOn ? WallpaperApplier.applyNext(this, WallpaperApplier.TARGET_LOCK) : null;
        refreshAll();
        NotificationHelper.show(this);
        WallpaperWidgetProvider.updateAll(this);
        if (home == null && lock == null) {
            Toast.makeText(this, "لا توجد صور للشاشات المفعّلة — أضف صورًا أو فعّل شاشة أخرى",
                    Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, "تم التطبيق ✓", Toast.LENGTH_SHORT).show();
        }
    }

    private void startRotation() {
        long homeMs = INTERVALS_MS[homeIntervalSpinner.getSelectedItemPosition()];
        long lockMs = INTERVALS_MS[lockIntervalSpinner.getSelectedItemPosition()];
        boolean homeOn = rotateHomeSwitch.isChecked();
        boolean lockOn = rotateLockSwitch.isChecked();

        prefs.edit()
                .putLong(WallpaperApplier.KEY_HOME_INTERVAL_MS, homeOn ? homeMs : -1L)
                .putLong(WallpaperApplier.KEY_LOCK_INTERVAL_MS, lockOn ? lockMs : -1L)
                .putLong(WallpaperApplier.KEY_HOME_PENDING_INTERVAL_MS, homeMs)
                .putLong(WallpaperApplier.KEY_LOCK_PENDING_INTERVAL_MS, lockMs)
                .putLong(WallpaperApplier.KEY_LEGACY_INTERVAL_MS, homeOn ? homeMs : (lockOn ? lockMs : -1L))
                .putBoolean(WallpaperApplier.KEY_ROTATE_HOME, homeOn)
                .putBoolean(WallpaperApplier.KEY_ROTATE_LOCK, lockOn)
                .apply();

        if (homeOn) {
            RotationScheduler.schedule(this, WallpaperApplier.TARGET_HOME, homeMs);
        } else {
            RotationScheduler.cancel(this, WallpaperApplier.TARGET_HOME);
        }
        if (lockOn) {
            RotationScheduler.schedule(this, WallpaperApplier.TARGET_LOCK, lockMs);
        } else {
            RotationScheduler.cancel(this, WallpaperApplier.TARGET_LOCK);
        }

        // Android 13+ needs a runtime permission for the persistent notification.
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
        }
        NotificationHelper.show(this);
        WallpaperWidgetProvider.updateAll(this);
        refreshAll();
        Toast.makeText(this, "بدأ التدوير التلقائي ✓", Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_NOTIFICATIONS && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            NotificationHelper.show(this);
        }
    }

    private void stopRotation() {
        prefs.edit()
                .putLong(WallpaperApplier.KEY_HOME_INTERVAL_MS, -1L)
                .putLong(WallpaperApplier.KEY_LOCK_INTERVAL_MS, -1L)
                .putLong(WallpaperApplier.KEY_LEGACY_INTERVAL_MS, -1L)
                .apply();
        RotationScheduler.cancelAll(this);
        NotificationHelper.cancel(this);
        WallpaperWidgetProvider.updateAll(this);
        refreshAll();
        Toast.makeText(this, "تم إيقاف التدوير التلقائي", Toast.LENGTH_SHORT).show();
    }

    // -- backup export / import ------------------------------------------------------

    private void exportBackupAsync(final Uri uri) {
        Toast.makeText(this, "جارٍ إنشاء النسخة الاحتياطية…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            boolean ok = false;
            try (OutputStream raw = getContentResolver().openOutputStream(uri);
                 ZipOutputStream zip = new ZipOutputStream(raw)) {
                if (raw != null) {
                    for (int target : new int[]{WallpaperApplier.TARGET_HOME, WallpaperApplier.TARGET_LOCK}) {
                        String folderName = target == WallpaperApplier.TARGET_LOCK ? "lock" : "home";
                        File folder = WallpaperApplier.folderFor(this, target);
                        for (String name : WallpaperApplier.imagesFor(this, target)) {
                            File file = new File(folder, name);
                            if (!file.isFile()) {
                                continue;
                            }
                            zip.putNextEntry(new ZipEntry(folderName + "/" + name));
                            try (InputStream in = new FileInputStream(file)) {
                                WallpaperApplier.copyStream(in, zip);
                            }
                            zip.closeEntry();
                        }
                    }
                    JSONObject meta = new JSONObject();
                    meta.put("home_images", new JSONArray(
                            new ArrayList<>(WallpaperApplier.imagesFor(this, WallpaperApplier.TARGET_HOME))));
                    meta.put("lock_images", new JSONArray(
                            new ArrayList<>(WallpaperApplier.imagesFor(this, WallpaperApplier.TARGET_LOCK))));
                    meta.put("last_home_image", WallpaperApplier.lastFor(this, WallpaperApplier.TARGET_HOME));
                    meta.put("last_lock_image", WallpaperApplier.lastFor(this, WallpaperApplier.TARGET_LOCK));
                    meta.put("home_interval_ms", WallpaperApplier.intervalFor(this, WallpaperApplier.TARGET_HOME));
                    meta.put("lock_interval_ms", WallpaperApplier.intervalFor(this, WallpaperApplier.TARGET_LOCK));
                    meta.put("rotate_home", WallpaperApplier.rotateEnabled(this, WallpaperApplier.TARGET_HOME));
                    meta.put("rotate_lock", WallpaperApplier.rotateEnabled(this, WallpaperApplier.TARGET_LOCK));
                    zip.putNextEntry(new ZipEntry("meta.json"));
                    zip.write(meta.toString(2).getBytes(StandardCharsets.UTF_8));
                    zip.closeEntry();
                    ok = true;
                }
            } catch (Exception ignored) {
                ok = false;
            }
            final boolean success = ok;
            runOnUiThread(() -> {
                refreshAll();
                Toast.makeText(this,
                        success ? "تم تصدير النسخة الاحتياطية ✓" : "فشل إنشاء النسخة الاحتياطية",
                        Toast.LENGTH_LONG).show();
            });
        }).start();
    }

    private void importBackupAsync(final Uri uri) {
        Toast.makeText(this, "جارٍ استيراد النسخة الاحتياطية…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            boolean ok = false;
            Set<String> homeNames = new HashSet<>();
            Set<String> lockNames = new HashSet<>();
            boolean sawHome = false;
            boolean sawLock = false;
            JSONObject meta = null;
            try (InputStream in = getContentResolver().openInputStream(uri);
                 ZipInputStream zip = new ZipInputStream(in)) {
                if (in != null) {
                    ZipEntry entry;
                    byte[] buffer = new byte[8192];
                    while ((entry = zip.getNextEntry()) != null) {
                        String entryName = entry.getName();
                        if (entry.isDirectory()) {
                            continue;
                        }
                        if ("meta.json".equals(entryName)) {
                            ByteArrayOutputStream bos = new ByteArrayOutputStream();
                            int read;
                            while ((read = zip.read(buffer)) != -1) {
                                bos.write(buffer, 0, read);
                            }
                            meta = new JSONObject(new String(bos.toByteArray(), StandardCharsets.UTF_8));
                        } else if (entryName.startsWith("home/") || entryName.startsWith("lock/")) {
                            boolean isLock = entryName.startsWith("lock/");
                            String base = entryName.substring(entryName.indexOf('/') + 1);
                            // Path-traversal guard: only a bare file name survives.
                            if (base.contains("/") || base.contains("\\") || base.contains("..")) {
                                continue;
                            }
                            if (isLock) {
                                sawLock = true;
                            } else {
                                sawHome = true;
                            }
                            File dst = new File(WallpaperApplier.folderFor(this,
                                    isLock ? WallpaperApplier.TARGET_LOCK : WallpaperApplier.TARGET_HOME), base);
                            try (OutputStream out = new FileOutputStream(dst)) {
                                int read;
                                while ((read = zip.read(buffer)) != -1) {
                                    out.write(buffer, 0, read);
                                }
                            }
                            (isLock ? lockNames : homeNames).add(base);
                        }
                        zip.closeEntry();
                    }
                    ok = true;
                }
            } catch (Exception ignored) {
                ok = false;
            }
            if (ok) {
                SharedPreferences.Editor editor = prefs.edit();
                if (sawHome) {
                    editor.putStringSet(WallpaperApplier.KEY_HOME_IMAGES, new HashSet<>(homeNames));
                }
                if (sawLock) {
                    editor.putStringSet(WallpaperApplier.KEY_LOCK_IMAGES, new HashSet<>(lockNames));
                }
                if (meta != null) {
                    editor.putString(WallpaperApplier.KEY_LAST_HOME, meta.optString("last_home_image", null));
                    editor.putString(WallpaperApplier.KEY_LAST_LOCK, meta.optString("last_lock_image", null));
                    editor.putLong(WallpaperApplier.KEY_HOME_INTERVAL_MS, meta.optLong("home_interval_ms", -1L));
                    editor.putLong(WallpaperApplier.KEY_LOCK_INTERVAL_MS, meta.optLong("lock_interval_ms", -1L));
                    editor.putLong(WallpaperApplier.KEY_HOME_PENDING_INTERVAL_MS, meta.optLong("home_interval_ms", -1L));
                    editor.putLong(WallpaperApplier.KEY_LOCK_PENDING_INTERVAL_MS, meta.optLong("lock_interval_ms", -1L));
                    editor.putBoolean(WallpaperApplier.KEY_ROTATE_HOME, meta.optBoolean("rotate_home", true));
                    editor.putBoolean(WallpaperApplier.KEY_ROTATE_LOCK, meta.optBoolean("rotate_lock", true));
                }
                editor.apply();
                if (WallpaperApplier.intervalFor(this, WallpaperApplier.TARGET_HOME) > 0) {
                    RotationScheduler.schedule(this, WallpaperApplier.TARGET_HOME,
                            WallpaperApplier.intervalFor(this, WallpaperApplier.TARGET_HOME));
                }
                if (WallpaperApplier.intervalFor(this, WallpaperApplier.TARGET_LOCK) > 0) {
                    RotationScheduler.schedule(this, WallpaperApplier.TARGET_LOCK,
                            WallpaperApplier.intervalFor(this, WallpaperApplier.TARGET_LOCK));
                }
            }
            final boolean success = ok;
            runOnUiThread(() -> {
                refreshAll();
                NotificationHelper.show(this);
                WallpaperWidgetProvider.updateAll(this);
                Toast.makeText(this,
                        success ? "تم استيراد النسخة الاحتياطية ✓" : "ملف غير صالح — تعذّر الاستيراد",
                        Toast.LENGTH_LONG).show();
            });
        }).start();
    }

    // -- rendering -------------------------------------------------------------

    private void refreshAll() {
        refreshPreview(WallpaperApplier.TARGET_HOME);
        refreshPreview(WallpaperApplier.TARGET_LOCK);

        rotateHomeSwitch.setChecked(prefs.getBoolean(WallpaperApplier.KEY_ROTATE_HOME, true));
        rotateLockSwitch.setChecked(prefs.getBoolean(WallpaperApplier.KEY_ROTATE_LOCK, true));

        suppressIntervalListener = true;
        try {
            selectInterval(homeIntervalSpinner,
                    WallpaperApplier.pendingIntervalFor(this, WallpaperApplier.TARGET_HOME));
            selectInterval(lockIntervalSpinner,
                    WallpaperApplier.pendingIntervalFor(this, WallpaperApplier.TARGET_LOCK));
        } finally {
            suppressIntervalListener = false;
        }

        refreshStatus();
    }

    private void selectInterval(Spinner spinner, long intervalMs) {
        for (int i = 0; i < INTERVALS_MS.length; i++) {
            long candidate = intervalMs;
            if (candidate == INTERVALS_MS[i]) {
                spinner.setSelection(i);
                return;
            }
        }
    }

    private void refreshPreview(final int target) {
        LinearLayout container = target == WallpaperApplier.TARGET_LOCK ? lockPreview : homePreview;
        TextView empty = target == WallpaperApplier.TARGET_LOCK ? lockEmpty : homeEmpty;
        TextView count = target == WallpaperApplier.TARGET_LOCK ? lockCount : homeCount;
        Button syncBtn = target == WallpaperApplier.TARGET_LOCK ? lockSyncButton : homeSyncButton;
        Button unlinkBtn = target == WallpaperApplier.TARGET_LOCK ? lockUnlinkButton : homeUnlinkButton;
        if (container == null) {
            return;
        }
        container.removeAllViews();
        List<String> names = WallpaperApplier.sortedImagesFor(this, target);
        String last = WallpaperApplier.lastFor(this, target);
        boolean linked = WallpaperApplier.hasLinkedFolder(this, target);

        empty.setVisibility(names.isEmpty() ? View.VISIBLE : View.GONE);
        syncBtn.setVisibility(linked ? View.VISIBLE : View.GONE);
        unlinkBtn.setVisibility(linked ? View.VISIBLE : View.GONE);

        StringBuilder countText = new StringBuilder();
        countText.append(names.size()).append(" صورة محفوظة");
        if (last != null) {
            countText.append(" • الحالية: ").append(shortName(last));
        }
        if (linked) {
            countText.append("\n📁 مجلد مرتبط — تُزامن الصور الجديدة عند فتح التطبيق");
        }
        count.setText(countText.toString());

        for (String name : names) {
            container.addView(thumbnailView(target, name, name.equals(last)));
        }
    }

    /**
     * One gallery thumbnail: tap opens the full-screen preview (with fit
     * picker + apply), the ✕ badge deletes it, green ring = currently applied.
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
            Intent intent = new Intent(this, PreviewActivity.class);
            intent.putExtra(PreviewActivity.EXTRA_TARGET, target);
            intent.putExtra(PreviewActivity.EXTRA_NAME, name);
            startActivity(intent);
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
            NotificationHelper.show(this);
            WallpaperWidgetProvider.updateAll(this);
            Toast.makeText(this, "تم حذف الصورة", Toast.LENGTH_SHORT).show();
        });
        frame.addView(delete);

        return frame;
    }

    private void refreshStatus() {
        int homeCountValue = WallpaperApplier.imagesFor(this, WallpaperApplier.TARGET_HOME).size();
        int lockCountValue = WallpaperApplier.imagesFor(this, WallpaperApplier.TARGET_LOCK).size();
        StringBuilder sb = new StringBuilder();
        sb.append("🏠 الرئيسية: ").append(homeCountValue).append(" صورة");
        String lastHome = WallpaperApplier.lastFor(this, WallpaperApplier.TARGET_HOME);
        if (lastHome != null) {
            sb.append(" — الحالية: ").append(shortName(lastHome));
        }
        long homeMs = WallpaperApplier.intervalFor(this, WallpaperApplier.TARGET_HOME);
        sb.append("\n   التدوير: ").append(homeMs > 0 && WallpaperApplier.rotateEnabled(this, WallpaperApplier.TARGET_HOME)
                ? "كل " + labelForInterval(homeMs) : "متوقف");
        sb.append(" • الملاءمة: ").append(fitLabel(WallpaperApplier.fitFor(this, WallpaperApplier.TARGET_HOME)));

        sb.append("\n🔒 القفل: ").append(lockCountValue).append(" صورة");
        String lastLock = WallpaperApplier.lastFor(this, WallpaperApplier.TARGET_LOCK);
        if (lastLock != null) {
            sb.append(" — الحالية: ").append(shortName(lastLock));
        }
        long lockMs = WallpaperApplier.intervalFor(this, WallpaperApplier.TARGET_LOCK);
        sb.append("\n   التدوير: ").append(lockMs > 0 && WallpaperApplier.rotateEnabled(this, WallpaperApplier.TARGET_LOCK)
                ? "كل " + labelForInterval(lockMs) : "متوقف");
        sb.append(" • الملاءمة: ").append(fitLabel(WallpaperApplier.fitFor(this, WallpaperApplier.TARGET_LOCK)));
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

    private static String fitLabel(String fit) {
        if (WallpaperApplier.FIT_FIT.equals(fit)) {
            return "احتواء";
        }
        if (WallpaperApplier.FIT_STRETCH.equals(fit)) {
            return "تمديد";
        }
        return "ملء";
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
