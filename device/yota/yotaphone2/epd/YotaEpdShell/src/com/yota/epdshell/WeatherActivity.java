package com.yota.epdshell;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Full-screen weather screen opened by tapping the weather EPD widget. */
public final class WeatherActivity extends Activity {
    public static final String EXTRA_CITY = "city";

    private WeatherCatalog.CityWeather weather;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        String city = getIntent().getStringExtra(EXTRA_CITY);
        if (city == null || city.trim().length() == 0) {
            city = "Москва";
        }
        weather = WeatherCatalog.findCity(city);
        if (weather == null) {
            buildUnknownUi(city.trim());
        } else {
            buildUi();
        }
    }

    private void buildUnknownUi(String city) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);
        root.setPadding(dp(24), dp(24), dp(24), dp(24));

        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextColor(Color.BLACK);
        back.setTextSize(34);
        back.setOnClickListener(v -> finish());
        root.addView(back);

        TextView title = new TextView(this);
        title.setText(city);
        title.setTextColor(Color.BLACK);
        title.setTextSize(28);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setPadding(0, dp(16), 0, dp(8));
        root.addView(title);

        TextView message = new TextView(this);
        message.setText(R.string.weather_no_data);
        message.setTextColor(0xff555555);
        message.setTextSize(16);
        root.addView(message);
        setContentView(root);
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.WHITE);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(10), dp(6), dp(10), dp(4));

        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextColor(Color.BLACK);
        back.setTextSize(34);
        back.setGravity(Gravity.CENTER);
        back.setPadding(dp(6), 0, dp(6), 0);
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(44),
                ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView city = new TextView(this);
        city.setText(weather.city);
        city.setTextColor(Color.BLACK);
        city.setTextSize(25);
        city.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        city.setGravity(Gravity.CENTER);
        header.addView(city, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        View spacer = new View(this);
        header.addView(spacer, new LinearLayout.LayoutParams(dp(44),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(header);

        ImageView hero = new ImageView(this);
        hero.setImageResource(R.drawable.weather_hero);
        hero.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(hero, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(210)));

        LinearLayout current = new LinearLayout(this);
        current.setOrientation(LinearLayout.HORIZONTAL);
        current.setGravity(Gravity.CENTER_VERTICAL);
        current.setPadding(dp(20), dp(12), dp(20), dp(8));

        WeatherIconView icon = new WeatherIconView(this);
        icon.setIcon(weather.icon);
        current.addView(icon, new LinearLayout.LayoutParams(dp(104), dp(104)));

        LinearLayout tempColumn = new LinearLayout(this);
        tempColumn.setOrientation(LinearLayout.VERTICAL);
        tempColumn.setPadding(dp(12), 0, 0, 0);
        TextView temp = new TextView(this);
        temp.setText(weather.tempText());
        temp.setTextColor(Color.BLACK);
        temp.setTextSize(55);
        temp.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        tempColumn.addView(temp);
        TextView condition = new TextView(this);
        condition.setText(weather.condition);
        condition.setTextColor(Color.BLACK);
        condition.setTextSize(18);
        condition.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tempColumn.addView(condition);
        current.addView(tempColumn, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        TextView highLow = new TextView(this);
        highLow.setText(weather.rangeText());
        highLow.setTextColor(0xff444444);
        highLow.setTextSize(14);
        right.addView(highLow);
        TextView wind = new TextView(this);
        wind.setText(getString(R.string.weather_wind) + ": " + weather.wind);
        wind.setTextColor(0xff444444);
        wind.setTextSize(14);
        wind.setPadding(0, dp(4), 0, 0);
        right.addView(wind);
        current.addView(right);
        root.addView(current);

        TextView summary = new TextView(this);
        summary.setText(weather.summary);
        summary.setTextColor(0xff333333);
        summary.setTextSize(15);
        summary.setPadding(dp(20), 0, dp(20), dp(10));
        root.addView(summary);

        TextView metrics = new TextView(this);
        metrics.setText(getString(R.string.weather_humidity) + ": " + weather.humidity
                + " %   ·   " + getString(R.string.weather_pressure) + ": "
                + weather.pressure + " мм");
        metrics.setTextColor(0xff555555);
        metrics.setTextSize(14);
        metrics.setPadding(dp(20), 0, dp(20), dp(12));
        root.addView(metrics);

        addDivider(root);
        addSection(root, getString(R.string.weather_hourly));
        LinearLayout hours = new LinearLayout(this);
        hours.setOrientation(LinearLayout.HORIZONTAL);
        hours.setPadding(dp(8), dp(4), dp(8), dp(8));
        for (WeatherCatalog.Hour hour : weather.hourly) {
            LinearLayout column = new LinearLayout(this);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setGravity(Gravity.CENTER);
            TextView time = new TextView(this);
            time.setText(hour.time);
            time.setTextColor(0xff666666);
            time.setTextSize(12);
            time.setGravity(Gravity.CENTER);
            column.addView(time);
            WeatherIconView hourIcon = new WeatherIconView(this);
            hourIcon.setIcon(hour.icon);
            column.addView(hourIcon, new LinearLayout.LayoutParams(dp(38), dp(38)));
            TextView hourTemp = new TextView(this);
            hourTemp.setText(hour.temp + "°");
            hourTemp.setTextColor(Color.BLACK);
            hourTemp.setTextSize(17);
            hourTemp.setGravity(Gravity.CENTER);
            column.addView(hourTemp);
            hours.addView(column, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        root.addView(hours);

        addDivider(root);
        addSection(root, getString(R.string.weather_daily));
        for (WeatherCatalog.Day day : weather.daily) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(20), dp(9), dp(20), dp(9));

            TextView label = new TextView(this);
            label.setText(day.label);
            label.setTextColor(Color.BLACK);
            label.setTextSize(16);
            row.addView(label, new LinearLayout.LayoutParams(dp(92),
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            WeatherIconView dayIcon = new WeatherIconView(this);
            dayIcon.setIcon(day.icon);
            row.addView(dayIcon, new LinearLayout.LayoutParams(dp(42), dp(42)));

            TextView conditionDay = new TextView(this);
            conditionDay.setText(day.condition);
            conditionDay.setTextColor(0xff333333);
            conditionDay.setTextSize(15);
            conditionDay.setPadding(dp(8), 0, 0, 0);
            row.addView(conditionDay, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView range = new TextView(this);
            range.setText(day.high + "° / " + day.low + "°");
            range.setTextColor(Color.BLACK);
            range.setTextSize(15);
            row.addView(range);
            root.addView(row);
            addDivider(root);
        }

        TextView note = new TextView(this);
        note.setText(R.string.weather_demo_note);
        note.setTextColor(0xff888888);
        note.setTextSize(12);
        note.setGravity(Gravity.CENTER);
        note.setPadding(0, dp(12), 0, dp(24));
        root.addView(note);

        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);
    }

    private void addSection(LinearLayout root, String title) {
        TextView view = new TextView(this);
        view.setText(title);
        view.setTextColor(0xff777777);
        view.setTextSize(13);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setPadding(dp(20), dp(12), dp(20), dp(4));
        root.addView(view);
    }

    private void addDivider(LinearLayout root) {
        View divider = new View(this);
        divider.setBackgroundColor(0xffe0e0e0);
        root.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
