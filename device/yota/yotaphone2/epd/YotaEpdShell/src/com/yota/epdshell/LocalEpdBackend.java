package com.yota.epdshell;

import android.net.LocalSocket;
import android.net.LocalSocketAddress;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Prototype backend.
 *
 * Lock state is in-process. Mirroring is delegated to the existing epd-mirror daemon
 * through its abstract socket "epd_mirror" (the only EPD interface present in the
 * current device tree). Replace with the new EpdManager binder API when available.
 */
public final class LocalEpdBackend implements EpdBackend {
    private static final String SOCKET_NAME = "epd_mirror";

    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private volatile boolean locked;
    private volatile boolean mirroring;

    @Override
    public void lockEpd() {
        if (!locked) {
            locked = true;
            for (Listener l : listeners) {
                l.onEpdLocked();
            }
        }
    }

    @Override
    public void unlockEpd() {
        if (locked) {
            locked = false;
            for (Listener l : listeners) {
                l.onEpdUnlocked();
            }
        }
    }

    @Override
    public boolean isEpdLocked() {
        return locked;
    }

    @Override
    public void startMirroring() {
        new Thread("epd-mirror-on") {
            @Override
            public void run() {
                if (request("on")) {
                    mirroring = true;
                    for (Listener l : listeners) {
                        l.onMirroringStarted();
                    }
                }
            }
        }.start();
    }

    @Override
    public void stopMirroring() {
        new Thread("epd-mirror-off") {
            @Override
            public void run() {
                if (request("off")) {
                    mirroring = false;
                    for (Listener l : listeners) {
                        l.onMirroringStopped();
                    }
                }
            }
        }.start();
    }

    @Override
    public boolean isMirroring() {
        return mirroring;
    }

    @Override
    public void registerListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    @Override
    public void unregisterListener(Listener listener) {
        listeners.remove(listener);
    }

    private static boolean request(String command) {
        try (LocalSocket socket = new LocalSocket()) {
            socket.connect(new LocalSocketAddress(SOCKET_NAME,
                    LocalSocketAddress.Namespace.ABSTRACT));
            OutputStream out = socket.getOutputStream();
            out.write((command + "\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            BufferedReader reader = new BufferedReader(new InputStreamReader(
                    socket.getInputStream(), StandardCharsets.UTF_8));
            String reply = reader.readLine();
            return reply != null && reply.trim().equals(command);
        } catch (Exception e) {
            return false;
        }
    }
}
