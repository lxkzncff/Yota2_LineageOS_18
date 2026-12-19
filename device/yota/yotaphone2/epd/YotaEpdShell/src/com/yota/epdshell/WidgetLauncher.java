package com.yota.epdshell;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

/** Starts the application behind an app-link widget. */
public final class WidgetLauncher {
    private WidgetLauncher() {
    }

    public static void open(Context context, EpdWidget widget) {
        if (widget == null) {
            return;
        }
        if (widget.kind == EpdWidget.Kind.WEATHER) {
            Intent weather = new Intent(context, WeatherActivity.class)
                    .putExtra(WeatherActivity.EXTRA_CITY,
                            widget.option("city", "Москва"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                context.startActivity(weather);
            } catch (Exception ignored) {
            }
            return;
        }
        if (!widget.isApp()) {
            return;
        }
        Intent intent;
        if (widget.activityName != null && widget.activityName.length() > 0) {
            intent = new Intent().setComponent(
                    new ComponentName(widget.packageName, widget.activityName));
        } else {
            PackageManager pm = context.getPackageManager();
            intent = pm.getLaunchIntentForPackage(widget.packageName);
        }
        if (intent == null) {
            return;
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            context.startActivity(intent);
        } catch (Exception ignored) {
        }
    }
}
