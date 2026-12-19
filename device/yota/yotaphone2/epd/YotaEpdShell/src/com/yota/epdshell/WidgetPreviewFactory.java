package com.yota.epdshell;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/**
 * Creates the small grayscale previews used by the widget picker.
 */
public final class WidgetPreviewFactory {
    private WidgetPreviewFactory() {
    }

    /** Renders one built-in widget through the real EPD renderer and crops its slot. */
    public static Bitmap builtinPreview(Context context, EpdWidget widget) {
        EpdShellView view = new EpdShellView(context);
        EpdConfig config = EpdConfig.preview(widget);
        view.setConfig(config);
        view.setLocked(false);
        Bitmap full = view.renderToBitmap();
        Rect rect = EpdSpec.layout(EpdConfig.PREVIEW_LAYOUT).slots.get(0).rect;
        Bitmap crop = Bitmap.createBitmap(full, rect.left, rect.top,
                rect.width(), rect.height());
        full.recycle();
        return crop;
    }

    public static Bitmap appIcon(Context context, EpdWidget widget, int size) {
        if (widget == null || widget.packageName == null) {
            return null;
        }
        try {
            PackageManager pm = context.getPackageManager();
            Drawable drawable = null;
            if (widget.activityName != null && widget.activityName.length() > 0) {
                try {
                    drawable = pm.getActivityIcon(
                            new ComponentName(widget.packageName, widget.activityName));
                } catch (Throwable ignored) {
                }
            }
            if (drawable == null) {
                try {
                    drawable = pm.getApplicationIcon(widget.packageName);
                } catch (Throwable ignored) {
                }
            }
            if (drawable == null) {
                return null;
            }
            Bitmap raw = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas rawCanvas = new Canvas(raw);
            drawable.setBounds(0, 0, size, size);
            drawable.draw(rawCanvas);

            ColorMatrix matrix = new ColorMatrix();
            matrix.setSaturation(0f);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColorFilter(new ColorMatrixColorFilter(matrix));
            Bitmap result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            new Canvas(result).drawBitmap(raw, 0, 0, paint);
            raw.recycle();
            return result;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
