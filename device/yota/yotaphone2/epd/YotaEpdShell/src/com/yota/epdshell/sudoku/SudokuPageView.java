package com.yota.epdshell.sudoku;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.yota.epdshell.R;

import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Headless EPD Sudoku screen. It reuses the stock game field, number panel,
 * generator and solver, but is rendered into the EPD frame instead of opening
 * an Activity on the OLED.
 */
public final class SudokuPageView extends LinearLayout {
    private final Context viewContext;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private SudokuGameView board;
    private NumberPanel panel;
    private TextView timerView;
    private TextView overlay;
    private LinearLayout headerView;
    private TextView replayView;

    private boolean generating;
    private boolean solved;
    private long startedAt;
    private final Random random = new Random();
    private int touchTarget;
    private static final int TOUCH_NONE = 0;
    private static final int TOUCH_PANEL = 1;
    private static final int TOUCH_REPLAY = 2;

    private final Runnable timerTick = new Runnable() {
        @Override
        public void run() {
            if (solved || generating || startedAt == 0) {
                return;
            }
            updateTimer();
            handler.postDelayed(this, 250L);
        }
    };

    public SudokuPageView(Context base) {
        super(densityContext(base));
        viewContext = getContext();
        setOrientation(VERTICAL);
        setBackgroundColor(Color.WHITE);
        buildUi();
        newGame();
    }

    private static Context densityContext(Context base) {
        Configuration configuration = new Configuration(base.getResources().getConfiguration());
        configuration.densityDpi = DisplayMetrics.DENSITY_DEFAULT;
        return base.createConfigurationContext(configuration);
    }

    private int dp(int value) {
        return Math.round(value * viewContext.getResources().getDisplayMetrics().density);
    }

