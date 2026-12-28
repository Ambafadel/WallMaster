package com.wallmaster.app;

import android.app.WallpaperManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Applies the next wallpaper image with {@link WallpaperManager}.
 *
 * <p>The {@code which} flag selects the target screen(s):
 * {@link WallpaperManager#FLAG_SYSTEM} (home), {@link WallpaperManager#FLAG_LOCK}
 * (lock screen), or both combined. Images are decoded downscaled (max 2560px)
 * to bound memory on large photos.
 */
final class WallpaperApplier {

    static final String PREFS_NAME = "wallmaster";
    static final String KEY_IMAGES = "images";
    static final String KEY_LAST_IMAGE = "last_image";
    static final String KEY_INTERVAL_MS = "interval_ms";
    static final String KEY_TARGETS_FLAG = "targets_flag";
    static final String FOLDER_NAME = "wallpapers";

    private static final int MAX_DIMENSION = 2560;

    private WallpaperApplier() {
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    static File imageFolder(Context context) {
        return new File(context.getFilesDir(), FOLDER_NAME);
    }

    /**
     * Picks a random stored image (never the same one twice in a row when an
     * alternative exists) and applies it to the screen(s) in {@code which}.
     *
     * @return the applied image file name, or {@code null} if no image is
     *         selected / decoding or applying failed.
     */
    static String applyNext(Context context, int which) {
        SharedPreferences prefs = prefs(context);
        Set<String> selected = prefs.getStringSet(KEY_IMAGES, Collections.emptySet());
        if (selected.isEmpty()) {
            return null;
        }

        List<String> names = new ArrayList<>(selected);
        String last = prefs.getString(KEY_LAST_IMAGE, null);
        Random random = new Random();
        String chosen = names.get(random.nextInt(names.size()));
        while (names.size() > 1 && chosen.equals(last)) {
            chosen = names.get(random.nextInt(names.size()));
        }

        File file = new File(imageFolder(context), chosen);
        Bitmap bitmap = decodeScaled(file);
        if (bitmap == null) {
            return null;
        }
        try {
            WallpaperManager manager = (WallpaperManager)
                    context.getSystemService(Context.WALLPAPER_SERVICE);
            manager.setBitmap(bitmap, null, true, which);
        } catch (IOException | RuntimeException e) {
            bitmap.recycle();
            return null;
        }
        bitmap.recycle();

        prefs.edit().putString(KEY_LAST_IMAGE, chosen).apply();
        return chosen;
    }

    /** Decodes {@code file} with power-of-two sampling so the longest side fits. */
    private static Bitmap decodeScaled(File file) {
        if (!file.isFile()) {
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
        while (longest / (sampleSize * 2) >= MAX_DIMENSION) {
            sampleSize *= 2;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sampleSize;
        return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
    }
}
