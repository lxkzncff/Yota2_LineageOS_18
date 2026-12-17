package com.yota.epdshell;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.app.AppOpsManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.view.MotionEvent;
import android.view.View;

import java.text.SimpleDateFormat;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Renders an EPD-home-like 540x960 scene (status row, widgets, page dots, navigation
 * and lock icon) with stock YotaHub geometry. Intended to be fed into the new EPD
 * manager via renderToBitmap(); for now it also runs on the normal display.
 */
public final class EpdShellView extends View implements EpdBackend.Listener {
    public interface Listener {
        void onYotaSnap();
        void onBack();
        void onHome();
        void onMenu();
        void onAppToFront();
    }

    private enum WidgetType {
        CLOCK, WEATHER, NEWS, SMS, CALLS
    }

    private static final class Page {
        final EpdSpec.PageSpec spec;
        final WidgetType[] widgets;

        Page(int type, WidgetType[] widgets) {
            this.spec = EpdSpec.layout(type);
            this.widgets = widgets;
        }
    }

    private final List<Page> pages = new ArrayList<>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF dst = new RectF();
    private final Bitmap lockIcon;
    private final Bitmap backIcon;
    private final Bitmap homeIcon;
    private final Bitmap mirrorIcon;
    private final Bitmap app2frontIcon;
    private final Bitmap yotaSnapIcon;
    private final Bitmap menuIcon;

    private EpdBackend backend;
    private Listener listener;
    private int pageIndex;
    private boolean locked;
    private boolean mirroring;
    private float downX;
    private float downY;

