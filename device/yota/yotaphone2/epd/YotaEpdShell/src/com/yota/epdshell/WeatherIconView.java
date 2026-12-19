package com.yota.epdshell;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Simple colored weather glyphs used by the full-screen weather screen. */
public final class WeatherIconView extends View {
    private WeatherCatalog.Icon icon = WeatherCatalog.Icon.CLOUDY;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public WeatherIconView(Context context) {
        super(context);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
    }

    public void setIcon(WeatherCatalog.Icon icon) {
        this.icon = icon == null ? WeatherCatalog.Icon.CLOUDY : icon;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float s = Math.min(getWidth(), getHeight());
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        switch (icon) {
            case SUN:
                drawSun(canvas, cx, cy, s * 0.27f);
                break;
            case PARTLY_CLOUDY:
                drawSun(canvas, cx + s * 0.12f, cy - s * 0.13f, s * 0.19f);
                drawCloud(canvas, cx - s * 0.02f, cy + s * 0.05f, s * 0.39f);
                break;
            case SNOW:
                drawCloud(canvas, cx, cy - s * 0.02f, s * 0.4f);
                drawSnow(canvas, cx, cy + s * 0.25f, s * 0.16f);
                break;
            case RAIN:
                drawCloud(canvas, cx, cy - s * 0.03f, s * 0.4f);
                drawRain(canvas, cx, cy + s * 0.2f, s * 0.16f);
                break;
            case WIND:
                drawCloud(canvas, cx, cy - s * 0.08f, s * 0.38f);
                drawWind(canvas, cx, cy + s * 0.18f, s * 0.32f);
                break;
            case CLOUDY:
            default:
                drawCloud(canvas, cx, cy, s * 0.42f);
                break;
        }
    }

    private void drawSun(Canvas canvas, float cx, float cy, float radius) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, radius * 0.12f));
        paint.setColor(0xffffb74d);
        for (int i = 0; i < 8; i++) {
            double angle = Math.PI * 2.0 * i / 8.0;
            float inner = radius * 1.35f;
            float outer = radius * 1.85f;
            canvas.drawLine(cx + (float) Math.cos(angle) * inner,
                    cy + (float) Math.sin(angle) * inner,
                    cx + (float) Math.cos(angle) * outer,
                    cy + (float) Math.sin(angle) * outer, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xffffc857);
        canvas.drawCircle(cx, cy, radius, paint);
    }

    private void drawCloud(Canvas canvas, float cx, float cy, float size) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xff9fb4c7);
        float r = size * 0.29f;
        canvas.drawCircle(cx + size * 0.16f, cy - size * 0.10f, r, paint);
        canvas.drawCircle(cx - size * 0.10f, cy + size * 0.02f, r * 1.05f, paint);
        canvas.drawCircle(cx + size * 0.42f, cy + size * 0.07f, r * 0.82f, paint);
        paint.setColor(0xffb9ccdb);
        canvas.drawRoundRect(new RectF(cx - size * 0.65f, cy + size * 0.02f,
                cx + size * 0.70f, cy + size * 0.42f), r * 0.8f, r * 0.8f, paint);
    }

    private void drawSnow(Canvas canvas, float cx, float cy, float size) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, size * 0.11f));
        paint.setColor(0xff64b5f6);
        for (int i = -1; i <= 1; i++) {
            float x = cx + i * size * 1.3f;
            float y = cy + (i == 0 ? 0f : size * 0.35f);
            for (int a = 0; a < 3; a++) {
                double angle = Math.PI * a / 3.0;
                canvas.drawLine(x - (float) Math.cos(angle) * size,
                        y - (float) Math.sin(angle) * size,
                        x + (float) Math.cos(angle) * size,
                        y + (float) Math.sin(angle) * size, paint);
            }
        }
    }

    private void drawRain(Canvas canvas, float cx, float cy, float size) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, size * 0.12f));
        paint.setColor(0xff64b5f6);
        for (int i = -1; i <= 1; i++) {
            float x = cx + i * size * 1.25f;
            float y = cy + (i == 0 ? 0f : size * 0.25f);
            canvas.drawLine(x + size * 0.3f, y, x - size * 0.1f, y + size * 1.1f, paint);
        }
    }

    private void drawWind(Canvas canvas, float cx, float cy, float size) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, size * 0.08f));
        paint.setColor(0xff7f9bb2);
        for (int i = -1; i <= 1; i++) {
            float y = cy + i * size * 0.45f;
            float offset = i * size * 0.25f;
            canvas.drawLine(cx - size + offset, y, cx + size * 0.7f + offset, y, paint);
            canvas.drawLine(cx + size * 0.7f + offset, y,
                    cx + size * 0.87f + offset, y - size * 0.18f, paint);
        }
    }
}
