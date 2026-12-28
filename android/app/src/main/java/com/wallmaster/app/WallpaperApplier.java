package com.wallmaster.app;

import android.app.WallpaperManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Applies wallpaper images with {@link WallpaperManager}.
 *
 * <p>Home screen and lock screen keep <strong>independent image sets and
 * independent "last applied" markers</strong>: rotation picks the next entry
 * from each screen's own set (never repeating the last one for that screen),
 * and applying to one screen never touches the other.
 *
 * <p>Images picked in the UI are copied into per-target folders
 * ({@code files/home}, {@code files/lock}) so rotation keeps working after
 * the originals move. Legacy images from v1.0 (single shared set in
 * {@code files/wallpapers}) are migrated to the home set automatically.
 */
final class WallpaperApplier {

    // Preference keys shared with the UI and receivers.
    static final String PREFS_NAME = "wallmaster";
    static final String KEY_HOME_IMAGES = "home_images";
    static final String KEY_LOCK_IMAGES = "lock_images";
    static final String KEY_LEGACY_IMAGES = "images";            // v1.0 shared set
    static final String KEY_LAST_HOME = "last_home_image";
    static final String KEY_LAST_LOCK = "last_lock_image";
    static final String KEY_INTERVAL_MS = "interval_ms";
    static final String KEY_ROTATE_HOME = "rotate_home";
    static final String KEY_ROTATE_LOCK = "rotate_lock";

    static final int TARGET_HOME = 0;
    static final int TARGET_LOCK = 1;

    private static final int MAX_WALLPAPER_DIMENSION = 2560;
    private static final int THUMBNAIL_DIMENSION = 240;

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

    static File folderFor(Context context, int target) {
        File folder = new File(context.getFilesDir(), target == TARGET_LOCK ? "lock" : "home");
        folder.mkdirs();
        return folder;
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

    static void deleteImage(Context context, int target, String name) {
        File file = new File(folderFor(context, target), name);
        if (file.exists()) {
            file.delete();
        }
        Set<String> images = copySet(prefs(context), keyFor(target));
        images.remove(name);
        prefs(context).edit().putStringSet(keyFor(target), new HashSet<>(images)).apply();
        if (name.equals(lastFor(context, target))) {
            prefs(context).edit().remove(lastKeyFor(target)).apply();
        }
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

    private static boolean copyFile(File src, File dst) {
        try (InputStream in = new FileInputStream(src);
             OutputStream out = new FileOutputStream(dst)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return true;
        } catch (IOException e) {
            return false;
        }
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

    /** Applies one specific stored image to {@code target}'s screen only. */
    static String applySpecific(Context context, int target, String name) {
        if (name == null) {
            return null;
        }
        File file = new File(folderFor(context, target), name);
        Bitmap bitmap = decodeDownscaled(file, MAX_WALLPAPER_DIMENSION);
        if (bitmap == null) {
            return null;
        }
        try {
            WallpaperManager manager = (WallpaperManager)
                    context.getSystemService(Context.WALLPAPER_SERVICE);
            manager.setBitmap(bitmap, null, true, flagFor(target));
        } catch (IOException | RuntimeException e) {
            bitmap.recycle();
            return null;
        }
        bitmap.recycle();
        prefs(context).edit().putString(lastKeyFor(target), name).apply();
        return name;
    }

    /** Decodes a small preview bitmap of {@code file} for the gallery strips. */
    static Bitmap decodeThumbnail(File file) {
        return decodeDownscaled(file, THUMBNAIL_DIMENSION);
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
