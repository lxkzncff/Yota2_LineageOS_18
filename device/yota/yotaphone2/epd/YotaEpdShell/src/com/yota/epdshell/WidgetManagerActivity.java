package com.yota.epdshell;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Front-screen widget manager for the always-on EPD shell. It previews the
 * real EpdShellView geometry and lets the user choose a widget for each slot
 * on each EPD page.
 */
public final class WidgetManagerActivity extends Activity {
    private EpdConfig config;
    private EpdShellView preview;
    private TextView pageLabel;
    private TextView prevPage;
    private TextView nextPage;
    private LinearLayout slotList;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        config = EpdConfig.load(this);
        buildUi();
        preview.setConfig(config);
        preview.setPageIndex(0);
        updatePageUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (config != null && preview != null) {
            EpdConfig latest = EpdConfig.load(this);
            if (!latest.toJson().equals(config.toJson())) {
                config = latest;
                preview.setConfig(config);
            }
            updatePageUi();
        }
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.BLACK);
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setPadding(dp(16), dp(18), dp(16), dp(24));

        TextView title = new TextView(this);
        title.setText(R.string.widget_manager_title);
        title.setTextColor(Color.WHITE);
        title.setTextSize(28);
        title.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText(R.string.widget_manager_subtitle);
        subtitle.setTextColor(0xff9a9a9a);
        subtitle.setTextSize(13);
        subtitle.setPadding(0, dp(4), 0, dp(14));
        root.addView(subtitle);

        FrameLayout previewFrame = new FrameLayout(this);
        GradientDrawable frameBackground = new GradientDrawable();
        frameBackground.setColor(Color.BLACK);
        frameBackground.setStroke(dp(1), 0xff444444);
        previewFrame.setBackground(frameBackground);
        preview = new EpdShellView(this);
        preview.setPageChangeListener(this::onPreviewPageChanged);
        preview.setSlotClickListener((pageIndex, slotIndex, widget) ->
                openPicker(slotIndex));
        preview.setSettingsClickListener((pageIndex, slotIndex, widget) ->
                openSettings(pageIndex, slotIndex));
        previewFrame.addView(preview, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int previewWidth = Math.min(dp(260), screenWidth - dp(32));
        int previewHeight = previewWidth * EpdSpec.HEIGHT / EpdSpec.WIDTH;
        LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(
                previewWidth, previewHeight);
        previewParams.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(previewFrame, previewParams);

        LinearLayout pageRow = new LinearLayout(this);
        pageRow.setOrientation(LinearLayout.HORIZONTAL);
        pageRow.setGravity(Gravity.CENTER_VERTICAL);
        pageRow.setPadding(0, dp(10), 0, dp(8));

        prevPage = makeArrow("‹");
        prevPage.setOnClickListener(v -> preview.setPageIndex(preview.getPageIndex() - 1));
        pageRow.addView(prevPage, new LinearLayout.LayoutParams(
                dp(48), ViewGroup.LayoutParams.WRAP_CONTENT));

        pageLabel = new TextView(this);
        pageLabel.setTextColor(Color.WHITE);
        pageLabel.setTextSize(16);
        pageLabel.setGravity(Gravity.CENTER);
        pageRow.addView(pageLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        nextPage = makeArrow("›");
        nextPage.setOnClickListener(v -> preview.setPageIndex(preview.getPageIndex() + 1));
        pageRow.addView(nextPage, new LinearLayout.LayoutParams(
                dp(48), ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(pageRow);

        slotList = new LinearLayout(this);
        slotList.setOrientation(LinearLayout.VERTICAL);
        root.addView(slotList, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button reset = new Button(this);
        reset.setText(R.string.widget_manager_reset);
        reset.setAllCaps(false);
        reset.setOnClickListener(v -> confirmReset());
        root.addView(reset, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button demo = new Button(this);
        demo.setText(R.string.widget_manager_demo);
        demo.setAllCaps(false);
        demo.setOnClickListener(v -> startActivity(
                new Intent(this, MainActivity.class)));
        root.addView(demo, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout container = new FrameLayout(this);
        container.setBackgroundColor(Color.BLACK);
        container.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView add = new TextView(this);
        add.setText("+");
        add.setTextColor(Color.WHITE);
        add.setTextSize(30);
        add.setGravity(Gravity.CENTER);
        GradientDrawable addBackground = new GradientDrawable();
        addBackground.setShape(GradientDrawable.OVAL);
        addBackground.setColor(0xff3a3a3a);
        add.setBackground(addBackground);
        add.setClickable(true);
        add.setFocusable(true);
        add.setContentDescription(getString(R.string.frame_add));
        add.setOnClickListener(v -> showFrameTypeDialog());
        FrameLayout.LayoutParams addParams = new FrameLayout.LayoutParams(
                dp(56), dp(56), Gravity.END | Gravity.BOTTOM);
        // Keep the floating add button above the page arrows instead of
        // covering the right arrow.
        addParams.setMargins(0, 0, dp(18), dp(100));
        container.addView(add, addParams);
        setContentView(container);
    }

    private void showFrameTypeDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.frame_type_title)
                .setItems(new CharSequence[]{
                        getString(R.string.frame_type_fullscreen),
                        getString(R.string.frame_type_four)
                }, (dialog, which) -> addFrame(which == 0))
                .show();
    }

    private void addFrame(boolean fullscreen) {
        List<EpdWidget> widgets = new ArrayList<>();
        if (fullscreen) {
            widgets.add(EpdWidget.builtin(EpdWidget.Kind.SCREENSAVER));
            config.pages.add(new EpdConfig.Page(20, widgets));
        } else {
            for (int i = 0; i < 4; i++) {
                widgets.add(EpdWidget.empty());
            }
            config.pages.add(new EpdConfig.Page(7, widgets));
        }
        config.normalize();
        config.save(this);
        preview.setConfig(config);
        preview.setPageIndex(config.pages.size() - 1);
        updatePageUi();
    }

    private TextView makeArrow(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(Color.WHITE);
        view.setTextSize(30);
        view.setGravity(Gravity.CENTER);
        view.setClickable(true);
        view.setFocusable(true);
        view.setBackgroundColor(Color.TRANSPARENT);
        return view;
    }

    private void onPreviewPageChanged(int pageIndex) {
        updatePageUi();
    }

    private void updatePageUi() {
        if (config == null || preview == null) {
            return;
        }
        int pageIndex = preview.getPageIndex();
        int pageCount = config.pages.size();
        pageLabel.setText(getString(R.string.widget_manager_page, pageIndex + 1, pageCount));
        prevPage.setAlpha(pageIndex > 0 ? 1f : 0.25f);
        nextPage.setAlpha(pageIndex + 1 < pageCount ? 1f : 0.25f);
        prevPage.setEnabled(pageIndex > 0);
        nextPage.setEnabled(pageIndex + 1 < pageCount);
        rebuildSlotList(pageIndex);
        preview.setSelectedSlot(-1);
    }

    private void rebuildSlotList(int pageIndex) {
        slotList.removeAllViews();
        EpdConfig.Page page = config.pages.get(pageIndex);
        EpdSpec.PageSpec spec = EpdSpec.layout(page.layout);
        for (int i = 0; i < spec.slots.size(); i++) {
            final int slotIndex = i;
            EpdWidget widget = i < page.widgets.size() ? page.widgets.get(i) : EpdWidget.empty();

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(4), dp(12), dp(4), dp(12));
            row.setClickable(true);
            row.setOnClickListener(v -> openPicker(slotIndex));

            LinearLayout labels = new LinearLayout(this);
            labels.setOrientation(LinearLayout.VERTICAL);
            TextView slot = new TextView(this);
            slot.setText(page.layout == 20
                    ? getString(R.string.fullscreen_app_picker_title)
                    : getString(R.string.widget_manager_slot, i + 1));
            slot.setTextColor(0xff8a8a8a);
            slot.setTextSize(11);
            labels.addView(slot);

            TextView name = new TextView(this);
            name.setText(widget.displayName(this));
            name.setTextColor(Color.WHITE);
            name.setTextSize(17);
            labels.addView(name);
            row.addView(labels, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView edit = new TextView(this);
            edit.setText("›");
            edit.setTextColor(0xff9a9a9a);
            edit.setTextSize(28);
            row.addView(edit);
            slotList.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            View divider = new View(this);
            divider.setBackgroundColor(0xff222222);
            slotList.addView(divider, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        }
    }

    private void openPicker(int slotIndex) {
        int pageIndex = preview.getPageIndex();
        EpdConfig.Page page = config.pages.get(pageIndex);
        if (slotIndex < 0 || slotIndex >= page.widgets.size()) {
            return;
        }
        if (page.layout == 20) {
            openFullscreenPicker(pageIndex, slotIndex);
            return;
        }
        preview.setSelectedSlot(slotIndex);
        EpdWidget current = page.widgets.get(slotIndex);
        String pageText = getString(R.string.widget_manager_page, pageIndex + 1,
                config.pages.size());
        String slotText = getString(R.string.widget_manager_slot, slotIndex + 1);
        WidgetPickerDialog dialog = new WidgetPickerDialog(this, current,
                pageText, slotText, widget -> {
                    page.widgets.set(slotIndex, widget);
                    config.save(this);
                    preview.setConfig(config);
                    preview.setSelectedSlot(slotIndex);
                    updatePageUi();
                    preview.setSelectedSlot(slotIndex);
                });
        dialog.show();
    }

    private void openFullscreenPicker(int pageIndex, int slotIndex) {
        EpdConfig.Page page = config.pages.get(pageIndex);
        if (slotIndex < 0 || slotIndex >= page.widgets.size()) {
            return;
        }
        preview.setSelectedSlot(slotIndex);
        String pageText = getString(R.string.widget_manager_page, pageIndex + 1,
                config.pages.size());
        FullscreenPickerDialog dialog = new FullscreenPickerDialog(this,
                page.widgets.get(slotIndex), pageText, widget -> {
                    page.widgets.set(slotIndex, widget);
                    config.save(this);
                    preview.setConfig(config);
                    preview.setSelectedSlot(slotIndex);
                    updatePageUi();
                    preview.setSelectedSlot(slotIndex);
                });
        dialog.show();
    }

    private void openSettings(int pageIndex, int slotIndex) {
        startActivity(new Intent(this, WidgetSettingsActivity.class)
                .putExtra(WidgetSettingsActivity.EXTRA_PAGE, pageIndex)
                .putExtra(WidgetSettingsActivity.EXTRA_SLOT, slotIndex));
    }

    private void confirmReset() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.widget_manager_reset_title)
                .setMessage(R.string.widget_manager_reset_message)
                .setNegativeButton(R.string.widget_manager_cancel,
                        (dialog, which) -> dialog.dismiss())
                .setPositiveButton(R.string.widget_manager_ok,
                        (dialog, which) -> {
                            config = EpdConfig.defaults();
                            config.save(this);
                            preview.setConfig(config);
                            preview.setPageIndex(0);
                            updatePageUi();
                        })
                .show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
