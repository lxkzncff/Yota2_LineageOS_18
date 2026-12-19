package com.yota.epdshell;

import android.content.Context;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.app.AppOpsManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Path;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.BatteryManager;
import android.view.MotionEvent;
import android.view.View;

import com.yota.epdshell.sudoku.SudokuPageView;

import java.text.SimpleDateFormat;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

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

    public interface PageChangeListener {
        void onPageChanged(int pageIndex);
    }

    public interface SlotClickListener {
        void onSlotClick(int pageIndex, int slotIndex, EpdWidget widget);
    }

    public interface SettingsClickListener {
        void onSettingsClick(int pageIndex, int slotIndex, EpdWidget widget);
    }

    private final List<EpdConfig.Page> pages = new ArrayList<>();
    private final Map<String, Bitmap> appIconCache = new HashMap<>();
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
    private final Bitmap settingsIcon;

    private EpdBackend backend;
    private Listener listener;
    private PageChangeListener pageChangeListener;
    private SlotClickListener slotClickListener;
    private SettingsClickListener settingsClickListener;
    private String loadedConfigJson = "";
    private int selectedSlot = -1;
    private boolean loading = false;
    private boolean interactiveFullscreen = false;
    private boolean sudokuTouchActive = false;
    private boolean sudokuSwiping = false;
    private float sudokuDownX;
    private float sudokuDownY;
    private SudokuPageView sudokuPage;
    private static final int SUDOKU_CONTENT_TOP = 40;
    private static final int SUDOKU_CONTENT_BOTTOM = 880;
    private int pageIndex;
    private boolean locked;
    private boolean mirroring;
    private float downX;
    private float downY;

    public EpdShellView(Context context) {
        super(context);
        setBackgroundColor(Color.BLACK);
        setFocusable(true);

        lockIcon = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_epd_lock);
        backIcon = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_nav_back);
        homeIcon = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_nav_home);
        mirrorIcon = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_epd_mirror);
        app2frontIcon = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_epd_app2front);
        yotaSnapIcon = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_nav_yotasnap);
        menuIcon = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_nav_menu);
        settingsIcon = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_epd_settings);

        text.setColor(Color.WHITE);
        text.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        paint.setColor(Color.WHITE);
        reloadConfig(context);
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
        if (loading) {
            drawLoading(canvas);
        } else {
            drawScene(canvas);
        }
        return bitmap;
    }

    public void setLoading(boolean value) {
        loading = value;
        invalidate();
    }

    public void setInteractiveFullscreen(boolean value) {
        interactiveFullscreen = value;
        if (!value) {
            sudokuTouchActive = false;
        }
    }

    private void drawLoading(Canvas c) {
        c.drawColor(Color.BLACK);
        float radius = 28f;
        float cx = EpdSpec.WIDTH / 2f;
        float cy = EpdSpec.HEIGHT / 2f;
        RectF ring = new RectF(cx - radius, cy - radius, cx + radius, cy + radius);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(5f);
        paint.setColor(Color.WHITE);
        float start = (System.currentTimeMillis() % 1000L) / 1000f * 360f;
        c.drawArc(ring, start, 270f, false, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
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

    public int getPageCount() {
        return pages.size();
    }

    public void setPageIndex(int index) {
        if (pages.isEmpty()) {
            return;
        }
        int next = Math.max(0, Math.min(index, pages.size() - 1));
        if (next != pageIndex) {
            pageIndex = next;
            sudokuTouchActive = false;
            sudokuSwiping = false;
            invalidate();
            if (pageChangeListener != null) {
                pageChangeListener.onPageChanged(pageIndex);
            }
        }
    }

    public void setPageChangeListener(PageChangeListener listener) {
        this.pageChangeListener = listener;
    }

    public void setSlotClickListener(SlotClickListener listener) {
        this.slotClickListener = listener;
    }

    public void setSettingsClickListener(SettingsClickListener listener) {
        this.settingsClickListener = listener;
    }

    public void setSelectedSlot(int slot) {
        if (selectedSlot != slot) {
            selectedSlot = slot;
            invalidate();
        }
    }

    /**
     * Reloads the saved page configuration. Called by the shell service before
     * each frame, so a change made by the manager is reflected on the next tick.
     */
    public void reloadConfig(Context context) {
        setConfig(EpdConfig.load(context));
    }

    public void setConfig(EpdConfig config) {
        String json = config.toJson();
        if (json.equals(loadedConfigJson)) {
            return;
        }
        pages.clear();
        pages.addAll(config.pages);
        loadedConfigJson = json;
        appIconCache.clear();
        if (pageIndex >= pages.size()) {
            pageIndex = 0;
        }
        selectedSlot = -1;
        invalidate();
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
        if (pages.isEmpty()) {
            return;
        }
        EpdConfig.Page page = pages.get(pageIndex);
        EpdSpec.PageSpec spec = EpdSpec.layout(page.layout);
        for (int i = 0; i < spec.slots.size(); i++) {
            EpdSpec.Slot slot = spec.slots.get(i);
            EpdWidget widget = i < page.widgets.size() ? page.widgets.get(i) : EpdWidget.empty();
            drawWidget(c, slot.rect, widget);
            if (widget.kind != EpdWidget.Kind.EMPTY) {
                drawGear(c, slot.rect);
            }
        }
        drawWidgetSeparators(c, spec);
        if (selectedSlot >= 0 && selectedSlot < spec.slots.size()) {
            drawSelection(c, spec.slots.get(selectedSlot).rect);
        }
        drawStatusBar(c);
        drawDots(c);
        drawNav(c);
    }

    private void drawWidgetSeparators(Canvas c, EpdSpec.PageSpec page) {
        Paint separator = new Paint(Paint.ANTI_ALIAS_FLAG);
        separator.setColor(Color.GRAY);
        separator.setStyle(Paint.Style.FILL);
        for (int i = 0; i + 1 < page.slots.size(); i++) {
            Rect r = page.slots.get(i).rect;
            if (r.height() > EpdSpec.HEIGHT / 2) {
                continue;
            }
            c.drawRect(EpdSpec.PAD_LEFT, r.bottom,
                    EpdSpec.WIDTH - EpdSpec.PAD_RIGHT, r.bottom + 1, separator);
        }
    }

    private void drawSelection(Canvas c, Rect r) {
        Paint selection = new Paint(Paint.ANTI_ALIAS_FLAG);
        selection.setColor(Color.WHITE);
        selection.setStyle(Paint.Style.STROKE);
        selection.setStrokeWidth(2f);
        c.drawRect(r.left + 1f, r.top + 1f, r.right - 1f, r.bottom - 1f, selection);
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

    private void drawWidget(Canvas c, Rect r, EpdWidget widget) {
        if (widget == null) {
            return;
        }
        switch (widget.kind) {
            case CLOCK:
                drawClock(c, r, widget);
                break;
            case WEATHER:
                drawWeather(c, r, widget);
                break;
            case NEWS:
                drawNews(c, r, widget);
                break;
            case SMS:
                drawSms(c, r, widget);
                break;
            case CALLS:
                drawCalls(c, r, widget);
                break;
            case APP:
                drawAppLink(c, r, widget);
                break;
            case SCREENSAVER:
                drawScreensaver(c, r);
                break;
            case SUDOKU:
                drawSudoku(c, r);
                break;
            case CHESS:
                drawFullscreenPlaceholder(c, r, R.string.widget_chess);
                break;
            case BOOK:
                drawFullscreenPlaceholder(c, r, R.string.widget_book);
                break;
            case EMPTY:
            default:
                break;
        }
    }

    private void drawGear(Canvas c, Rect r) {
        if (settingsIcon == null) {
            return;
        }
        float size = 26f;
        float right = r.right - 4f;
        float top = r.top + 4f;
        paint.setAlpha(255);
        dst.set(right - size, top, right, top + size);
        c.drawBitmap(settingsIcon, null, dst, paint);
    }

    public static Rect gearRect(Rect slot) {
        return new Rect(slot.right - 32, slot.top, slot.right, slot.top + 32);
    }

    private void drawAppLink(Canvas c, Rect r, EpdWidget widget) {
        Context ctx = getContext();
        float labelSize = Math.min(16f, r.height() * 0.10f);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextSize(labelSize);
        text.setTextAlign(Paint.Align.LEFT);
        c.drawText(ctx.getString(R.string.widget_app), r.left + 2f, r.top + labelSize + 4f, text);

        Bitmap icon = appIcon(widget);
        float iconSize = Math.max(32f, Math.min(r.height() - labelSize - 24f, 96f));
        float iconLeft = r.left + 2f;
        float iconTop = r.top + labelSize + 12f;
        if (icon != null) {
            paint.setAlpha(255);
            dst.set(iconLeft, iconTop, iconLeft + iconSize, iconTop + iconSize);
            c.drawBitmap(icon, null, dst, paint);
        } else {
            paint.setColor(Color.WHITE);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2f);
            c.drawRect(iconLeft, iconTop, iconLeft + iconSize, iconTop + iconSize, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        float textLeft = iconLeft + iconSize + 18f;
        float textWidth = Math.max(20f, r.right - textLeft - 2f);
        float nameSize = Math.min(30f, r.height() * 0.19f);
        drawWrapped(c, widget.displayName(ctx), textLeft, iconTop + nameSize,
                textWidth, nameSize, 2, nameSize * 1.15f);

        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextSize(Math.min(14f, r.height() * 0.10f));
        text.setTextAlign(Paint.Align.LEFT);
        c.drawText(ctx.getString(R.string.widget_app_open), textLeft, r.bottom - 10f, text);
    }

    private Bitmap appIcon(EpdWidget widget) {
        if (widget == null || widget.packageName == null) {
            return null;
        }
        String key = widget.key();
        if (appIconCache.containsKey(key)) {
            return appIconCache.get(key);
        }
        Bitmap result = null;
        try {
            PackageManager pm = getContext().getPackageManager();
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
            if (drawable != null) {
                int size = 128;
                Bitmap raw = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                Canvas iconCanvas = new Canvas(raw);
                drawable.setBounds(0, 0, size, size);
                drawable.draw(iconCanvas);

                ColorMatrix matrix = new ColorMatrix();
                matrix.setSaturation(0f);
                Paint filterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                filterPaint.setColorFilter(new ColorMatrixColorFilter(matrix));
                result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                new Canvas(result).drawBitmap(raw, 0, 0, filterPaint);
                raw.recycle();
            }
        } catch (Throwable ignored) {
            result = null;
        }
        appIconCache.put(key, result);
        return result;
    }

    private void drawScreensaver(Canvas c, Rect r) {
        Bitmap image = ScreensaverCatalog.loadCurrent(getContext());
        if (image == null) {
            drawFullscreenPlaceholder(c, r, R.string.widget_screensaver);
            return;
        }
        paint.setAlpha(255);
        dst.set(r);
        c.drawBitmap(image, null, dst, paint);
    }

    private void drawFullscreenPlaceholder(Canvas c, Rect r, int labelRes) {
        text.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        text.setTextSize(Math.min(40f, r.height() * 0.09f));
        text.setTextAlign(Paint.Align.CENTER);
        String label = getContext().getString(labelRes);
        c.drawText(label, r.left + r.width() / 2f,
                r.top + r.height() / 2f, text);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextSize(Math.min(18f, r.height() * 0.035f));
        c.drawText(getContext().getString(R.string.widget_in_development),
                r.left + r.width() / 2f, r.top + r.height() / 2f + 42f, text);
        text.setTextAlign(Paint.Align.LEFT);
    }

    private void drawSudoku(Canvas c, Rect r) {
        if (sudokuPage == null) {
            sudokuPage = new SudokuPageView(getContext());
        }
        int width = r.width();
        int height = SUDOKU_CONTENT_BOTTOM - SUDOKU_CONTENT_TOP;
        if (width <= 0 || height <= 0) {
            return;
        }
        int widthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY);
        int heightSpec = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY);
        sudokuPage.measure(widthSpec, heightSpec);
        sudokuPage.layout(0, 0, width, height);
        c.save();
        c.translate(r.left, SUDOKU_CONTENT_TOP);
        sudokuPage.draw(c);
        c.restore();
    }

    private void drawClock(Canvas c, Rect r, EpdWidget widget) {
        if ("analog".equals(widget.option("style", "digital"))) {
            drawAnalogClock(c, r, widget);
            return;
        }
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
        if (widget.boolOption("show_date", true)) {
            c.drawText(date, r.right - 34f, r.top + small + 4f, text);
        }
        if (widget.boolOption("show_alarm", true)) {
            c.drawText(getContext().getString(R.string.clock_alarm),
                    r.right - 34f, r.bottom - 6f, text);
        }
    }

    private void drawAnalogClock(Canvas c, Rect r, EpdWidget widget) {
        float diameter = Math.min(r.height() - 16f, 140f);
        float cx = r.left + 12f + diameter / 2f;
        float cy = r.top + r.height() / 2f;

        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(Color.WHITE);
        paint.setStrokeWidth(2.2f);
        c.drawCircle(cx, cy, diameter / 2f, paint);
        for (int i = 0; i < 12; i++) {
            double angle = Math.PI * 2.0 * i / 12.0;
            float inner = diameter / 2f - (i % 3 == 0 ? 9f : 6f);
            float outer = diameter / 2f - 3f;
            c.drawLine(cx + (float) Math.sin(angle) * inner,
                    cy - (float) Math.cos(angle) * inner,
                    cx + (float) Math.sin(angle) * outer,
                    cy - (float) Math.cos(angle) * outer, paint);
        }
        Calendar now = Calendar.getInstance();
        float hourAngle = (now.get(Calendar.HOUR) % 12 + now.get(Calendar.MINUTE) / 60f)
                * 30f;
        float minuteAngle = now.get(Calendar.MINUTE) * 6f;
        paint.setStrokeWidth(4f);
        drawHand(c, cx, cy, hourAngle, diameter * 0.23f);
        paint.setStrokeWidth(2.5f);
        drawHand(c, cx, cy, minuteAngle, diameter * 0.34f);
        paint.setStyle(Paint.Style.FILL);
        c.drawCircle(cx, cy, 3.2f, paint);

        float small = Math.min(18f, r.height() * 0.13f);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextSize(small);
        text.setTextAlign(Paint.Align.LEFT);
        float textX = cx + diameter / 2f + 18f;
        if (widget.boolOption("show_date", true)) {
            String date = new SimpleDateFormat("EEE, d MMM", new Locale("ru"))
                    .format(new Date());
            c.drawText(date, textX, r.top + small + 4f, text);
        }
        if (widget.boolOption("show_alarm", true)) {
            c.drawText(getContext().getString(R.string.clock_alarm),
                    textX, r.bottom - 8f, text);
        }
    }

    private void drawHand(Canvas c, float cx, float cy, float angle, float length) {
        double radians = Math.toRadians(angle);
        c.drawLine(cx, cy, cx + (float) Math.sin(radians) * length,
                cy - (float) Math.cos(radians) * length, paint);
    }

    private void drawWeather(Canvas c, Rect r, EpdWidget widget) {
        Context ctx = getContext();
        String city = widget.option("city", "Москва").trim();
        if (city.length() == 0) {
            city = "Москва";
        }
        WeatherCatalog.CityWeather weather = WeatherCatalog.findCity(city);
        if (weather == null) {
            float label = Math.min(28f, r.height() * 0.17f);
            text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            text.setTextSize(label);
            text.setTextAlign(Paint.Align.LEFT);
            c.drawText(city, r.left + 2f, r.top + label + 2f, text);
            float tempSize = Math.min(r.height() * 0.42f, 72f);
            text.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            text.setTextSize(tempSize);
            c.drawText("--°", r.left + 2f, r.top + label + 6f + tempSize * 0.92f, text);
            text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            text.setTextSize(Math.min(20f, r.height() * 0.12f));
            c.drawText(getContext().getString(R.string.weather_no_data),
                    r.left + 2f, r.bottom - 8f, text);
            return;
        }
        float label = Math.min(28f, r.height() * 0.17f);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextSize(label);
        text.setTextAlign(Paint.Align.LEFT);
        c.drawText(weather.city, r.left + 2f, r.top + label + 2f, text);

        float tempSize = Math.min(r.height() * 0.42f, 72f);
        text.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        text.setTextSize(tempSize);
        c.drawText(weather.tempText(), r.left + 2f,
                r.top + label + 6f + tempSize * 0.92f, text);

        float condSize = Math.min(20f, r.height() * 0.12f);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextSize(condSize);
        c.drawText(weather.widgetCondition(), r.left + 2f, r.bottom - 8f, text);
    }

    private void drawNews(Canvas c, Rect r, EpdWidget widget) {
        Context ctx = getContext();
        NewsCatalog.Source source =
                NewsCatalog.forSource(widget.option("source", "Lenta.ru"));
        float labelSize = Math.min(18f, r.height() * 0.115f);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextSize(labelSize);
        text.setTextAlign(Paint.Align.LEFT);
        c.drawText(ctx.getString(R.string.news_label), r.left + 2f, r.top + labelSize + 4f, text);

        float headSize = Math.min(27f, r.height() * 0.165f);
        drawWrapped(c, source.headline, r.left + 2f,
                r.top + labelSize + 10f + headSize, r.width() - 4f, headSize, 2,
                headSize * 1.25f);

        if (widget.boolOption("show_source", true)) {
            text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            text.setTextSize(14f);
            text.setTextAlign(Paint.Align.LEFT);
            c.drawText(source.meta, r.left + 2f,
                    r.bottom - 6f, text);
        }
    }

    private void drawSms(Canvas c, Rect r, EpdWidget widget) {
        Context ctx = getContext();
        float labelSize = Math.min(18f, r.height() * 0.115f);
        float x = r.left + 2f;
        float y = r.top + labelSize + 4f;
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextSize(labelSize);
        text.setTextAlign(Paint.Align.LEFT);
        c.drawText(ctx.getString(R.string.sms_label), x, y, text);

        float msgSize = Math.min(26f, r.height() * 0.16f);
        float messageBaseline;
        if (widget.boolOption("show_sender", true)) {
            float senderSize = Math.min(24f, r.height() * 0.15f);
            y += 6f + senderSize;
            text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            text.setTextSize(senderSize);
            c.drawText(ctx.getString(R.string.sms_sender), x, y, text);
            messageBaseline = y + 8f + msgSize;
        } else {
            messageBaseline = r.top + labelSize + 10f + msgSize;
        }
        drawWrapped(c, ctx.getString(R.string.sms_text), x, messageBaseline,
                r.width() - 4f, msgSize, 2, msgSize * 1.25f);
    }

    private void drawCalls(Canvas c, Rect r, EpdWidget widget) {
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
        if (widget.boolOption("show_name", true)) {
            c.drawText(ctx.getString(R.string.calls_name), nameX, baseline - 18f, text);
        }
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
        drawCenteredIcon(c, backIcon, 108f, cy, 34f, 1f);
        if (locked) {
            drawCenteredIcon(c, lockIcon, 270f, cy, 32f, 1f);
        } else {
            drawCenteredIcon(c, homeIcon, 270f, cy, 36f, 1f);
        }
        drawCenteredIcon(c, mirrorIcon, 432f, cy, 30f, mirroring ? 1f : 0.55f);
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

    private boolean isFullscreenAppPage(int index) {
        return index >= 0 && index < pages.size() && pages.get(index).layout == 20;
    }

    private int homePageIndex() {
        for (int i = 0; i < pages.size(); i++) {
            if (!isFullscreenAppPage(i)) {
                return i;
            }
        }
        return 0;
    }

    private void goHome() {
        setPageIndex(homePageIndex());
    }

    private void goBack() {
        if (pages.isEmpty()) {
            return;
        }
        int target = pageIndex - 1;
        if (isFullscreenAppPage(pageIndex)) {
            while (target > 0 && isFullscreenAppPage(target)) {
                target--;
            }
            if (target < 0 || isFullscreenAppPage(target)) {
                target = homePageIndex();
            }
        }
        setPageIndex(Math.max(0, target));
    }

    private boolean isSudokuPage() {
        if (pages.isEmpty()) {
            return false;
        }
        EpdConfig.Page page = pages.get(pageIndex);
        return page.layout == 20 && !page.widgets.isEmpty()
                && page.widgets.get(0).kind == EpdWidget.Kind.SUDOKU;
    }

    private boolean dispatchSudokuTouch(MotionEvent event) {
        if (sudokuPage == null) {
            return false;
        }
        float x = toSpecX(event.getX());
        float y = toSpecY(event.getY()) - SUDOKU_CONTENT_TOP;
        MotionEvent copy = MotionEvent.obtain(event.getDownTime(), event.getEventTime(),
                event.getActionMasked(), x, y, event.getMetaState());
        boolean handled = sudokuPage.dispatchTouchEvent(copy);
        copy.recycle();
        return handled;
    }

    private void cancelSudokuTouch(MotionEvent event) {
        if (sudokuPage == null) {
            return;
        }
        float x = toSpecX(event.getX());
        float y = toSpecY(event.getY()) - SUDOKU_CONTENT_TOP;
        MotionEvent cancel = MotionEvent.obtain(event.getDownTime(), event.getEventTime(),
                MotionEvent.ACTION_CANCEL, x, y, event.getMetaState());
        sudokuPage.dispatchTouchEvent(cancel);
        cancel.recycle();
    }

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
        if (interactiveFullscreen && isSudokuPage()) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                float x = toSpecX(event.getX());
                float y = toSpecY(event.getY());
                if (y >= SUDOKU_CONTENT_TOP && y < SUDOKU_CONTENT_BOTTOM) {
                    sudokuTouchActive = true;
                    sudokuSwiping = false;
                    sudokuDownX = x;
                    sudokuDownY = y;
                    return dispatchSudokuTouch(event);
                }
            } else if (sudokuTouchActive) {
                if (action == MotionEvent.ACTION_MOVE && !sudokuSwiping) {
                    float dx = toSpecX(event.getX()) - sudokuDownX;
                    float dy = toSpecY(event.getY()) - sudokuDownY;
                    if (Math.abs(dx) > 60f && Math.abs(dy) < 80f) {
                        sudokuSwiping = true;
                        cancelSudokuTouch(event);
                        if (dx < 0) {
                            if (pageIndex + 1 < pages.size()) {
                                setPageIndex(pageIndex + 1);
                            }
                        } else if (pageIndex > 0) {
                            setPageIndex(pageIndex - 1);
                        }
                        return true;
                    }
                }
                if (sudokuSwiping) {
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        sudokuSwiping = false;
                        sudokuTouchActive = false;
                    }
                    return true;
                }
                boolean handled = dispatchSudokuTouch(event);
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    sudokuTouchActive = false;
                }
                return handled;
            }
        }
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
                    if (x < 180f) {
                        if (listener != null) {
                            listener.onBack();
                        }
                        goBack();
                    } else if (x < 360f) {
                        if (listener != null) {
                            listener.onHome();
                        }
                        goHome();
                    } else {
                        toggleMirroring();
                    }
                    return true;
                }
                if (Math.abs(dx) > 60f && Math.abs(dy) < 80f) {
                    if (dx < 0) {
                        if (pageIndex + 1 < pages.size()) {
                            setPageIndex(pageIndex + 1);
                        }
                    } else if (pageIndex > 0) {
                        setPageIndex(pageIndex - 1);
                    }
                    invalidate();
                    return true;
                }
                if (Math.abs(dx) < 24f && Math.abs(dy) < 24f
                        && (slotClickListener != null || settingsClickListener != null)
                        && !pages.isEmpty()) {
                    EpdConfig.Page page = pages.get(pageIndex);
                    EpdSpec.PageSpec spec = EpdSpec.layout(page.layout);
                    for (int i = 0; i < spec.slots.size(); i++) {
                        Rect rect = spec.slots.get(i).rect;
                        if (rect.contains((int) x, (int) y)) {
                            EpdWidget widget = i < page.widgets.size()
                                    ? page.widgets.get(i) : EpdWidget.empty();
                            if (gearRect(rect).contains((int) x, (int) y)
                                    && settingsClickListener != null
                                    && widget.kind != EpdWidget.Kind.EMPTY) {
                                settingsClickListener.onSettingsClick(pageIndex, i, widget);
                            } else if (slotClickListener != null) {
                                slotClickListener.onSlotClick(pageIndex, i, widget);
                            }
                            break;
                        }
                    }
                }
                return true;
            }
            default:
                return super.onTouchEvent(event);
        }
    }
}
