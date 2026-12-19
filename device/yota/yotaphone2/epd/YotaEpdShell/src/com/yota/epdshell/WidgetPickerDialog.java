package com.yota.epdshell;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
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
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Two-column YotaHub-style widget picker: built-in EPD mini-apps and shortcuts
 * to launchable applications.
 */
public final class WidgetPickerDialog extends Dialog {
    public interface Listener {
        void onWidgetPicked(EpdWidget widget);
    }

    private static final int BG = Color.BLACK;
    private static final int TEXT = Color.WHITE;
    private static final int MUTED = 0xff9a9a9a;

    private final Listener listener;
    private final EpdWidget current;
    private final List<Choice> builtinChoices = new ArrayList<>();
    private List<Choice> appChoices;
    private GridView grid;
    private ChoiceAdapter adapter;
    private Tab builtinTab;
    private Tab appsTab;

    private static final class Choice {
        final EpdWidget widget;
        final Bitmap preview;

        Choice(EpdWidget widget, Bitmap preview) {
            this.widget = widget;
            this.preview = preview;
        }
    }

    private static final class Tab {
        final LinearLayout view;
        final TextView label;
        final View underline;

        Tab(LinearLayout view, TextView label, View underline) {
            this.view = view;
            this.label = label;
            this.underline = underline;
        }
    }

    public WidgetPickerDialog(Context context, EpdWidget current, String pageLabel,
                              String slotLabel, Listener listener) {
        super(context);
        this.current = current;
        this.listener = listener;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        buildBuiltins(context);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12));

        TextView title = new TextView(context);
        title.setText(R.string.widget_picker_title);
        title.setTextColor(TEXT);
        title.setTextSize(24);
        title.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        root.addView(title);

        TextView subtitle = new TextView(context);
        subtitle.setText(context.getString(R.string.widget_picker_subtitle,
                pageLabel, slotLabel));
        subtitle.setTextColor(MUTED);
        subtitle.setTextSize(13);
        subtitle.setPadding(0, dp(context, 2), 0, dp(context, 10));
        root.addView(subtitle);

        LinearLayout tabRow = new LinearLayout(context);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        builtinTab = createTab(context, context.getString(R.string.widget_picker_builtin_tab));
        appsTab = createTab(context, context.getString(R.string.widget_picker_apps_tab));
        tabRow.addView(builtinTab.view, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabRow.addView(appsTab.view, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(tabRow);

        grid = new GridView(context);
        grid.setNumColumns(2);
        grid.setHorizontalSpacing(dp(context, 8));
        grid.setVerticalSpacing(dp(context, 8));
        grid.setPadding(0, dp(context, 8), 0, dp(context, 8));
        grid.setClipToPadding(false);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setVerticalScrollBarEnabled(false);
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

        builtinTab.view.setOnClickListener(v -> showTab(false));
        appsTab.view.setOnClickListener(v -> showTab(true));
        showTab(false);
    }

    private void buildBuiltins(Context context) {
        EpdWidget[] widgets = new EpdWidget[]{
                EpdWidget.builtin(EpdWidget.Kind.CLOCK),
                EpdWidget.builtin(EpdWidget.Kind.WEATHER),
                EpdWidget.builtin(EpdWidget.Kind.NEWS),
                EpdWidget.builtin(EpdWidget.Kind.SMS),
                EpdWidget.builtin(EpdWidget.Kind.CALLS),
                EpdWidget.empty()
        };
        for (EpdWidget widget : widgets) {
            builtinChoices.add(new Choice(widget,
                    WidgetPreviewFactory.builtinPreview(context, widget)));
        }
    }

    private Tab createTab(Context context, String text) {
        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setGravity(Gravity.CENTER);
        container.setPadding(0, dp(context, 8), 0, 0);

        TextView label = new TextView(context);
        label.setText(text);
        label.setTextSize(15);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setGravity(Gravity.CENTER);
        container.addView(label);

        View underline = new View(context);
        underline.setBackgroundColor(TEXT);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 2));
        lp.topMargin = dp(context, 6);
        container.addView(underline, lp);
        return new Tab(container, label, underline);
    }

    private void showTab(boolean apps) {
        if (apps && appChoices == null) {
            appChoices = loadApps();
        }
        adapter = new ChoiceAdapter(getContext(), apps ? appChoices : builtinChoices);
        grid.setAdapter(adapter);
        styleTab(builtinTab, !apps);
        styleTab(appsTab, apps);
    }

    private void styleTab(Tab tab, boolean selected) {
        tab.label.setTextColor(selected ? TEXT : MUTED);
        tab.underline.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
    }

    private List<Choice> loadApps() {
        Context context = getContext();
        PackageManager pm = context.getPackageManager();
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolved = pm.queryIntentActivities(intent, 0);
        Set<String> seen = new HashSet<>();
        List<Choice> result = new ArrayList<>();
        String ownPackage = context.getPackageName();
        for (ResolveInfo info : resolved) {
            if (info.activityInfo == null || info.activityInfo.packageName == null) {
                continue;
            }
            String pkg = info.activityInfo.packageName;
            if (ownPackage.equals(pkg) || seen.contains(pkg)) {
                continue;
            }
            seen.add(pkg);
            CharSequence label = info.activityInfo.applicationInfo.loadLabel(pm);
            String title = label == null ? pkg : label.toString();
            EpdWidget widget = EpdWidget.app(pkg, info.activityInfo.name, title);
            result.add(new Choice(widget, WidgetPreviewFactory.appIcon(context, widget, 128)));
        }
        Collections.sort(result, new Comparator<Choice>() {
            @Override
            public int compare(Choice a, Choice b) {
                String left = a.widget.displayName(context);
                String right = b.widget.displayName(context);
                return left.compareToIgnoreCase(right);
            }
        });
        return result;
    }

    private int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private final class ChoiceAdapter extends BaseAdapter {
        private final Context context;
        private final List<Choice> choices;

        ChoiceAdapter(Context context, List<Choice> choices) {
            this.context = context;
            this.choices = choices;
        }

        @Override
        public int getCount() {
            return choices == null ? 0 : choices.size();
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
            if (choice.preview != null) {
                preview.setImageBitmap(choice.preview);
                preview.setBackgroundColor(Color.BLACK);
            }
            item.addView(preview, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 78)));

            TextView title = new TextView(context);
            title.setText(choice.widget.displayName(context));
            title.setTextColor(TEXT);
            title.setTextSize(12);
            title.setGravity(Gravity.CENTER);
            title.setSingleLine(true);
            title.setPadding(dp(context, 2), dp(context, 4), dp(context, 2), dp(context, 2));
            item.addView(title, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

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
