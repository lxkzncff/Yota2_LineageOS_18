package com.yota.epdshell;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Locale;

/**
 * One EPD dashboard slot. A slot is either empty, one of the built-in
 * "mini-app" widgets, or a link to an installed application.
 */
public final class EpdWidget {
    public enum Kind {
        EMPTY, CLOCK, WEATHER, NEWS, SMS, CALLS, APP,
        SCREENSAVER, SUDOKU, CHESS, BOOK
    }

    public final Kind kind;
    public final String packageName;
    public final String activityName;
    public final String label;
    public final Map<String, String> options;

    private EpdWidget(Kind kind, String packageName, String activityName, String label,
                      Map<String, String> options) {
        this.kind = kind;
        this.packageName = packageName;
        this.activityName = activityName;
        this.label = label;
        if (options == null || options.isEmpty()) {
            this.options = Collections.emptyMap();
        } else {
            this.options = Collections.unmodifiableMap(new LinkedHashMap<>(options));
        }
    }

    public static EpdWidget empty() {
        return new EpdWidget(Kind.EMPTY, null, null, null, null);
    }

    public static EpdWidget builtin(Kind kind) {
        if (kind == Kind.EMPTY) {
            return empty();
        }
        if (kind == Kind.APP) {
            throw new IllegalArgumentException("APP widget needs component information");
        }
        return new EpdWidget(kind, null, null, null, null);
    }

    public static EpdWidget app(String packageName, String activityName, String label) {
        if (packageName == null || packageName.length() == 0) {
            return empty();
        }
        return new EpdWidget(Kind.APP, packageName,
                activityName == null ? "" : activityName,
                label == null ? "" : label, null);
    }

    public boolean isApp() {
        return kind == Kind.APP;
    }

    public boolean isFullscreenApp() {
        return kind == Kind.SCREENSAVER || kind == Kind.SUDOKU
                || kind == Kind.CHESS || kind == Kind.BOOK;
    }

    public EpdWidget withOption(String key, String value) {
        Map<String, String> copy = new LinkedHashMap<>(options);
        if (value == null || value.length() == 0) {
            copy.remove(key);
        } else {
            copy.put(key, value);
        }
        return new EpdWidget(kind, packageName, activityName, label, copy);
    }

    public EpdWidget withOptions(Map<String, String> values) {
        Map<String, String> copy = new LinkedHashMap<>(options);
        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (entry.getValue() == null || entry.getValue().length() == 0) {
                copy.remove(entry.getKey());
            } else {
                copy.put(entry.getKey(), entry.getValue());
            }
        }
        return new EpdWidget(kind, packageName, activityName, label, copy);
    }

    public String option(String key, String defaultValue) {
        String value = options.get(key);
        return value == null ? defaultValue : value;
    }

    public boolean boolOption(String key, boolean defaultValue) {
        String value = options.get(key);
        if (value == null) {
            return defaultValue;
        }
        return "true".equalsIgnoreCase(value) || "1".equals(value);
    }

    public String key() {
        if (kind == Kind.APP) {
            return "app:" + packageName + "/" + activityName;
        }
        return kind.name().toLowerCase(Locale.US);
    }

    public String displayName(Context context) {
        switch (kind) {
            case CLOCK:
                return context.getString(R.string.widget_clock);
            case WEATHER:
                return context.getString(R.string.widget_weather);
            case NEWS:
                return context.getString(R.string.widget_news);
            case SMS:
                return context.getString(R.string.widget_sms);
            case CALLS:
                return context.getString(R.string.widget_calls);
            case APP:
                if (label != null && label.length() > 0) {
                    return label;
                }
                return packageName == null ? context.getString(R.string.widget_app) : packageName;
            case SCREENSAVER:
                return context.getString(R.string.widget_screensaver);
            case SUDOKU:
                return context.getString(R.string.widget_sudoku);
            case CHESS:
                return context.getString(R.string.widget_chess);
            case BOOK:
                return context.getString(R.string.widget_book);
            case EMPTY:
            default:
                return context.getString(R.string.widget_empty);
        }
    }

    public String description(Context context) {
        switch (kind) {
            case CLOCK:
                return context.getString(R.string.widget_clock_desc);
            case WEATHER:
                return context.getString(R.string.widget_weather_desc);
            case NEWS:
                return context.getString(R.string.widget_news_desc);
            case SMS:
                return context.getString(R.string.widget_sms_desc);
            case CALLS:
                return context.getString(R.string.widget_calls_desc);
            case APP:
                return context.getString(R.string.widget_app_desc);
            case SCREENSAVER:
                return context.getString(R.string.widget_screensaver_desc);
            case SUDOKU:
                return context.getString(R.string.widget_sudoku_desc);
            case CHESS:
                return context.getString(R.string.widget_chess_desc);
            case BOOK:
                return context.getString(R.string.widget_book_desc);
            case EMPTY:
            default:
                return context.getString(R.string.widget_empty_desc);
        }
    }

    public JSONObject toJson() throws JSONException {
        JSONObject object = new JSONObject();
        object.put("type", kind.name().toLowerCase(Locale.US));
        if (kind == Kind.APP) {
            object.put("package", packageName == null ? "" : packageName);
            object.put("activity", activityName == null ? "" : activityName);
            object.put("label", label == null ? "" : label);
        }
        if (!options.isEmpty()) {
            JSONObject optionsObject = new JSONObject();
            for (Map.Entry<String, String> entry : options.entrySet()) {
                optionsObject.put(entry.getKey(), entry.getValue());
            }
            object.put("options", optionsObject);
        }
        return object;
    }

    public static EpdWidget fromJson(JSONObject object) {
        if (object == null) {
            return empty();
        }
        String type = object.optString("type", "empty").toLowerCase(Locale.US);
        EpdWidget widget;
        switch (type) {
            case "clock":
                widget = builtin(Kind.CLOCK);
                break;
            case "weather":
                widget = builtin(Kind.WEATHER);
                break;
            case "news":
                widget = builtin(Kind.NEWS);
                break;
            case "sms":
                widget = builtin(Kind.SMS);
                break;
            case "calls":
                widget = builtin(Kind.CALLS);
                break;
            case "app":
                widget = app(object.optString("package", ""),
                        object.optString("activity", ""),
                        object.optString("label", ""));
                break;
            case "screensaver":
                widget = builtin(Kind.SCREENSAVER);
                break;
            case "sudoku":
                widget = builtin(Kind.SUDOKU);
                break;
            case "chess":
                widget = builtin(Kind.CHESS);
                break;
            case "book":
                widget = builtin(Kind.BOOK);
                break;
            case "empty":
            default:
                widget = empty();
                break;
        }
        JSONObject optionsObject = object.optJSONObject("options");
        if (optionsObject != null) {
            Map<String, String> values = new LinkedHashMap<>();
            Iterator<String> keys = optionsObject.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                values.put(key, optionsObject.optString(key, ""));
            }
            widget = widget.withOptions(values);
        }
        return widget;
    }
}
