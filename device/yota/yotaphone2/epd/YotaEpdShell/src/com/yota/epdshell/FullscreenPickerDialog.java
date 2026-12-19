package com.yota.epdshell;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Chooser for a full-screen EPD frame (screensaver, Sudoku, chess, reader). */
public final class FullscreenPickerDialog extends Dialog {
    public interface Listener {
        void onWidgetPicked(EpdWidget widget);
    }

    private static final int BG = Color.BLACK;
    private static final int TEXT = Color.WHITE;
    private static final int MUTED = 0xff9a9a9a;

    private static final class Choice {
        final EpdWidget widget;
        final int previewRes;

        Choice(EpdWidget widget, int previewRes) {
            this.widget = widget;
            this.previewRes = previewRes;
        }
    }

    private final Listener listener;
    private final EpdWidget current;
    private final List<Choice> choices = new ArrayList<>();

    public FullscreenPickerDialog(Context context, EpdWidget current,
                                  String pageLabel, Listener listener) {
        super(context);
        this.current = current;
        this.listener = listener;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        choices.add(new Choice(EpdWidget.builtin(EpdWidget.Kind.SCREENSAVER),
                R.drawable.epd_saver_01));
        choices.add(new Choice(EpdWidget.builtin(EpdWidget.Kind.SUDOKU),
                R.drawable.ic_app_sudoku));
        choices.add(new Choice(EpdWidget.builtin(EpdWidget.Kind.CHESS),
                R.drawable.ic_app_chess));
        choices.add(new Choice(EpdWidget.builtin(EpdWidget.Kind.BOOK),
                R.drawable.ic_app_book));

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12));

        TextView title = new TextView(context);
        title.setText(R.string.fullscreen_app_picker_title);
        title.setTextColor(TEXT);
        title.setTextSize(24);
        title.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        root.addView(title);

        TextView subtitle = new TextView(context);
        subtitle.setText(context.getString(R.string.fullscreen_app_picker_subtitle,
                pageLabel));
        subtitle.setTextColor(MUTED);
        subtitle.setTextSize(13);
        subtitle.setPadding(0, dp(context, 2), 0, dp(context, 10));
        root.addView(subtitle);

        GridView grid = new GridView(context);
        grid.setNumColumns(2);
        grid.setHorizontalSpacing(dp(context, 8));
        grid.setVerticalSpacing(dp(context, 8));
        grid.setPadding(0, dp(context, 8), 0, dp(context, 8));
        grid.setClipToPadding(false);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setVerticalScrollBarEnabled(false);
        grid.setAdapter(new ChoiceAdapter(context));
        root.addView(grid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        Button cancel = new Button(context);
        cancel.setText(R.string.widget_picker_cancel);
        cancel.setAllCaps(false);
        cancel.setOnClickListener(v -> dismiss());
        root.addView(cancel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        Window window = getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            window.setBackgroundDrawable(new ColorDrawable(BG));
        }
    }

    private int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private final class ChoiceAdapter extends BaseAdapter {
        private final Context context;

        ChoiceAdapter(Context context) {
            this.context = context;
        }

        @Override
        public int getCount() {
            return choices.size();
        }

        @Override
        public Object getItem(int position) {
            return choices.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Choice choice = choices.get(position);
            boolean selected = current != null && current.key().equals(choice.widget.key());
            LinearLayout item = new LinearLayout(context);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setPadding(dp(context, 6), dp(context, 6), dp(context, 6), dp(context, 6));
            GradientDrawable background = new GradientDrawable();
            background.setColor(BG);
            background.setStroke(dp(context, selected ? 2 : 1),
                    selected ? TEXT : 0xff333333);
            background.setCornerRadius(dp(context, 2));
            item.setBackground(background);

            ImageView preview = new ImageView(context);
            preview.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            preview.setPadding(dp(context, 6), dp(context, 4), dp(context, 6), dp(context, 4));
            preview.setImageResource(choice.previewRes);
            preview.setBackgroundColor(Color.BLACK);
            item.addView(preview, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 140)));

            TextView title = new TextView(context);
            title.setText(choice.widget.displayName(context));
            title.setTextColor(TEXT);
            title.setTextSize(13);
            title.setGravity(Gravity.CENTER);
            title.setSingleLine(true);
            title.setPadding(dp(context, 2), dp(context, 4), dp(context, 2), dp(context, 2));
            item.addView(title);

            item.setOnClickListener(v -> {
                if (listener != null) {
                    listener.onWidgetPicked(choice.widget);
                }
                dismiss();
            });
            return item;
        }
    }
}
