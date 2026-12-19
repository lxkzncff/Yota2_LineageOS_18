package com.yota.epdshell;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;

/** Demo host for EpdShellView (normal display). Stand-in for the future EPD shell. */
public final class MainActivity extends Activity implements EpdShellView.Listener {
    private EpdShellView shellView;
    private LocalEpdBackend backend;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        shellView = new EpdShellView(this);
        shellView.setListener(this);
        shellView.setSlotClickListener((pageIndex, slotIndex, widget) ->
                WidgetLauncher.open(this, widget));
        shellView.setSettingsClickListener((pageIndex, slotIndex, widget) ->
                startActivity(new Intent(this, WidgetSettingsActivity.class)
                        .putExtra(WidgetSettingsActivity.EXTRA_PAGE, pageIndex)
                        .putExtra(WidgetSettingsActivity.EXTRA_SLOT, slotIndex)));
        setContentView(shellView);
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemUi();
        shellView.reloadConfig(this);
        backend = new LocalEpdBackend();
        shellView.setBackend(backend);
    }

    @Override
    protected void onPause() {
        if (shellView != null) {
            shellView.setBackend(null);
        }
        backend = null;
        super.onPause();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemUi();
        }
    }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    @Override
    public void onYotaSnap() {
        // YotaSnap camera shortcut: wire to Camera once the camera HAL is available.
    }

    @Override
    public void onBack() {
        // Shell-like prototype: Back on the EPD does not finish the shell.
    }

    @Override
    public void onHome() {
        // EpdShellView itself resets to page 0; nothing else to do yet.
    }

    @Override
    public void onMenu() {
        // Context/menu button: wire to recents / the widget manager later.
    }

    @Override
    public void onAppToFront() {
        // To be wired to the new EPD manager (send the EPD app back to the front).
    }
}
