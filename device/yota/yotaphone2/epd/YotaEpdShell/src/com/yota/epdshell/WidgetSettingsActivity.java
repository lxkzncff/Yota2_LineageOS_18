package com.yota.epdshell;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Front-screen settings for one EPD widget slot. Opened from the gear icon on
 * the EPD or from the manager preview.
 */
public final class WidgetSettingsActivity extends Activity {
    private static final int REQUEST_ADD_IMAGES = 1001;
    public static final String EXTRA_PAGE = "page";
    public static final String EXTRA_SLOT = "slot";

    private EpdConfig config;
    private int pageIndex;
    private int slotIndex;
    private EpdWidget widget;
    private final List<RadioButton> clockButtons = new ArrayList<>();
    private final List<RadioButton> newsSourceButtons = new ArrayList<>();
    private Switch showDate;
    private Switch showAlarm;
    private Switch showSource;
    private Switch showSender;
    private Switch showName;
    private AutoCompleteTextView cityEdit;
    private TextView screensaverCount;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        pageIndex = getIntent().getIntExtra(EXTRA_PAGE, -1);
        slotIndex = getIntent().getIntExtra(EXTRA_SLOT, -1);
        config = EpdConfig.load(this);
        if (pageIndex < 0 || pageIndex >= config.pages.size()) {
            finish();
            return;
        }
        EpdConfig.Page page = config.pages.get(pageIndex);
        if (slotIndex < 0 || slotIndex >= page.widgets.size()) {
            finish();
            return;
        }
        widget = page.widgets.get(slotIndex);
        buildUi();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.BLACK);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setPadding(dp(18), dp(18), dp(18), dp(24));

        TextView title = new TextView(this);
        title.setText(R.string.widget_settings_title);
        title.setTextColor(Color.WHITE);
        title.setTextSize(27);
        title.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        root.addView(title);

        TextView subtitle = new TextView(this);
        String pageText = getString(R.string.widget_manager_page, pageIndex + 1,
                config.pages.size());
        String slotText = getString(R.string.widget_manager_slot, slotIndex + 1);
        subtitle.setText(widget.displayName(this) + " · " + pageText + " · " + slotText);
        subtitle.setTextColor(0xff9a9a9a);
        subtitle.setTextSize(13);
        subtitle.setPadding(0, dp(4), 0, dp(16));
        root.addView(subtitle);

        switch (widget.kind) {
            case CLOCK:
                buildClockSettings(root);
                break;
            case WEATHER:
                buildWeatherSettings(root);
                break;
            case NEWS:
                buildNewsSettings(root);
                break;
            case SMS:
                buildSmsSettings(root);
                break;
            case CALLS:
                buildCallsSettings(root);
                break;
            case APP:
                buildAppSettings(root);
                break;
            case SCREENSAVER:
                buildScreensaverSettings(root);
                break;
            case SUDOKU:
                buildSudokuSettings(root);
                break;
            case CHESS:
                buildDevelopmentSettings(root, R.string.widget_chess);
                break;
            case BOOK:
                buildDevelopmentSettings(root, R.string.widget_book);
                break;
            case EMPTY:
            default:
                TextView empty = new TextView(this);
                empty.setText(R.string.widget_empty_desc);
                empty.setTextColor(0xff9a9a9a);
                empty.setTextSize(15);
                root.addView(empty);
                break;
        }

        if (widget.kind != EpdWidget.Kind.APP && widget.kind != EpdWidget.Kind.EMPTY
                && !widget.isFullscreenApp()) {
            LinearLayout buttons = new LinearLayout(this);
            buttons.setOrientation(LinearLayout.HORIZONTAL);
            buttons.setPadding(0, dp(18), 0, 0);
            Button save = new Button(this);
            save.setText(R.string.widget_settings_save);
            save.setAllCaps(false);
            save.setOnClickListener(v -> saveAndFinish());
            buttons.addView(save, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Button cancel = new Button(this);
            cancel.setText(R.string.widget_settings_cancel);
            cancel.setAllCaps(false);
            cancel.setOnClickListener(v -> finish());
            buttons.addView(cancel, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            root.addView(buttons);
        } else {
            Button done = new Button(this);
            done.setText(R.string.widget_settings_done);
            done.setAllCaps(false);
            done.setOnClickListener(v -> finish());
            root.addView(done, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);
    }

    private void buildClockSettings(LinearLayout root) {
        addSection(root, getString(R.string.clock_style_label));
        RadioGroup group = new RadioGroup(this);
        group.setOrientation(RadioGroup.VERTICAL);
        String style = widget.option("style", "digital");
        addRadio(group, clockButtons, "digital", R.string.clock_style_digital,
                "digital".equals(style));
        addRadio(group, clockButtons, "analog", R.string.clock_style_analog,
                "analog".equals(style));
        root.addView(group);
        showDate = addSwitch(root, R.string.clock_show_date,
                widget.boolOption("show_date", true));
        showAlarm = addSwitch(root, R.string.clock_show_alarm,
                widget.boolOption("show_alarm", true));
    }

    private void buildWeatherSettings(LinearLayout root) {
        addSection(root, getString(R.string.weather_city_label));
        cityEdit = new AutoCompleteTextView(this);
        cityEdit.setHint(R.string.weather_city_hint);
        cityEdit.setText(widget.option("city", "Москва"));
        cityEdit.setSingleLine(true);
        cityEdit.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        cityEdit.setTextColor(Color.WHITE);
        cityEdit.setHintTextColor(0xff777777);
        cityEdit.setTextSize(18);
        cityEdit.setThreshold(1);
        cityEdit.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_dropdown_item_1line,
                WeatherCatalog.cityNames()));
        root.addView(cityEdit, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView help = new TextView(this);
        help.setText(R.string.weather_city_help);
        help.setTextColor(0xff777777);
        help.setTextSize(12);
        help.setPadding(0, dp(10), 0, 0);
        root.addView(help);
        cityEdit.requestFocus();
        getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
    }

    private void buildNewsSettings(LinearLayout root) {
        addSection(root, getString(R.string.news_source_label));
        RadioGroup group = new RadioGroup(this);
        group.setOrientation(RadioGroup.VERTICAL);
        String selected = widget.option("source", "Lenta.ru");
        for (String source : NewsCatalog.names()) {
            addRadio(group, newsSourceButtons, source, source, source.equals(selected));
        }
        root.addView(group);
        showSource = addSwitch(root, R.string.news_show_source,
                widget.boolOption("show_source", true));
    }

    private void buildSmsSettings(LinearLayout root) {
        showSender = addSwitch(root, R.string.sms_show_sender,
                widget.boolOption("show_sender", true));
    }

    private void buildCallsSettings(LinearLayout root) {
        showName = addSwitch(root, R.string.calls_show_name,
                widget.boolOption("show_name", true));
    }

    private void buildAppSettings(LinearLayout root) {
        addSection(root, getString(R.string.app_settings_label));
        TextView name = new TextView(this);
        name.setText(widget.displayName(this));
        name.setTextColor(Color.WHITE);
        name.setTextSize(20);
        root.addView(name);
        TextView pkg = new TextView(this);
        pkg.setText(widget.packageName);
        pkg.setTextColor(0xff9a9a9a);
        pkg.setTextSize(13);
        pkg.setPadding(0, dp(4), 0, dp(14));
        root.addView(pkg);

        Button open = new Button(this);
        open.setText(R.string.app_settings_open);
        open.setAllCaps(false);
        open.setOnClickListener(v -> {
            WidgetLauncher.open(this, widget);
            finish();
        });
        root.addView(open, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button system = new Button(this);
        system.setText(R.string.app_settings_system);
        system.setAllCaps(false);
        system.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + widget.packageName)));
            } catch (Exception ignored) {
            }
        });
        root.addView(system, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void buildScreensaverSettings(LinearLayout root) {
        addSection(root, getString(R.string.widget_screensaver));
        TextView info = new TextView(this);
        info.setText(R.string.widget_screensaver_desc);
        info.setTextColor(0xffcccccc);
        info.setTextSize(15);
        root.addView(info);
        java.io.File folder = ScreensaverCatalog.userFolder(this);
        TextView path = new TextView(this);
        path.setText(folder == null ? "" : folder.getAbsolutePath());
        path.setTextColor(0xff777777);
        path.setTextSize(12);
        path.setPadding(0, dp(12), 0, dp(4));
        root.addView(path);
        TextView count = new TextView(this);
        count.setText(getString(R.string.screensaver_count,
                ScreensaverCatalog.count(this)));
        count.setTextColor(0xff777777);
        count.setTextSize(12);
        root.addView(count);
        screensaverCount = count;

        Button add = new Button(this);
        add.setText(R.string.screensaver_add_images);
        add.setAllCaps(false);
        add.setOnClickListener(v -> pickScreensaverImages());
        root.addView(add, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void pickScreensaverImages() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(intent, REQUEST_ADD_IMAGES);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_ADD_IMAGES || resultCode != RESULT_OK || data == null) {
            return;
        }
        List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                uris.add(data.getClipData().getItemAt(i).getUri());
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        File folder = ScreensaverCatalog.userFolder(this);
        if (folder == null) {
            return;
        }
        if (!folder.exists()) {
            folder.mkdirs();
        }
        int added = 0;
        for (int i = 0; i < uris.size(); i++) {
            Uri uri = uris.get(i);
            String name = displayName(uri);
            if (name == null || name.length() == 0) {
                name = "image";
            }
            name = name.replaceAll("[^A-Za-z0-9._-]", "_");
            if (!name.toLowerCase().endsWith(".png")
                    && !name.toLowerCase().endsWith(".jpg")
                    && !name.toLowerCase().endsWith(".jpeg")
                    && !name.toLowerCase().endsWith(".webp")) {
                name = name + ".png";
            }
            File target = new File(folder, System.currentTimeMillis() + "_" + i + "_" + name);
            try (InputStream in = getContentResolver().openInputStream(uri);
                 OutputStream out = new FileOutputStream(target)) {
                if (in == null) {
                    continue;
                }
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) > 0) {
                    out.write(buffer, 0, read);
                }
                added++;
            } catch (Exception ignored) {
            }
        }
        if (screensaverCount != null) {
            screensaverCount.setText(getString(R.string.screensaver_count,
                    ScreensaverCatalog.count(this)));
        }
        Toast.makeText(this, "Добавлено изображений: " + added, Toast.LENGTH_SHORT).show();
    }

    private String displayName(Uri uri) {
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME},
                    null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getString(0);
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return null;
    }

    private void buildDevelopmentSettings(LinearLayout root, int titleRes) {
        addSection(root, getString(titleRes));
        TextView info = new TextView(this);
        info.setText(R.string.widget_in_development);
        info.setTextColor(0xffcccccc);
        info.setTextSize(15);
        root.addView(info);
    }

    private void buildSudokuSettings(LinearLayout root) {
        addSection(root, getString(R.string.widget_sudoku));
        TextView info = new TextView(this);
        info.setText(R.string.widget_sudoku_ready);
        info.setTextColor(0xffcccccc);
        info.setTextSize(15);
        root.addView(info);
    }

    private void addSection(LinearLayout root, String title) {
        TextView label = new TextView(this);
        label.setText(title);
        label.setTextColor(0xff9a9a9a);
        label.setTextSize(13);
        label.setPadding(0, dp(10), 0, dp(6));
        root.addView(label);
    }

    private void addRadio(RadioGroup group, List<RadioButton> target,
                          String value, String label, boolean checked) {
        RadioButton button = new RadioButton(this);
        button.setText(label);
        button.setTextColor(Color.WHITE);
        button.setTextSize(17);
        button.setTag(value);
        button.setPadding(dp(4), dp(7), dp(4), dp(7));
        button.setChecked(checked);
        group.addView(button);
        target.add(button);
    }

    private void addRadio(RadioGroup group, List<RadioButton> target,
                          String value, int labelRes, boolean checked) {
        addRadio(group, target, value, getString(labelRes), checked);
    }

    private Switch addSwitch(LinearLayout root, int labelRes, boolean checked) {
        Switch view = new Switch(this);
        view.setText(labelRes);
        view.setTextColor(Color.WHITE);
        view.setTextSize(17);
        view.setChecked(checked);
        view.setPadding(0, dp(8), 0, dp(8));
        root.addView(view);
        return view;
    }

    private void saveAndFinish() {
        EpdWidget updated = widget;
        switch (widget.kind) {
            case CLOCK:
                String style = "digital";
                for (RadioButton button : clockButtons) {
                    if (button.isChecked()) {
                        style = String.valueOf(button.getTag());
                    }
                }
                updated = updated.withOption("style", style)
                        .withOption("show_date", showDate.isChecked() ? "true" : "false")
                        .withOption("show_alarm", showAlarm.isChecked() ? "true" : "false");
                break;
            case WEATHER:
                String city = cityEdit == null ? "" : cityEdit.getText().toString().trim();
                if (city.length() == 0) {
                    city = "Москва";
                }
                updated = updated.withOption("city", city);
                break;
            case NEWS:
                String source = "Lenta.ru";
                for (RadioButton button : newsSourceButtons) {
                    if (button.isChecked()) {
                        source = String.valueOf(button.getTag());
                    }
                }
                updated = updated.withOption("source", source)
                        .withOption("show_source",
                                showSource.isChecked() ? "true" : "false");
                break;
            case SMS:
                updated = updated.withOption("show_sender",
                        showSender.isChecked() ? "true" : "false");
                break;
            case CALLS:
                updated = updated.withOption("show_name",
                        showName.isChecked() ? "true" : "false");
                break;
            default:
                break;
        }
        config.pages.get(pageIndex).widgets.set(slotIndex, updated);
        config.save(this);
        setResult(RESULT_OK);
        finish();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
