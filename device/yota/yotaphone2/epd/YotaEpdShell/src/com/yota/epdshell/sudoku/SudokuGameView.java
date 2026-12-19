package com.yota.epdshell.sudoku;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import com.yota.epdshell.R;
import java.util.ArrayList;
import java.util.List;
/* loaded from: classes.dex */
public class SudokuGameView extends View {
    public static int DIVIDER = 0;
    public static int DIVIDER_BOLD = 0;
    public static final int LINES = 9;
    public static int cellSize;
    private GestureDetector boardGestureDetector;
    private Drawable cellIncorrect;
    private Drawable cellPredefine;
    private Drawable cellSelected;
    private int filledCount;
    private List<GameCellBean> mBeans;
    private Paint mLabelsPaintDark;
    private Paint mLabelsPaintWhite;
    private OnFieldSelectListener mOnFieldSelectListener;
    private Rect mTextBounds;
    private int selectedId;

    /* loaded from: classes.dex */
    public interface OnFieldSelectListener {
        void onFieldSelected(byte b);
    }

    public SudokuGameView(Context context) {
        super(context);
        init(context);
    }

    public SudokuGameView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public SudokuGameView(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        init(context);
    }

    private void init(Context context) {
        DIVIDER = getResources().getDimensionPixelOffset(R.dimen.field_divider_small);
        DIVIDER_BOLD = getResources().getDimensionPixelOffset(R.dimen.field_divider_large);
        this.mBeans = new ArrayList();
        this.cellPredefine = context.getResources().getDrawable(R.drawable.cell_predefine);
        this.cellIncorrect = context.getResources().getDrawable(R.drawable.cell_incorrect);
        this.cellSelected = context.getResources().getDrawable(R.drawable.cell_selected);
        this.cellPredefine.setDither(false);
        this.cellPredefine.setFilterBitmap(false);
        this.cellIncorrect.setDither(false);
        this.cellIncorrect.setFilterBitmap(false);
        this.cellSelected.setDither(false);
        this.cellSelected.setFilterBitmap(false);
        this.mLabelsPaintWhite = new Paint();
        this.mLabelsPaintWhite.setAntiAlias(false);
        this.mLabelsPaintWhite.setStyle(Paint.Style.FILL_AND_STROKE);
        this.mLabelsPaintWhite.setTextSize(getResources().getDimensionPixelOffset(R.dimen.field_labels_size));
        this.mLabelsPaintWhite.setColor(Color.WHITE);
        this.mLabelsPaintWhite.setTypeface(Typeface.create("sans-serif", 0));
        this.mLabelsPaintDark = new Paint(this.mLabelsPaintWhite);
        this.mLabelsPaintDark.setColor(Color.BLACK);
        this.mTextBounds = new Rect();
        this.mLabelsPaintWhite.getTextBounds("8", 0, 1, this.mTextBounds);
        this.selectedId = -1;
        setBoardGestureDetector(new BoardGestureListener());
    }

    private int getCellX(int id) {
        int x_cell = id % 9;
        return DIVIDER_BOLD + (DIVIDER * x_cell) + (cellSize * x_cell);
    }

    private int getCellY(int id) {
        return DIVIDER_BOLD + (DIVIDER * (id / 9)) + (cellSize * (id / 9));
    }

    private Rect getBounds(int id) {
        return new Rect(getCellX(id), getCellY(id), getCellX(id) + cellSize, getCellY(id) + cellSize);
    }

    private Rect getSelectedBounds(int id) {
        return new Rect(getCellX(id) - 1, getCellY(id) - 1, getCellX(id) + cellSize + 1, getCellY(id) + cellSize + 1);
    }

