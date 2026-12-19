package com.yota.epdshell;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Persistent renderer for the always-on EPD shell.  It renders the widget
 * layout off-screen and sends grayscale frames to the native epd-manager.
 */
public final class EpdShellService extends Service {
    private static final String TAG = "YotaEpdShell";
    private static final String CHANNEL = "epd-shell";
    private static final int NOTIFICATION_ID = 1;
    private static final int WIDTH = EpdSpec.WIDTH;
    private static final int HEIGHT = EpdSpec.HEIGHT;
    private static final long FRAME_INTERVAL_MS = 1000L;
    private static final long LOADING_FRAME_INTERVAL_MS = 120L;
    private static final long LOADING_DURATION_MS = 1800L;
    private static final String ORIENTATION_FILE = "epd_orientation";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private EpdShellView view;
    private LocalEpdBackend backend;
    private SensorManager sensorManager;
    private Sensor accelerometer;
    private File orientationFile;
    private boolean lastOledUp = true;
    private boolean orientationKnown;
    private boolean frameErrorLogged;
    private volatile boolean running = true;
    private Thread eventThread;
    private long loadingStartedAt;
    private boolean loading = true;

    // The accelerometer reports +g along Z when the OLED side faces up and
    // -g when the phone lies with the EPD side up.  epd-manager reads this
    // file on every power-key press to decide whether power switches to EPD
    // (EPD side up) or stays on the OLED (OLED side up, EPD touch locked).
    private final SensorEventListener orientationListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent event) {
            if (event.sensor.getType() != Sensor.TYPE_ACCELEROMETER) return;
            float z = event.values[2];
            boolean up;
            if (z > 3.0f) {
                up = true;
            } else if (z < -3.0f) {
                up = false;
            } else {
                return;
            }
            if (!orientationKnown || up != lastOledUp) {
                Log.i(TAG, "orientation z=" + z + " oledUp=" + up);
                writeOrientation(up);
            }
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) {
        }
    };

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (loading && SystemClock.uptimeMillis() - loadingStartedAt >= LOADING_DURATION_MS) {
                loading = false;
                view.setLoading(false);
            }
            renderAndSend();
            handler.postDelayed(this, loading
                    ? LOADING_FRAME_INTERVAL_MS : FRAME_INTERVAL_MS);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        view = new EpdShellView(this);
        backend = new LocalEpdBackend();
        view.setBackend(backend);
        view.setInteractiveFullscreen(true);
        loadingStartedAt = SystemClock.uptimeMillis();
        view.setLoading(true);
        view.setSlotClickListener((pageIndex, slotIndex, widget) ->
                WidgetLauncher.open(this, widget));
        view.setSettingsClickListener((pageIndex, slotIndex, widget) ->
                openWidgetSettings(pageIndex, slotIndex));
        int widthSpec = View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY);
        int heightSpec = View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY);
        view.measure(widthSpec, heightSpec);
        view.layout(0, 0, WIDTH, HEIGHT);
        createNotificationChannel();
        startEventThread();
        startOrientationSensor();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(NOTIFICATION_ID, buildNotification());
        handler.removeCallbacks(tick);
        handler.post(tick);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacks(tick);
        if (eventThread != null) {
            eventThread.interrupt();
        }
        if (sensorManager != null && orientationListener != null) {
            try {
                sensorManager.unregisterListener(orientationListener);
            } catch (Exception ignored) {
            }
        }
        super.onDestroy();
    }

    private void startOrientationSensor() {
        try {
            orientationFile = new File(createDeviceProtectedStorageContext().getFilesDir(),
                    ORIENTATION_FILE);
            if (!orientationFile.exists()) {
                writeOrientation(true);
            }
            sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
            if (sensorManager == null) {
                Log.w(TAG, "no SensorManager; orientation defaults to OLED up");
                return;
            }
            accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (accelerometer == null) {
                Log.w(TAG, "no accelerometer; orientation defaults to OLED up");
                return;
            }
            boolean ok = sensorManager.registerListener(orientationListener, accelerometer,
                    SensorManager.SENSOR_DELAY_UI);
            Log.i(TAG, "orientation sensor registered=" + ok);
        } catch (Exception e) {
            Log.w(TAG, "orientation sensor setup failed: " + e.getMessage());
        }
    }

    private void writeOrientation(boolean oledUp) {
        lastOledUp = oledUp;
        orientationKnown = true;
        try {
            if (orientationFile == null) {
                orientationFile = new File(createDeviceProtectedStorageContext().getFilesDir(),
                        ORIENTATION_FILE);
            }
            File parent = orientationFile.getParentFile();
            if (parent != null) parent.mkdirs();
            try (FileOutputStream out = new FileOutputStream(orientationFile)) {
                out.write((oledUp ? "1\n" : "0\n").getBytes());
            }
        } catch (Exception e) {
            Log.w(TAG, "cannot write orientation: " + e.getMessage());
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void renderAndSend() {
        if (backend != null && backend.isMirroring()) {
            return;
        }
        view.reloadConfig(this);
        Bitmap bitmap = view.renderToBitmap();
        try {
            sendFrame(bitmap);
            frameErrorLogged = false;
        } catch (IOException e) {
            if (!frameErrorLogged) {
                Log.w(TAG, "epd-manager not ready: " + e.getMessage());
                frameErrorLogged = true;
            }
        } finally {
            bitmap.recycle();
        }
    }

    private void openWidgetSettings(int pageIndex, int slotIndex) {
        Intent intent = new Intent(this, WidgetSettingsActivity.class)
                .putExtra(WidgetSettingsActivity.EXTRA_PAGE, pageIndex)
                .putExtra(WidgetSettingsActivity.EXTRA_SLOT, slotIndex)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(intent);
        } catch (Exception e) {
            Log.w(TAG, "cannot open widget settings: " + e.getMessage());
        }
    }

    private void sendFrame(Bitmap bitmap) throws IOException {
        int[] pixels = new int[WIDTH * HEIGHT];
        bitmap.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT);
        byte[] gray = new byte[WIDTH * HEIGHT];
        for (int i = 0; i < pixels.length; i++) {
            int p = pixels[i];
            int r = (p >> 16) & 0xff;
            int g = (p >> 8) & 0xff;
            int b = p & 0xff;
            gray[i] = (byte) ((77 * r + 150 * g + 29 * b) >> 8);
        }

        ByteBuffer header = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN);
        header.putInt(0x45504431);  // "EPD1"
        header.putInt(WIDTH);
        header.putInt(HEIGHT);
        header.putInt(1);           // grayscale 8-bit

        try (LocalSocket socket = new LocalSocket()) {
            socket.connect(new LocalSocketAddress("epd_manager",
                    LocalSocketAddress.Namespace.ABSTRACT));
            OutputStream out = socket.getOutputStream();
            out.write(header.array());
            out.write(gray);
            out.flush();
        }
    }

    private void createNotificationChannel() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(CHANNEL,
                "EPD shell", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Always-on EPD widget renderer");
        manager.createNotificationChannel(channel);
    }

    private void startEventThread() {
        eventThread = new Thread(() -> {
            while (running) {
                try (LocalSocket socket = new LocalSocket()) {
                    socket.connect(new LocalSocketAddress("epd_events",
                            LocalSocketAddress.Namespace.ABSTRACT));
                    InputStream in = socket.getInputStream();
                    byte[] buffer = new byte[16];
                    while (running) {
                        int filled = 0;
                        while (filled < buffer.length) {
                            int n = in.read(buffer, filled, buffer.length - filled);
                            if (n < 0) throw new IOException("event socket closed");
                            filled += n;
                        }
                        ByteBuffer message = ByteBuffer.wrap(buffer)
                                .order(ByteOrder.LITTLE_ENDIAN);
                        int type = message.getInt();
                        int action = message.getInt();
                        int x = message.getInt();
                        int y = message.getInt();
                        if (type == 1) {
                            handler.post(() -> dispatchTouch(action, x, y));
                        } else if (type == 2) {
                            handler.post(() -> view.setLocked(action == 0));
                        }
                    }
                } catch (IOException e) {
                    if (running) {
                        try {
                            Thread.sleep(500);
                        } catch (InterruptedException ignored) {
                            Thread.currentThread().interrupt();
                        }
                    }
                }
            }
        }, "epd-events");
        eventThread.start();
    }

    private void dispatchTouch(int action, int x, int y) {
        Log.d(TAG, "touch action=" + action + " x=" + x + " y=" + y
                + " locked=" + view.isLocked() + " page=" + view.getPageIndex());
        if (backend != null && backend.isMirroring()) {
            // The mirror daemon owns the EPD frame now. A tap on the
            // bottom navigation strip returns control to the shell.
            if (action == 0 && y >= 908) {
                view.toggleMirroring();
            }
            return;
        }
        int motionAction;
        switch (action) {
            case 0:
                motionAction = MotionEvent.ACTION_DOWN;
                break;
            case 1:
                motionAction = MotionEvent.ACTION_MOVE;
                break;
            case 2:
                motionAction = MotionEvent.ACTION_UP;
                break;
            default:
                return;
        }
        long now = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, motionAction, x, y, 0);
        view.onTouchEvent(event);
        event.recycle();
    }

    private Notification buildNotification() {
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_info_details)
                .setContentTitle("EPD shell")
                .setContentText("Widgets are running on the EPD")
                .setOngoing(true)
                .build();
    }
}
