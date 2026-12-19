package com.yota.epdshell;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Persistent configuration of the EPD dashboard pages.
 *
 * The default is the two-page, four-medium-widget layout (preset 7) used by the
 * prototype. The manager edits each page's slots independently.
 */
public final class EpdConfig {
    public static final String PREFS_NAME = "epd_shell_config";
    public static final String PREFS_KEY = "pages_json";
    public static final int DEFAULT_LAYOUT = 7;
    public static final int PREVIEW_LAYOUT = 7;

    public final List<Page> pages = new ArrayList<>();

    public static final class Page {
        public int layout;
        public final List<EpdWidget> widgets;

        public Page(int layout, List<EpdWidget> widgets) {
            this.layout = layout;
            this.widgets = new ArrayList<>(widgets);
        }
    }

    public static EpdConfig defaults() {
        EpdConfig config = new EpdConfig();
        config.pages.add(new Page(DEFAULT_LAYOUT, Arrays.asList(
                EpdWidget.builtin(EpdWidget.Kind.CLOCK),
                EpdWidget.builtin(EpdWidget.Kind.WEATHER),
                EpdWidget.builtin(EpdWidget.Kind.NEWS),
                EpdWidget.builtin(EpdWidget.Kind.SMS))));
        config.pages.add(new Page(DEFAULT_LAYOUT, Arrays.asList(
                EpdWidget.builtin(EpdWidget.Kind.CALLS),
                EpdWidget.builtin(EpdWidget.Kind.CLOCK),
                EpdWidget.builtin(EpdWidget.Kind.WEATHER),
                EpdWidget.builtin(EpdWidget.Kind.NEWS))));
        return config;
    }

    public static EpdConfig preview(EpdWidget widget) {
        EpdConfig config = new EpdConfig();
        config.pages.add(new Page(PREVIEW_LAYOUT, Arrays.asList(
                widget, widget, widget, widget)));
        return config;
    }

    public static EpdConfig load(Context context) {
        SharedPreferences prefs = prefs(context);
        String json = prefs.getString(PREFS_KEY, null);
        if (json != null && json.length() > 0) {
            try {
                EpdConfig loaded = fromJson(json);
                if (!loaded.pages.isEmpty()) {
                    return loaded;
                }
            } catch (Exception ignored) {
                // Corrupt or obsolete preferences fall back to the known defaults.
            }
        }
        return defaults();
    }

    public void save(Context context) {
        normalize();
        SharedPreferences prefs = prefs(context);
        prefs.edit().putString(PREFS_KEY, toJson()).apply();
    }

    private static SharedPreferences prefs(Context context) {
        Context device = context.createDeviceProtectedStorageContext();
        SharedPreferences devicePrefs =
                device.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (!devicePrefs.contains(PREFS_KEY)) {
            try {
                SharedPreferences old =
                        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                String json = old.getString(PREFS_KEY, null);
                if (json != null && json.length() > 0) {
                    devicePrefs.edit().putString(PREFS_KEY, json).commit();
                }
            } catch (Exception ignored) {
            }
        }
        return devicePrefs;
    }

    public void normalize() {
        if (pages.isEmpty()) {
            pages.addAll(defaults().pages);
        }
        for (Page page : pages) {
            int slots = EpdSpec.layout(page.layout).slots.size();
            while (page.widgets.size() < slots) {
                page.widgets.add(EpdWidget.empty());
            }
            while (page.widgets.size() > slots) {
                page.widgets.remove(page.widgets.size() - 1);
            }
        }
    }

    public String toJson() {
        JSONArray pageArray = new JSONArray();
        try {
            for (Page page : pages) {
                JSONObject pageObject = new JSONObject();
                pageObject.put("layout", page.layout);
                JSONArray widgetArray = new JSONArray();
                for (EpdWidget widget : page.widgets) {
                    widgetArray.put(widget.toJson());
                }
                pageObject.put("widgets", widgetArray);
                pageArray.put(pageObject);
            }
            JSONObject root = new JSONObject();
            root.put("version", 1);
            root.put("pages", pageArray);
            return root.toString();
        } catch (JSONException e) {
            return "{\"version\":1,\"pages\":[]}";
        }
    }

    public static EpdConfig fromJson(String json) throws JSONException {
        EpdConfig config = new EpdConfig();
        JSONObject root = new JSONObject(json);
        JSONArray pageArray = root.optJSONArray("pages");
        if (pageArray != null) {
            for (int i = 0; i < pageArray.length(); i++) {
                JSONObject pageObject = pageArray.getJSONObject(i);
                int layout = pageObject.optInt("layout", DEFAULT_LAYOUT);
                JSONArray widgetArray = pageObject.optJSONArray("widgets");
                List<EpdWidget> widgets = new ArrayList<>();
                if (widgetArray != null) {
                    for (int j = 0; j < widgetArray.length(); j++) {
                        JSONObject widgetObject = widgetArray.optJSONObject(j);
                        widgets.add(EpdWidget.fromJson(widgetObject));
                    }
                }
                config.pages.add(new Page(layout, widgets));
            }
        }
        config.normalize();
        return config;
    }

    public EpdConfig copy() {
        EpdConfig copy = new EpdConfig();
        for (Page page : pages) {
            copy.pages.add(new Page(page.layout, page.widgets));
        }
        return copy;
    }
}
