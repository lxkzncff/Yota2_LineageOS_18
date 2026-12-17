package com.yota.epdshell;

/** Thin abstraction over the (new) EPD manager. Stock SDK calls map onto this. */
public interface EpdBackend {
    void lockEpd();

    void unlockEpd();

    boolean isEpdLocked();

    void startMirroring();

    void stopMirroring();

    boolean isMirroring();

    void registerListener(Listener listener);

    void unregisterListener(Listener listener);

    interface Listener {
        void onEpdLocked();

        void onEpdUnlocked();

        void onMirroringStarted();

        void onMirroringStopped();
    }
}