    @Override // android.view.View
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        for (GameCellBean cell : this.mBeans) {
            if (cell.getPredefine()) {
                this.cellPredefine.setBounds(getBounds(cell.getId()));
                this.cellPredefine.draw(canvas);
            }
            if (cell.getIncorrectCount() > 0) {
                this.cellIncorrect.setBounds(getBounds(cell.getId()));
                this.cellIncorrect.draw(canvas);
            }
            if (cell.getValue() > 0) {
                canvas.drawText(String.valueOf((int) cell.getValue()), getCellX(cell.getId()) + ((cellSize - this.mTextBounds.width()) / 2), getCellY(cell.getId()) + ((cellSize + this.mTextBounds.height()) / 2), cell.isIncorrect() ? this.mLabelsPaintWhite : this.mLabelsPaintDark);
            }
        }
        if (this.selectedId >= 0) {
            this.cellSelected.setBounds(getSelectedBounds(this.selectedId));
            this.cellSelected.draw(canvas);
        }
    }

    public void setBeans(List<GameCellBean> matrix) {
        this.filledCount = 0;
        this.mBeans = matrix;
        for (GameCellBean bean : matrix) {
            if (bean.getValue() > 0) {
                this.filledCount++;
            }
        }
        invalidate();
    }

    public void setCurrentValue(byte value) {
        if (this.selectedId >= 0) {
            GameCellBean cell = this.mBeans.get(this.selectedId);
            uncheckIncorrects(this.selectedId, cell.getValue());
            cell.setValue(value);
            checkIncorrects(this.selectedId, value);
            if (this.mOnFieldSelectListener != null) {
                this.mOnFieldSelectListener.onFieldSelected(value);
            }
            invalidate();
        }
    }

    private void uncheckIncorrects(int id, byte value) {
        int x = id / 9;
        int y = id % 9;
        if (value == 0) {
            this.filledCount++;
        }
        for (int i = 0; i < 9; i++) {
            if (i != y && getCell(x, i).getValue() == value && value > 0) {
                getCell(x, i).removeIncorrect();
                getCell(x, y).removeIncorrect();
            }
            if (i != x && getCell(i, y).getValue() == value && value > 0) {
                getCell(i, y).removeIncorrect();
                getCell(x, y).removeIncorrect();
            }
            if (((i % 3) + ((x / 3) * 3) != x || (i / 3) + ((y / 3) * 3) != y) && getCell((i % 3) + ((x / 3) * 3), (i / 3) + ((y / 3) * 3)).getValue() == value && value > 0) {
                getCell((i % 3) + ((x / 3) * 3), (i / 3) + ((y / 3) * 3)).removeIncorrect();
                getCell(x, y).removeIncorrect();
            }
        }
    }

    private void checkIncorrects(int id, byte value) {
        int x = id / 9;
        int y = id % 9;
        if (value == 0) {
            this.filledCount--;
        }
        for (int i = 0; i < 9; i++) {
            if (i != y && getCell(x, i).getValue() == value && value > 0) {
                getCell(x, i).addIncorrect();
                getCell(x, y).addIncorrect();
            }
            if (i != x && getCell(i, y).getValue() == value && value > 0) {
                getCell(i, y).addIncorrect();
                getCell(x, y).addIncorrect();
            }
            if (((i % 3) + ((x / 3) * 3) != x || (i / 3) + ((y / 3) * 3) != y) && getCell((i % 3) + ((x / 3) * 3), (i / 3) + ((y / 3) * 3)).getValue() == value && value > 0) {
                getCell((i % 3) + ((x / 3) * 3), (i / 3) + ((y / 3) * 3)).addIncorrect();
                getCell(x, y).addIncorrect();
            }
        }
    }

    public boolean isFinish() {
        if (this.filledCount == 81) {
            for (int i = 0; i < 9; i++) {
                for (int j = 0; j < 9; j++) {
                    if (getCell(i, j).isIncorrect()) {
                        return false;
                    }
                }
            }
            return true;
        }
        return false;
    }

    private GameCellBean getCell(int x, int y) {
        return this.mBeans.get((x * 9) + y);
    }

    @Override // android.view.View
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int minSize;
        if (getBackground() != null && getBackground().getBounds() != null) {
            minSize = Math.min(getBackground().getIntrinsicWidth(), getBackground().getIntrinsicHeight());
            super.onMeasure(View.MeasureSpec.makeMeasureSpec(minSize, 0), View.MeasureSpec.makeMeasureSpec(minSize, 0));
        } else {
            int minSpec = Math.min(widthMeasureSpec, heightMeasureSpec);
            super.onMeasure(minSpec, minSpec);
            minSize = View.MeasureSpec.getSize(minSpec);
        }
        cellSize = (int) (((minSize - (DIVIDER_BOLD * 2)) - (DIVIDER * 8)) / 9.0d);
    }

    public int getSelectedId() {
        return this.selectedId;
    }

    public void setSelectedId(int cellId) {
        if (cellId < 0 || this.mBeans.get(cellId) == null || !this.mBeans.get(cellId).getPredefine()) {
            this.selectedId = cellId;
            if (this.mOnFieldSelectListener != null && cellId >= 0) {
                this.mOnFieldSelectListener.onFieldSelected(this.mBeans.get(cellId).getValue());
            }
            invalidate();
        }
    }

    public ArrayList<GameCellBean> getBeans() {
        ArrayList<GameCellBean> result = new ArrayList<>();
        result.addAll(this.mBeans);
        return result;
    }

    @Override // android.view.View
    @SuppressLint({"ClickableViewAccessibility"})
    public boolean onTouchEvent(MotionEvent event) {
        if (this.boardGestureDetector != null) {
            this.boardGestureDetector.onTouchEvent(event);
            return true;
        }
        return true;
    }

    private void setBoardGestureDetector(GestureDetector.SimpleOnGestureListener boardGestureListener) {
        if (boardGestureListener != null) {
            this.boardGestureDetector = new GestureDetector(getContext(), boardGestureListener);
        } else {
            this.boardGestureDetector = null;
        }
    }

    public void setOnFieldSelectListener(OnFieldSelectListener onFieldSelectListener) {
        this.mOnFieldSelectListener = onFieldSelectListener;
    }

    /* JADX INFO: Access modifiers changed from: private */
    /* loaded from: classes.dex */
    public class BoardGestureListener extends GestureDetector.SimpleOnGestureListener {
        private BoardGestureListener() {
        }

        @Override // android.view.GestureDetector.SimpleOnGestureListener, android.view.GestureDetector.OnGestureListener
        public boolean onDown(MotionEvent e) {
            
            int x = (int) Math.floor((e.getX() * 9.0f) / SudokuGameView.this.getWidth());
            int y = (int) Math.floor((e.getY() * 9.0f) / SudokuGameView.this.getHeight());
            SudokuGameView.this.setSelectedId((y * 9) + x);
            
            return true;
        }
    }
}
