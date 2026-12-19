package com.yota.epdshell.sudoku;

import android.app.Activity;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;
import android.widget.GridLayout;
import android.widget.TextView;
import com.yota.epdshell.R;
/* loaded from: classes.dex */
public class NumberPanel extends GridLayout implements View.OnClickListener {
    public static final int NUMBER_PANEL_COUNT = 10;
    private Drawable mItemBackground;
    private Point[] mItemParams;
    private OnNumberClickListener mOnNumberClickListener;
    private Paint mPaint;
    private byte selectedNumber;

    /* loaded from: classes.dex */
    public interface OnNumberClickListener {
        void onNumberClick(byte b);
    }

    public NumberPanel(Context context) {
        super(context);
        init(context);
    }

    public NumberPanel(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public NumberPanel(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        init(context);
    }

    private void init(Context context) {
        this.mPaint = new Paint();
        this.mPaint.setColor(context.getResources().getColor(R.color.black));
        this.mPaint.setStrokeWidth(dp2px(context, 1.5f));
        this.mPaint.setAntiAlias(false);
        this.selectedNumber = (byte) 0;
        setWillNotDraw(false);
        this.mItemBackground = context.getResources().getDrawable(R.drawable.number_background);
    }

    public void initPanel(Context context) {
        this.mItemParams = new Point[10];
        setColumnCount(5);
        setRowCount(2);
        setAlignmentMode(0);
        Resources res = context.getResources();
        int textSize = res.getDimensionPixelSize(R.dimen.number_panel_text_size);
        Typeface numberPanelTextTypeface = Typeface.create("sans-serif-medium", 0);
        for (int i = 1; i <= 10; i++) {
            TextView item = new TextView(context);
            item.setId(i);
            item.setOnClickListener(this);
            if (i < 10) {
                item.setText(String.valueOf(i));
            } else {
                item.setText("C");
            }
            item.setTypeface(numberPanelTextTypeface);
            item.setTextSize(0, textSize);
            item.setTextColor(Color.BLACK);
            item.setGravity(17);
            item.measure(0, 0);
            this.mItemParams[i - 1] = new Point(item.getMeasuredWidth(), item.getMeasuredHeight());
            addView(item);
        }
    }

    @Override // android.widget.GridLayout, android.view.View
    protected void onMeasure(int widthSpec, int heightSpec) {
        int itemWidth = ((View.MeasureSpec.getSize(widthSpec) - getPaddingLeft()) - getPaddingRight()) / getColumnCount();
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            v.setPadding((itemWidth - this.mItemParams[i].x) / 2, (itemWidth - this.mItemParams[i].y) / 2, (itemWidth - this.mItemParams[i].x) / 2, (itemWidth - this.mItemParams[i].y) / 2);
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    @Override // android.view.View
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawLine(0.0f, getHeight() / 2, getWidth(), getHeight() / 2, this.mPaint);
        View v = findViewById(this.selectedNumber);
        if (v != null) {
            int x = v.getLeft();
            int y = v.getTop();
            int w = v.getWidth();
            int h = v.getHeight();
            this.mItemBackground.setBounds(x - 8, y - 7, x + w + 8, y + h + 7);
            this.mItemBackground.draw(canvas);
        }
    }

    public void setSelectedItem(byte item) {
        this.selectedNumber = item;
        invalidate();
    }

    public void setOnNumberClickListener(OnNumberClickListener onNumberClickListener) {
        this.mOnNumberClickListener = onNumberClickListener;
    }

    @Override // android.view.View.OnClickListener
    public void onClick(View v) {
        byte number = 0;
        if (v.getId() != 10) {
            number = (byte) v.getId();
        }
        if (this.mOnNumberClickListener != null) {
            this.mOnNumberClickListener.onNumberClick(number);
        }
    }

    private static float dp2px(Context context, float dp) {
        return context.getResources().getDisplayMetrics().density * dp;
    }
}