    public EpdShellView(Context context) {
        super(context);
        setBackgroundColor(Color.BLACK);
        setFocusable(true);
        pages.add(new Page(7, new WidgetType[]{
                WidgetType.CLOCK, WidgetType.WEATHER, WidgetType.NEWS, WidgetType.SMS}));
        pages.add(new Page(7, new WidgetType[]{
                WidgetType.CALLS, WidgetType.CLOCK, WidgetType.WEATHER, WidgetType.NEWS}));

        lockIcon = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_epd_lock);
        backIcon = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_nav_back);
        homeIcon = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_nav_home);
        mirrorIcon = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_epd_mirror);
        app2frontIcon = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_epd_app2front);
        yotaSnapIcon = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_nav_yotasnap);
        menuIcon = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_nav_menu);

        text.setColor(Color.WHITE);
        text.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        paint.setColor(Color.WHITE);
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setBackend(EpdBackend newBackend) {
        if (backend != null) {
            backend.unregisterListener(this);
        }
        backend = newBackend;
        if (backend != null) {
            backend.registerListener(this);
            locked = backend.isEpdLocked();
            mirroring = backend.isMirroring();
        }
        invalidate();
    }

    /** Frame source for the future EPD manager. */
    public Bitmap renderToBitmap() {
        Bitmap bitmap = Bitmap.createBitmap(EpdSpec.WIDTH, EpdSpec.HEIGHT, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawScene(canvas);
        return bitmap;
    }

    public boolean isLocked() {
        return locked;
    }

    public void setLocked(boolean value) {
        if (locked != value) {
            locked = value;
            invalidate();
        }
    }

    public int getPageIndex() {
        return pageIndex;
    }

    public void toggleLock() {
        if (backend != null) {
            if (locked) {
                backend.unlockEpd();
            } else {
                backend.lockEpd();
            }
        } else {
            locked = !locked;
            invalidate();
        }
    }

    public void toggleMirroring() {
        if (backend == null) {
            mirroring = !mirroring;
        } else if (mirroring) {
            backend.stopMirroring();
        } else {
            backend.startMirroring();
        }
        invalidate();
    }

    // ---- EpdBackend.Listener (may be called from a worker thread) ----

    @Override
    public void onEpdLocked() {
        locked = true;
        postInvalidate();
    }

    @Override
    public void onEpdUnlocked() {
        locked = false;
        postInvalidate();
    }

    @Override
    public void onMirroringStarted() {
        mirroring = true;
        postInvalidate();
    }

    @Override
    public void onMirroringStopped() {
        mirroring = false;
        postInvalidate();
    }

    // ---- drawing ----

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawColor(Color.BLACK);
        float s = scale();
        float dx = (getWidth() - EpdSpec.WIDTH * s) / 2f;
        float dy = (getHeight() - EpdSpec.HEIGHT * s) / 2f;
        canvas.save();
        canvas.translate(dx, dy);
        canvas.scale(s, s);
        drawScene(canvas);
        canvas.restore();
    }

    private float scale() {
        if (getWidth() == 0 || getHeight() == 0) {
            return 1f;
        }
        return Math.min(getWidth() / (float) EpdSpec.WIDTH,
                getHeight() / (float) EpdSpec.HEIGHT);
    }

    private void drawScene(Canvas c) {
        c.drawColor(Color.BLACK);
        Page page = pages.get(pageIndex);
        for (int i = 0; i < page.spec.slots.size(); i++) {
            EpdSpec.Slot slot = page.spec.slots.get(i);
            WidgetType type = page.widgets[Math.min(i, page.widgets.length - 1)];
            drawWidget(c, slot.rect, type);
        }
        drawWidgetSeparators(c, page);
        drawStatusBar(c);
        drawDots(c);
        drawNav(c);
    }

    private void drawWidgetSeparators(Canvas c, Page page) {
        Paint separator = new Paint(Paint.ANTI_ALIAS_FLAG);
        separator.setColor(Color.GRAY);
        separator.setStyle(Paint.Style.FILL);
        for (int i = 0; i + 1 < page.spec.slots.size(); i++) {
            Rect r = page.spec.slots.get(i).rect;
            if (r.height() > EpdSpec.HEIGHT / 2) {
                continue;
            }
            c.drawRect(EpdSpec.PAD_LEFT, r.bottom,
                    EpdSpec.WIDTH - EpdSpec.PAD_RIGHT, r.bottom + 1, separator);
        }
    }

    private void drawStatusBar(Canvas c) {
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextSize(21f);
        text.setTextAlign(Paint.Align.RIGHT);
        String time = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
        float timeWidth = text.measureText(time);
        float timeRight = EpdSpec.WIDTH - 14f;
        c.drawText(time, timeRight, 27f, text);

        float batteryRight = timeRight - timeWidth - 10f;
        float batteryW = 24f;
        float batteryH = 12f;
        float batteryTop = 14f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.6f);
        paint.setColor(Color.WHITE);
        RectF batteryRect = new RectF(batteryRight - batteryW, batteryTop, batteryRight, batteryTop + batteryH);
        c.drawRoundRect(batteryRect, 2.5f, 2.5f, paint);
        paint.setStyle(Paint.Style.FILL);
        c.drawRoundRect(new RectF(batteryRight, batteryTop + 3.5f, batteryRight + 2.5f,
                batteryTop + batteryH - 3.5f), 1f, 1f, paint);
        int level = Math.max(0, Math.min(100, batteryLevel()));
        float innerWidth = (batteryW - 4f) * level / 100f;
        c.drawRect(new RectF(batteryRight - batteryW + 2f, batteryTop + 2f,
                batteryRight - batteryW + 2f + innerWidth, batteryTop + batteryH - 2f), paint);

        float signalRight = batteryRight - batteryW - 8f;
        for (int i = 0; i < 4; i++) {
            float barHeight = 4f + i * 3f;
            float x = signalRight - (4 - i) * 5.5f;
            c.drawRect(new RectF(x, 27f - barHeight, x + 3.5f, 27f), paint);
        }

        if (locationActive()) {
            drawLocationPin(c, signalRight - 34f, 20f);
        }

        c.drawCircle(16f, 20f, 3f, paint);
        c.drawCircle(27f, 20f, 3f, paint);
    }

    private boolean locationActive() {
        try {
            AppOpsManager appOps = (AppOpsManager) getContext()
                    .getSystemService(Context.APP_OPS_SERVICE);
            if (appOps == null) {
                return false;
            }
            int op = 42; // OP_MONITOR_HIGH_POWER_LOCATION
            try {
                Field f = AppOpsManager.class.getField("OP_MONITOR_HIGH_POWER_LOCATION");
                op = f.getInt(null);
            } catch (Throwable ignored) {
            }
            List<AppOpsManager.PackageOps> packages = appOps.getPackagesForOps(new int[]{op});
            if (packages != null) {
                for (AppOpsManager.PackageOps packageOps : packages) {
                    for (AppOpsManager.OpEntry entry : packageOps.getOps()) {
                        if (entry.getOp() != op) {
                            continue;
                        }
                        try {
                            Method isRunning = AppOpsManager.OpEntry.class
                                    .getMethod("isRunning");
                            if ((Boolean) isRunning.invoke(entry)) {
                                return true;
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            return false;
        }
        return false;
    }

    private void drawLocationPin(Canvas c, float cx, float cy) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        Path pin = new Path();
        pin.moveTo(cx, cy + 7f);
        pin.cubicTo(cx - 7f, cy - 1f, cx - 7f, cy - 9f, cx, cy - 9f);
        pin.cubicTo(cx + 7f, cy - 9f, cx + 7f, cy - 1f, cx, cy + 7f);
        pin.close();
        c.drawPath(pin, paint);
        paint.setColor(Color.BLACK);
        c.drawCircle(cx, cy - 3f, 2.2f, paint);
        paint.setColor(Color.WHITE);
    }

    private int batteryLevel() {
        try {
            Intent intent = getContext().registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (intent != null) {
                int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                if (level >= 0 && scale > 0) {
                    return level * 100 / scale;
                }
            }
        } catch (Exception ignored) {
        }
        return 80;
    }

    private void drawWidget(Canvas c, Rect r, WidgetType type) {
        switch (type) {
            case CLOCK:
                drawClock(c, r);
                break;
            case WEATHER:
                drawWeather(c, r);
                break;
            case NEWS:
                drawNews(c, r);
                break;
            case SMS:
                drawSms(c, r);
                break;
            case CALLS:
            default:
                drawCalls(c, r);
                break;
        }
    }

    private void drawClock(Canvas c, Rect r) {
        float timeSize = Math.min(r.height() * 0.55f, 96f);
        text.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        text.setTextSize(timeSize);
        text.setTextAlign(Paint.Align.LEFT);
        String time = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
        c.drawText(time, r.left + 2f, r.top + timeSize * 0.82f, text);

        float small = Math.min(18f, r.height() * 0.13f);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextSize(small);
        text.setTextAlign(Paint.Align.RIGHT);
        String date = new SimpleDateFormat("EEE, d MMM", new Locale("ru")).format(new Date());
        c.drawText(date, r.right, r.top + small + 4f, text);
        c.drawText(getContext().getString(R.string.clock_alarm), r.right, r.bottom - 6f, text);
    }

    private void drawWeather(Canvas c, Rect r) {
        Context ctx = getContext();
        float label = Math.min(28f, r.height() * 0.17f);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextSize(label);
        text.setTextAlign(Paint.Align.LEFT);
        c.drawText(ctx.getString(R.string.weather_city), r.left + 2f, r.top + label + 2f, text);

        float tempSize = Math.min(r.height() * 0.42f, 72f);
        text.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        text.setTextSize(tempSize);
        c.drawText(ctx.getString(R.string.weather_temp), r.left + 2f,
                r.top + label + 6f + tempSize * 0.92f, text);

        float condSize = Math.min(20f, r.height() * 0.12f);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextSize(condSize);
        c.drawText(ctx.getString(R.string.weather_cond), r.left + 2f, r.bottom - 8f, text);
    }

    private void drawNews(Canvas c, Rect r) {
        Context ctx = getContext();
        float labelSize = Math.min(18f, r.height() * 0.115f);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextSize(labelSize);
        text.setTextAlign(Paint.Align.LEFT);
        c.drawText(ctx.getString(R.string.news_label), r.left + 2f, r.top + labelSize + 4f, text);

        float headSize = Math.min(27f, r.height() * 0.165f);
        drawWrapped(c, ctx.getString(R.string.news_headline), r.left + 2f,
                r.top + labelSize + 10f + headSize, r.width() - 4f, headSize, 2,
                headSize * 1.25f);

        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextSize(14f);
        text.setTextAlign(Paint.Align.LEFT);
        c.drawText(ctx.getString(R.string.news_source), r.left + 2f, r.bottom - 6f, text);
    }

    private void drawSms(Canvas c, Rect r) {
        Context ctx = getContext();
        float labelSize = Math.min(18f, r.height() * 0.115f);
        float x = r.left + 2f;
        float y = r.top + labelSize + 4f;
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextSize(labelSize);
        text.setTextAlign(Paint.Align.LEFT);
        c.drawText(ctx.getString(R.string.sms_label), x, y, text);

        float senderSize = Math.min(24f, r.height() * 0.15f);
        y += 6f + senderSize;
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextSize(senderSize);
        c.drawText(ctx.getString(R.string.sms_sender), x, y, text);

        float msgSize = Math.min(26f, r.height() * 0.16f);
        drawWrapped(c, ctx.getString(R.string.sms_text), x, y + 8f + msgSize,
                r.width() - 4f, msgSize, 2, msgSize * 1.25f);
    }

    private void drawCalls(Canvas c, Rect r) {
        Context ctx = getContext();
        float labelSize = Math.min(18f, r.height() * 0.115f);
        float x = r.left + 2f;
        float y = r.top + labelSize + 4f;
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextSize(labelSize);
        text.setTextAlign(Paint.Align.LEFT);
        c.drawText(ctx.getString(R.string.calls_label), x, y, text);

        float big = Math.min(r.height() * 0.34f, 56f);
        text.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        text.setTextSize(big);
        float baseline = y + 8f + big * 0.85f;
        c.drawText("2", x, baseline, text);
        float nameX = x + text.measureText("2") + 12f;

        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextSize(24f);
        c.drawText(ctx.getString(R.string.calls_name), nameX, baseline - 18f, text);
        text.setTextSize(16f);
        c.drawText(ctx.getString(R.string.calls_detail), nameX, baseline, text);
    }

    private void drawWrapped(Canvas c, String s, float x, float y, float maxWidth,
                             float size, int maxLines, float lineHeight) {
        text.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        text.setTextSize(size);
        text.setTextAlign(Paint.Align.LEFT);
        int index = 0;
        int line = 0;
        while (index < s.length() && line < maxLines) {
            int count = text.breakText(s, index, s.length(), true, maxWidth, null);
            if (count <= 0) {
                break;
            }
            int end = index + count;
            if (end < s.length()) {
                int space = s.lastIndexOf(' ', end);
                if (space > index) {
                    end = space;
                }
            }
            c.drawText(s.substring(index, end), x, y + line * lineHeight, text);
            index = end;
            while (index < s.length() && s.charAt(index) == ' ') {
                index++;
            }
            line++;
        }
    }

    private void drawDots(Canvas c) {
        int n = pages.size();
        float cy = 896f;
        float spacing = 20f;
        float startX = EpdSpec.WIDTH / 2f - (n - 1) * spacing / 2f;
        for (int i = 0; i < n; i++) {
            paint.setColor(Color.WHITE);
            if (i == pageIndex) {
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle(startX + i * spacing, cy, 4f, paint);
            } else {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.5f);
                c.drawCircle(startX + i * spacing, cy, 3f, paint);
            }
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawNav(Canvas c) {
        float cy = 936f;
        drawCenteredIcon(c, yotaSnapIcon, 54f, cy, 28f, 1f);
        drawCenteredIcon(c, backIcon, 162f, cy, 34f, 1f);
        if (locked) {
            drawCenteredIcon(c, lockIcon, 270f, cy, 32f, 1f);
        } else {
            drawCenteredIcon(c, homeIcon, 270f, cy, 36f, 1f);
        }
        drawCenteredIcon(c, menuIcon, 378f, cy, 28f, 1f);
        drawCenteredIcon(c, mirrorIcon, 486f, cy, 30f, mirroring ? 1f : 0.55f);
    }

    private void drawCenteredIcon(Canvas c, Bitmap bitmap, float cx, float cy, float size, float alpha) {
        if (bitmap == null) {
            return;
        }
        paint.setAlpha((int) (255 * alpha));
        dst.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f);
        c.drawBitmap(bitmap, null, dst, paint);
        paint.setAlpha(255);
    }

    // ---- touch ----

    private float toSpecX(float x) {
        if (getWidth() == 0 || getHeight() == 0) {
            return x;
        }
        float s = scale();
        float dx = (getWidth() - EpdSpec.WIDTH * s) / 2f;
        return (x - dx) / s;
    }

    private float toSpecY(float y) {
        if (getWidth() == 0 || getHeight() == 0) {
            return y;
        }
        float s = scale();
        float dy = (getHeight() - EpdSpec.HEIGHT * s) / 2f;
        return (y - dy) / s;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = toSpecX(event.getX());
                downY = toSpecY(event.getY());
                return true;
            case MotionEvent.ACTION_UP: {
                float x = toSpecX(event.getX());
                float y = toSpecY(event.getY());
                float dx = x - downX;
                float dy = y - downY;
                android.util.Log.d("YotaEpdShell", "up dx=" + dx + " dy=" + dy
                        + " downX=" + downX + " downY=" + downY
                        + " x=" + x + " y=" + y);

                if (locked) {
                    if (x > EpdSpec.WIDTH / 2f - 40f && x < EpdSpec.WIDTH / 2f + 40f
                            && y > EpdSpec.HEIGHT - 70f) {
                        toggleLock();
                    }
                    return true;
                }
                if (y >= 908f) {
                    if (x < 108f) {
                        if (listener != null) {
                            listener.onYotaSnap();
                        }
                    } else if (x < 216f) {
                        if (listener != null) {
                            listener.onBack();
                        }
                    } else if (x < 324f) {
                        if (listener != null) {
                            listener.onHome();
                        }
                        pageIndex = 0;
                        invalidate();
                    } else if (x < 432f) {
                        if (listener != null) {
                            listener.onMenu();
                        }
                    } else {
                        toggleMirroring();
                    }
                    return true;
                }
                if (Math.abs(dx) > 60f && Math.abs(dy) < 80f) {
                    if (dx < 0) {
                        if (pageIndex + 1 < pages.size()) {
                            pageIndex++;
                        }
                    } else if (pageIndex > 0) {
                        pageIndex--;
                    }
                    invalidate();
                    return true;
                }
                return true;
            }
            default:
                return super.onTouchEvent(event);
        }
    }
}
