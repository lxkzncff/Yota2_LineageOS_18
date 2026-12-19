package com.yota.epdshell;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Environment;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Bundled stock backgrounds plus user images for the EPD screensaver. */
public final class ScreensaverCatalog {
    private static long cachedMinute = -1;
    private static Bitmap cachedBitmap;
    private static final int[] BUNDLED = {
            R.drawable.epd_saver_01, R.drawable.epd_saver_02,
            R.drawable.epd_saver_03, R.drawable.epd_saver_04,
            R.drawable.epd_saver_05, R.drawable.epd_saver_06,
            R.drawable.epd_saver_07, R.drawable.epd_saver_08,
            R.drawable.epd_saver_09, R.drawable.epd_saver_10,
            R.drawable.epd_saver_11, R.drawable.epd_saver_12,
            R.drawable.epd_saver_13, R.drawable.epd_saver_14,
            R.drawable.epd_saver_15, R.drawable.epd_saver_16
    };

    private ScreensaverCatalog() {
    }

    public static File userFolder(Context context) {
        try {
            File base = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES);
            return base == null ? null : new File(base, "EPD");
        } catch (Exception ignored) {
            return null;
        }
    }

    public static List<File> userImages(Context context) {
        List<File> result = new ArrayList<>();
        File folder = userFolder(context);
        if (folder == null || !folder.isDirectory()) {
            return result;
        }
        File[] files = folder.listFiles();
        if (files == null) {
            return result;
        }
        Arrays.sort(files, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        for (File file : files) {
            String name = file.getName().toLowerCase();
            if (file.isFile() && (name.endsWith(".png") || name.endsWith(".jpg")
                    || name.endsWith(".jpeg") || name.endsWith(".webp"))) {
                result.add(file);
            }
        }
        return result;
    }

    public static int count(Context context) {
        return BUNDLED.length + userImages(context).size();
    }

    public static Bitmap loadCurrent(Context context) {
        List<File> user = userImages(context);
        int total = BUNDLED.length + user.size();
        if (total == 0) {
            return null;
        }
        long minute = System.currentTimeMillis() / 60000L;
        if (minute == cachedMinute && cachedBitmap != null) {
            return cachedBitmap;
        }
        int index = (int) (minute % total);
        Bitmap result;
        if (index < BUNDLED.length) {
            result = BitmapFactory.decodeResource(context.getResources(), BUNDLED[index]);
        } else {
            result = BitmapFactory.decodeFile(user.get(index - BUNDLED.length).getAbsolutePath());
        }
        cachedBitmap = result;
        cachedMinute = minute;
        return result;
    }

    public static int firstBuiltin() {
        return BUNDLED[0];
    }
}
