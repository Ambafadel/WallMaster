package com.wallmaster.app;

import android.app.WallpaperManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Applies wallpaper images with {@link WallpaperManager}.
 *
 * <p>Home screen and lock screen keep <strong>independent image sets,
 * folders, fit modes, intervals and "last applied" markers</strong>:
 * rotation picks the next entry from each screen's own set (never repeating
 * the last one for that screen), and applying to one screen never touches
 * the other.
 *
 * <p>Images can come from two sources per screen, both copied into internal
 * storage ({@code files/home}, {@code files/lock}) so rotation keeps working
 * offline and after picker permissions fade:
 * <ul>
 *   <li>individually picked images ({@code home_…} / {@code lock_…} files),</li>
 *   <li>a linked document folder (SAF tree, {@code folder_…} copies) that is
 *       re-scanned on sync — new images appear automatically.</li>
 * </ul>
 * Legacy v1.0 images (single shared set in {@code files/wallpapers}) are
 * migrated to the home set automatically.
 */
final class WallpaperApplier {

    // Preference keys shared with the UI, scheduler, receivers and widget.
    static final String PREFS_NAME = "wallmaster";
    static final String KEY_HOME_IMAGES = "home_images";
    static final String KEY_LOCK_IMAGES = "lock_images";
    static final String KEY_LEGACY_IMAGES = "images";            // v1.0 shared set
    static final String KEY_LAST_HOME = "last_home_image";
    static final String KEY_LAST_LOCK = "last_lock_image";
    static final String KEY_PREV_HOME = "prev_home_image";
    static final String KEY_PREV_LOCK = "prev_lock_image";
    static final String KEY_HOME_TREE_URI = "home_tree_uri";
    static final String KEY_LOCK_TREE_URI = "lock_tree_uri";
    static final String KEY_HOME_INTERVAL_MS = "home_interval_ms";
    static final String KEY_LOCK_INTERVAL_MS = "lock_interval_ms";
    // The user's last spinner choice per screen, saved immediately on
    // selection (1.2.1 fix) so screen refreshes never silently reset it.
    // The *active* schedule still only changes when rotation is started.
    static final String KEY_HOME_PENDING_INTERVAL_MS = "home_pending_interval_ms";
    static final String KEY_LOCK_PENDING_INTERVAL_MS = "lock_pending_interval_ms";
    static final String KEY_LEGACY_INTERVAL_MS = "interval_ms";
    static final String KEY_HOME_FIT = "home_fit";
    static final String KEY_LOCK_FIT = "lock_fit";
    static final String KEY_ROTATE_HOME = "rotate_home";
    static final String KEY_ROTATE_LOCK = "rotate_lock";

    static final String FIT_FILL = "fill";
    static final String FIT_FIT = "fit";
    static final String FIT_STRETCH = "stretch";

    static final int TARGET_HOME = 0;
    static final int TARGET_LOCK = 1;

    private static final int MAX_WALLPAPER_DIMENSION = 2560;
    private static final int THUMBNAIL_DIMENSION = 240;
    private static final int PREVIEW_DIMENSION = 2048;
    private static final int MAX_FOLDER_DEPTH = 4;

