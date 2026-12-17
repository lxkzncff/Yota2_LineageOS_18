package com.yota.epdshell;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.graphics.Bitmap;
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

    private final Handler handler = new Handler(Looper.getMainLooper());
    private EpdShellView view;
    private boolean frameErrorLogged;
    private volatile boolean running = true;
    private Thread eventThread;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            renderAndSend();
            handler.postDelayed(this, FRAME_INTERVAL_MS);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        view = new EpdShellView(this);
        int widthSpec = View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY);
        int heightSpec = View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY);
        view.measure(widthSpec, heightSpec);
        view.layout(0, 0, WIDTH, HEIGHT);
        createNotificationChannel();
        startEventThread();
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
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void renderAndSend() {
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