    private void buildUi() {
        LinearLayout header = new LinearLayout(viewContext);
        headerView = header;
        header.setOrientation(HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams headerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        headerParams.topMargin = dp(10);
        addView(header, headerParams);

        timerView = new TextView(viewContext);
        timerView.setTextColor(Color.BLACK);
        timerView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        timerView.setGravity(Gravity.CENTER);
        timerView.setCompoundDrawablesWithIntrinsicBounds(0, R.drawable.icon_time, 0, 0);
        timerView.setCompoundDrawablePadding(dp(2));
        timerView.setText("0:00");
        LinearLayout.LayoutParams timerParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        timerParams.rightMargin = dp(20);
        header.addView(timerView, timerParams);

        TextView title = new TextView(viewContext);
        title.setText(R.string.widget_sudoku);
        title.setTextColor(Color.BLACK);
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 40);
        title.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        title.setGravity(Gravity.CENTER);
        title.setPadding(dp(10), 0, dp(10), 0);
        header.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView replay = new TextView(viewContext);
        replayView = replay;
        replay.setText(R.string.sudoku_replay);
        replay.setTextColor(Color.BLACK);
        replay.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        replay.setGravity(Gravity.CENTER);
        replay.setCompoundDrawablesWithIntrinsicBounds(0, R.drawable.icon_replay, 0, 0);
        replay.setCompoundDrawablePadding(dp(2));
        replay.setClickable(true);
        replay.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(android.view.View v) {
                newGame();
            }
        });
        LinearLayout.LayoutParams replayParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        replayParams.leftMargin = dp(20);
        header.addView(replay, replayParams);

        int boardSize = viewContext.getResources().getDimensionPixelSize(R.dimen.sudoku_board);
        FrameLayout boardFrame = new FrameLayout(viewContext);
        LinearLayout.LayoutParams boardParams = new LinearLayout.LayoutParams(
                boardSize, boardSize);
        boardParams.gravity = Gravity.CENTER_HORIZONTAL;
        boardParams.topMargin = dp(22);
        boardParams.bottomMargin = dp(15);
        addView(boardFrame, boardParams);

        board = new SudokuGameView(viewContext);
        board.setBackgroundResource(R.drawable.gamefield);
        board.setVisibility(INVISIBLE);
        board.setOnFieldSelectListener(new SudokuGameView.OnFieldSelectListener() {
            @Override
            public void onFieldSelected(byte value) {
                panel.setSelectedItem(value);
            }
        });
        boardFrame.addView(board, new FrameLayout.LayoutParams(boardSize, boardSize));

        overlay = new TextView(viewContext);
        overlay.setTextColor(Color.BLACK);
        overlay.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        overlay.setGravity(Gravity.CENTER);
        boardFrame.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        panel = new NumberPanel(viewContext);
        panel.initPanel(viewContext);
        LinearLayout.LayoutParams panelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        panelParams.topMargin = dp(5);
        panelParams.leftMargin = dp(18);
        panelParams.rightMargin = dp(18);
        addView(panel, panelParams);
        panel.setOnNumberClickListener(new NumberPanel.OnNumberClickListener() {
            @Override
            public void onNumberClick(byte number) {
                applyNumber(number);
            }
        });
    }

    private void applyNumber(byte number) {
        if (generating || solved) {
            return;
        }
        panel.setSelectedItem(number);
        board.setCurrentValue(number);
        if (board.isFinish()) {
            solved = true;
            handler.removeCallbacks(timerTick);
            overlay.setText(R.string.sudoku_solved);
            overlay.setVisibility(VISIBLE);
        }
    }

    private void newGame() {
        generating = false;
        solved = false;
        handler.removeCallbacks(timerTick);
        timerView.setText("0:00");
        panel.setSelectedItem((byte) 0);
        List<GameCellBean> beans = FastPuzzle.generate(Difficulty.EASY, random);
        startedAt = SystemClock.uptimeMillis();
        board.setBeans(beans);
        board.setSelectedId(-1);
        board.setVisibility(VISIBLE);
        overlay.setVisibility(GONE);
        handler.post(timerTick);
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        int action = ev.getActionMasked();
        float x = ev.getX();
        float y = ev.getY();
        if (action == android.view.MotionEvent.ACTION_DOWN) {
            if (panel != null
                    && x >= panel.getLeft() && x < panel.getRight()
                    && y >= panel.getTop() && y < panel.getBottom()) {
                touchTarget = TOUCH_PANEL;
                return true;
            }
            if (replayView != null && headerView != null) {
                float rx = headerView.getLeft() + replayView.getLeft();
                float ry = headerView.getTop() + replayView.getTop();
                if (x >= rx && x < rx + replayView.getWidth()
                        && y >= ry && y < ry + replayView.getHeight()) {
                    touchTarget = TOUCH_REPLAY;
                    return true;
                }
            }
            touchTarget = TOUCH_NONE;
        } else if (touchTarget == TOUCH_PANEL) {
            if (action == android.view.MotionEvent.ACTION_UP) {
                handlePanelTap(x, y);
            }
            if (action == android.view.MotionEvent.ACTION_UP
                    || action == android.view.MotionEvent.ACTION_CANCEL) {
                touchTarget = TOUCH_NONE;
            }
            return true;
        } else if (touchTarget == TOUCH_REPLAY) {
            if (action == android.view.MotionEvent.ACTION_UP) {
                newGame();
            }
            if (action == android.view.MotionEvent.ACTION_UP
                    || action == android.view.MotionEvent.ACTION_CANCEL) {
                touchTarget = TOUCH_NONE;
            }
            return true;
        }
        return super.dispatchTouchEvent(ev);
    }

    private void handlePanelTap(float x, float y) {
        for (int i = 0; i < panel.getChildCount(); i++) {
            android.view.View child = panel.getChildAt(i);
            float left = panel.getLeft() + child.getLeft();
            float top = panel.getTop() + child.getTop();
            if (x >= left && x < left + child.getWidth()
                    && y >= top && y < top + child.getHeight()) {
                byte number = (byte) (i + 1);
                if (number == 10) {
                    number = 0;
                }
                applyNumber(number);
                return;
            }
        }
    }

    private void updateTimer() {
        long millis = SystemClock.uptimeMillis() - startedAt;
        long totalSeconds = millis / 1000L;
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;
        timerView.setText(String.format(Locale.US, "%d:%02d", minutes, seconds));
    }


    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        handler.removeCallbacks(timerTick);
    }
}