    private WallpaperApplier() {
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    static int flagFor(int target) {
        return target == TARGET_LOCK ? WallpaperManager.FLAG_LOCK : WallpaperManager.FLAG_SYSTEM;
    }

    static String keyFor(int target) {
        return target == TARGET_LOCK ? KEY_LOCK_IMAGES : KEY_HOME_IMAGES;
    }

    static String lastKeyFor(int target) {
        return target == TARGET_LOCK ? KEY_LAST_LOCK : KEY_LAST_HOME;
    }

    private static String prevKeyFor(int target) {
        return target == TARGET_LOCK ? KEY_PREV_LOCK : KEY_PREV_HOME;
    }

    static String treeKeyFor(int target) {
        return target == TARGET_LOCK ? KEY_LOCK_TREE_URI : KEY_HOME_TREE_URI;
    }

    static String intervalKeyFor(int target) {
        return target == TARGET_LOCK ? KEY_LOCK_INTERVAL_MS : KEY_HOME_INTERVAL_MS;
    }

    private static String pendingIntervalKeyFor(int target) {
        return target == TARGET_LOCK ? KEY_LOCK_PENDING_INTERVAL_MS : KEY_HOME_PENDING_INTERVAL_MS;
    }

    static String fitKeyFor(int target) {
        return target == TARGET_LOCK ? KEY_LOCK_FIT : KEY_HOME_FIT;
    }

    static String rotateKeyFor(int target) {
        return target == TARGET_LOCK ? KEY_ROTATE_LOCK : KEY_ROTATE_HOME;
    }

    static File folderFor(Context context, int target) {
        File folder = new File(context.getFilesDir(), target == TARGET_LOCK ? "lock" : "home");
        folder.mkdirs();
        return folder;
    }

    // -- per-target settings -------------------------------------------------

    /** Per-screen interval, falling back to the pre-1.2 shared interval. */
    static long intervalFor(Context context, int target) {
        SharedPreferences prefs = prefs(context);
        String key = intervalKeyFor(target);
        if (prefs.contains(key)) {
            return prefs.getLong(key, -1L);
        }
        return prefs.getLong(KEY_LEGACY_INTERVAL_MS, -1L);
    }

    static void setIntervalFor(Context context, int target, long intervalMs) {
        prefs(context).edit().putLong(intervalKeyFor(target), intervalMs).apply();
    }

    /** Last interval the user picked in the spinner for this screen. */
    static long pendingIntervalFor(Context context, int target) {
        SharedPreferences prefs = prefs(context);
        String key = pendingIntervalKeyFor(target);
        if (prefs.contains(key)) {
            return prefs.getLong(key, -1L);
        }
        return intervalFor(context, target);
    }

    static void setPendingIntervalFor(Context context, int target, long intervalMs) {
        prefs(context).edit().putLong(pendingIntervalKeyFor(target), intervalMs).apply();
    }

    static boolean rotateEnabled(Context context, int target) {
        return prefs(context).getBoolean(rotateKeyFor(target), true);
    }

    static String fitFor(Context context, int target) {
        String fit = prefs(context).getString(fitKeyFor(target), FIT_FILL);
        if (FIT_FIT.equals(fit) || FIT_STRETCH.equals(fit)) {
            return fit;
        }
        return FIT_FILL;
    }

    static void setFitFor(Context context, int target, String fit) {
        String safe = FIT_FIT.equals(fit) || FIT_STRETCH.equals(fit) ? fit : FIT_FILL;
        prefs(context).edit().putString(fitKeyFor(target), safe).apply();
    }

    // -- image sets ---------------------------------------------------------

    /** Returns a defensive copy of the image names stored for {@code target}. */
    static Set<String> imagesFor(Context context, int target) {
        if (target == TARGET_HOME) {
            migrateLegacyImages(context);
        }
        return copySet(prefs(context), keyFor(target));
    }

    static List<String> sortedImagesFor(Context context, int target) {
        List<String> names = new ArrayList<>(imagesFor(context, target));
        Collections.sort(names); // timestamped names sort chronologically
        return names;
    }

    static String lastFor(Context context, int target) {
        return prefs(context).getString(lastKeyFor(target), null);
    }

    static String previousFor(Context context, int target) {
        return prefs(context).getString(prevKeyFor(target), null);
    }

    static void deleteImage(Context context, int target, String name) {
        File file = new File(folderFor(context, target), name);
        if (file.exists()) {
            file.delete();
        }
        Set<String> images = copySet(prefs(context), keyFor(target));
        images.remove(name);
        SharedPreferences.Editor editor = prefs(context).edit()
                .putStringSet(keyFor(target), new HashSet<>(images));
        if (name.equals(lastFor(context, target))) {
            editor.remove(lastKeyFor(target));
        }
        if (name.equals(previousFor(context, target))) {
            editor.remove(prevKeyFor(target));
        }
        editor.apply();
    }

    static void clearImages(Context context, int target) {
        for (String name : imagesFor(context, target)) {
            File file = new File(folderFor(context, target), name);
            if (file.exists()) {
                file.delete();
            }
        }
        prefs(context).edit()
                .putStringSet(keyFor(target), new HashSet<>())
                .remove(lastKeyFor(target))
                .remove(prevKeyFor(target))
                .apply();
    }

    /**
     * One-time v1.0 migration: the old shared set lived in
     * {@code files/wallpapers}; move those files into the home set.
     */
    private static void migrateLegacyImages(Context context) {
        SharedPreferences prefs = prefs(context);
        Set<String> legacy = copySet(prefs, KEY_LEGACY_IMAGES);
        if (legacy.isEmpty() || !copySet(prefs, KEY_HOME_IMAGES).isEmpty()) {
            return;
        }
        File oldFolder = new File(context.getFilesDir(), "wallpapers");
        File homeFolder = folderFor(context, TARGET_HOME);
        Set<String> moved = new HashSet<>();
        for (String name : legacy) {
            File src = new File(oldFolder, name);
            File dst = new File(homeFolder, name);
            if (src.isFile() && (src.renameTo(dst) || copyFile(src, dst))) {
                moved.add(name);
            }
        }
        prefs.edit()
                .putStringSet(KEY_HOME_IMAGES, new HashSet<>(moved))
                .remove(KEY_LEGACY_IMAGES)
                .apply();
    }

    private static Set<String> copySet(SharedPreferences prefs, String key) {
        Set<String> stored = prefs.getStringSet(key, Collections.emptySet());
        return stored == null ? new HashSet<>() : new HashSet<>(stored);
    }

    static boolean copyFile(File src, File dst) {
        try (InputStream in = new FileInputStream(src);
             OutputStream out = new FileOutputStream(dst)) {
            return copyStream(in, out);
        } catch (IOException e) {
            return false;
        }
    }

    static boolean copyStream(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        out.flush();
        return true;
    }

    // -- linked document folder (SAF) -----------------------------------------

    static boolean hasLinkedFolder(Context context, int target) {
        String uri = prefs(context).getString(treeKeyFor(target), null);
        return uri != null && !uri.isEmpty();
    }

    static void linkFolder(Context context, int target, String treeUriString) {
        prefs(context).edit().putString(treeKeyFor(target), treeUriString).apply();
    }

    /** Unlinks the folder and removes the copies that came from it. */
    static void unlinkFolder(Context context, int target) {
        Set<String> images = copySet(prefs(context), keyFor(target));
        Iterator<String> it = images.iterator();
        while (it.hasNext()) {
            String name = it.next();
            if (name.startsWith("folder_")) {
                File file = new File(folderFor(context, target), name);
                if (file.exists()) {
                    file.delete();
                }
                it.remove();
            }
        }
        prefs(context).edit()
                .putString(treeKeyFor(target), null)
                .putStringSet(keyFor(target), new HashSet<>(images))
                .apply();
    }

    private static final class FolderDoc {
        final String docId;
        final String displayName;
        final Uri uri;

        FolderDoc(String docId, String displayName, Uri uri) {
            this.docId = docId;
            this.displayName = displayName;
            this.uri = uri;
        }
    }

    /**
     * Re-scans the linked folder for {@code target} (recursively, depth-capped)
     * and copies any new images into internal storage. Copies whose source
     * disappeared from the folder are removed; manually picked images are
     * never touched. Returns how many images were newly copied. Safe to call
     * off the UI thread; failures (permission lost, provider gone) return 0.
     */
    static int syncFolder(Context context, int target) {
        String treeString = prefs(context).getString(treeKeyFor(target), null);
        if (treeString == null || treeString.isEmpty()) {
            return 0;
        }
        Uri treeUri = Uri.parse(treeString);
        ContentResolver resolver = context.getContentResolver();
        List<FolderDoc> docs = new ArrayList<>();
        try {
            collectDocs(resolver, treeUri, DocumentsContract.getTreeDocumentId(treeUri),
                    docs, new HashSet<>(), 0);
        } catch (Exception e) {
            return 0; // permission revoked or provider unavailable — stay silent
        }

        File folder = folderFor(context, target);
        Set<String> images = copySet(prefs(context), keyFor(target));
        Set<String> desired = new HashSet<>();
        int added = 0;
        for (FolderDoc doc : docs) {
            String copyName = folderCopyName(doc);
            desired.add(copyName);
            File dst = new File(folder, copyName);
            if (!dst.isFile()) {
                try (InputStream in = resolver.openInputStream(doc.uri)) {
                    if (in != null && copyStream(in, new FileOutputStream(dst))) {
                        images.add(copyName);
                        added++;
                    }
                } catch (Exception ignored) {
                    // Unreadable entry — skip it, sync the rest.
                }
            } else {
                images.add(copyName);
            }
        }

        // Drop copies whose source vanished from the folder.
        Iterator<String> it = images.iterator();
        String last = lastFor(context, target);
        boolean lastRemoved = false;
        while (it.hasNext()) {
            String name = it.next();
            if (name.startsWith("folder_") && !desired.contains(name)) {
                File file = new File(folder, name);
                if (file.exists()) {
                    file.delete();
                }
                if (name.equals(last)) {
                    lastRemoved = true;
                }
                it.remove();
            }
        }

        SharedPreferences.Editor editor = prefs(context).edit()
                .putStringSet(keyFor(target), new HashSet<>(images));
        if (lastRemoved) {
            editor.remove(lastKeyFor(target));
        }
        editor.apply();
        return added;
    }

    private static void collectDocs(ContentResolver resolver, Uri treeUri, String parentDocId,
                                    List<FolderDoc> out, Set<String> visited, int depth) {
        if (depth > MAX_FOLDER_DEPTH || !visited.add(parentDocId)) {
            return;
        }
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId);
        String[] projection = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
        };
        Cursor cursor = null;
        try {
            cursor = resolver.query(children, projection, null, null, null);
            if (cursor == null) {
                return;
            }
            int idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID);
            int nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME);
            int mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE);
            while (cursor.moveToNext()) {
                String docId = cursor.getString(idCol);
                String name = cursor.getString(nameCol);
                String mime = cursor.getString(mimeCol);
                if (docId == null) {
                    continue;
                }
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    collectDocs(resolver, treeUri, docId, out, visited, depth + 1);
                } else if (isImageDoc(mime, name)) {
                    out.add(new FolderDoc(docId, name,
                            DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)));
                }
            }
        } catch (Exception ignored) {
            // Provider hiccup on one folder — keep what we already collected.
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    private static boolean isImageDoc(String mime, String name) {
        if (mime != null && mime.startsWith("image/")) {
            return true;
        }
        if (name == null) {
            return false;
        }
        String lower = name.toLowerCase();
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png")
                || lower.endsWith(".webp") || lower.endsWith(".bmp") || lower.endsWith(".gif");
    }

    private static String folderCopyName(FolderDoc doc) {
        String base = doc.displayName == null ? "image" : doc.displayName;
        int dot = base.lastIndexOf('.');
        if (dot > 0) {
            base = base.substring(0, dot);
        }
        base = base.replaceAll("[^A-Za-z0-9_-]", "_");
        if (base.length() > 40) {
            base = base.substring(0, 40);
        }
        if (base.isEmpty()) {
            base = "image";
        }
        return "folder_" + base + "_" + Integer.toHexString(doc.docId.hashCode()) + ".jpg";
    }

    // -- applying --------------------------------------------------------------

    /** Applies the next image of {@code target}'s own set to that screen only. */
    static String applyNext(Context context, int target) {
        List<String> names = sortedImagesFor(context, target);
        if (names.isEmpty()) {
            return null;
        }
        String last = lastFor(context, target);
        Random random = new Random();
        String chosen = names.get(random.nextInt(names.size()));
        while (names.size() > 1 && chosen.equals(last)) {
            chosen = names.get(random.nextInt(names.size()));
        }
        return applySpecific(context, target, chosen);
    }

    /**
     * Re-applies the previous image for {@code target}. Pressing it again
     * toggles back (the undone image becomes the new "previous").
     */
    static String applyPrevious(Context context, int target) {
        String previous = previousFor(context, target);
        if (previous == null) {
            return null;
        }
        String current = lastFor(context, target);
        String applied = applySpecificInternal(context, target, previous, false);
        if (applied != null && current != null && !current.equals(previous)) {
            prefs(context).edit().putString(prevKeyFor(target), current).apply();
        }
        return applied;
    }

    /** Applies one specific stored image to {@code target}'s screen only. */
    static String applySpecific(Context context, int target, String name) {
        return applySpecificInternal(context, target, name, true);
    }

    private static String applySpecificInternal(Context context, int target, String name,
                                                boolean recordHistory) {
        if (name == null) {
            return null;
        }
        String previousLast = lastFor(context, target);
        File file = new File(folderFor(context, target), name);
        Bitmap bitmap = decodeDownscaled(file, MAX_WALLPAPER_DIMENSION);
        if (bitmap == null) {
            return null;
        }
        Bitmap prepared = prepareBitmap(context, bitmap, target);
        boolean ok;
        try {
            WallpaperManager manager = (WallpaperManager)
                    context.getSystemService(Context.WALLPAPER_SERVICE);
            manager.setBitmap(prepared, null, true, flagFor(target));
            ok = true;
        } catch (IOException | RuntimeException e) {
            ok = false;
        } finally {
            if (prepared != bitmap) {
                prepared.recycle();
            }
            bitmap.recycle();
        }
        if (!ok) {
            return null;
        }
        SharedPreferences.Editor editor = prefs(context).edit()
                .putString(lastKeyFor(target), name);
        if (recordHistory && previousLast != null && !previousLast.equals(name)) {
            editor.putString(prevKeyFor(target), previousLast);
        }
        editor.apply();
        return name;
    }

    /**
     * Applies the target's fit mode. {@code fill} hands the bitmap to the
     * system (which center-crops). {@code fit} letterboxes the whole image on
     * a dark canvas at the device aspect ratio; {@code stretch} distorts it
     * to fill the canvas exactly.
     */
    private static Bitmap prepareBitmap(Context context, Bitmap src, int target) {
        String fit = fitFor(context, target);
        if (FIT_FILL.equals(fit)) {
            return src;
        }
        int screenW = context.getResources().getDisplayMetrics().widthPixels;
        int screenH = context.getResources().getDisplayMetrics().heightPixels;
        if (screenW <= 0 || screenH <= 0) {
            return src;
        }
        int longest = Math.max(screenW, screenH);
        if (longest > MAX_WALLPAPER_DIMENSION) {
            float scale = (float) MAX_WALLPAPER_DIMENSION / longest;
            screenW = Math.max(1, Math.round(screenW * scale));
            screenH = Math.max(1, Math.round(screenH * scale));
        }
        Bitmap canvas = Bitmap.createBitmap(screenW, screenH, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(canvas);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        if (FIT_STRETCH.equals(fit)) {
            cv.drawBitmap(src, null, new RectF(0, 0, screenW, screenH), paint);
        } else { // fit: whole image, letterboxed
            cv.drawColor(Color.rgb(11, 11, 18));
            float scale = Math.min((float) screenW / src.getWidth(), (float) screenH / src.getHeight());
            int w = Math.max(1, Math.round(src.getWidth() * scale));
            int h = Math.max(1, Math.round(src.getHeight() * scale));
            int left = (screenW - w) / 2;
            int top = (screenH - h) / 2;
            cv.drawBitmap(src, null, new RectF(left, top, left + w, top + h), paint);
        }
        return canvas;
    }

    /** Decodes a small preview bitmap of {@code file} for the gallery strips. */
    static Bitmap decodeThumbnail(File file) {
        return decodeDownscaled(file, THUMBNAIL_DIMENSION);
    }

    /** Decodes a large preview bitmap of {@code file} for the full-screen preview. */
    static Bitmap decodePreview(File file) {
        return decodeDownscaled(file, PREVIEW_DIMENSION);
    }

    /** Decodes {@code file} with power-of-two sampling so the longest side fits. */
    private static Bitmap decodeDownscaled(File file, int maxDimension) {
        if (file == null || !file.isFile()) {
            return null;
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }
        int sampleSize = 1;
        int longest = Math.max(bounds.outWidth, bounds.outHeight);
        while (longest / (sampleSize * 2) >= maxDimension) {
            sampleSize *= 2;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sampleSize;
        return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
    }
}
