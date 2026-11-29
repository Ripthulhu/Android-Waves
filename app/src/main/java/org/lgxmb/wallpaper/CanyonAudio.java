// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.audiofx.Visualizer;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import java.util.Arrays;

/** Wallpaper, preview and dream share one reader for the Android output mix. */
final class CanyonAudio {
    private static Capture shared;
    private final Context context;
    private Capture capture;
    private boolean frameRateAudio;

    CanyonAudio(Context context) {
        this.context = context.getApplicationContext();
    }

    void listenFor(int mode) {
        if (!WallpaperSettings.usesSpectrum(mode)) {
            stop();
            return;
        }
        boolean fast = WallpaperSettings.variantCount(mode) > 0;
        if (capture != null && frameRateAudio == fast) return;
        synchronized (CanyonAudio.class) {
            if (shared == null) shared = new Capture(context);
            if (capture == null) {
                capture = shared;
                if (++capture.users == 1) capture.schedule(0);
            }
            if (frameRateAudio != fast) capture.fastUsers += fast ? 1 : -1;
            frameRateAudio = fast;
        }
    }

    void stop() {
        if (capture == null) return;
        synchronized (CanyonAudio.class) {
            if (frameRateAudio) capture.fastUsers--;
            frameRateAudio = false;
            if (--capture.users == 0) capture.schedule(0);
            capture = null;
        }
    }

    void snapshot(float[] output) {
        if (capture == null) Arrays.fill(output, 0);
        else capture.history.read(System.nanoTime(), 0, output);
    }

    MusicSnapshots history() { return frameRateAudio ? capture.history : null; }

    private static final class Capture implements Runnable {
        private final Context context;
        private final HandlerThread thread = new HandlerThread("Canyon audio");
        private final Handler handler;
        private final CanyonSpectrum spectrum = new CanyonSpectrum();
        private final MusicSnapshots history = new MusicSnapshots();
        private final float[] next = new float[MusicBands.SNAPSHOT_SIZE];
        private int users, fastUsers;
        private Visualizer effect;
        private byte[] samples;
        private int sampleRate;
        private boolean reportedFailure, reportedSignal;
        private int retryDelay = 250;

        Capture(Context context) {
            this.context = context;
            thread.start();
            handler = new Handler(thread.getLooper());
        }

        void schedule(long delay) {
            handler.removeCallbacks(this);
            handler.postDelayed(this, delay);
        }

        @Override public void run() {
            synchronized (CanyonAudio.class) {
                if (users == 0) {
                    closeEffect();
                    shared = null;
                    thread.quitSafely();
                    return;
                }
            }
            int delay = 5000;
            try {
                if (effect == null && context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED) openEffect();
                if (effect != null) {
                    // Another client can disable the shared effect. Android then returns successful, silent reads.
                    if (!effect.getEnabled()) throw new IllegalStateException("Playback visualizer was disabled");
                    int status = effect.getWaveForm(samples);
                    if (status != Visualizer.SUCCESS) throw new IllegalStateException("Waveform read returned " + status);
                    spectrum.analyze(samples, sampleRate, next);
                    history.record(System.nanoTime(), next);
                    if (!reportedSignal) for (float band : next) {
                        if (band > .01f) {
                            Log.d("CanyonAudio", "Receiving music levels");
                            reportedSignal = true;
                            break;
                        }
                    }
                    reportedFailure = false;
                    retryDelay = 250;
                    delay = 33;
                }
            } catch (RuntimeException | LinkageError unavailable) {
                if (!reportedFailure) Log.i("CanyonAudio", "Playback levels unavailable", unavailable);
                reportedFailure = true;
                closeEffect();
                delay = retryDelay;
                retryDelay = Math.min(5000, retryDelay * 2);
            }
            synchronized (CanyonAudio.class) {
                // The add-on samples its layer inputs on a 60 Hz clock.
                schedule(users == 0 ? 0 : effect != null && fastUsers > 0 ? 16 : delay);
            }
        }

        private void openEffect() {
            effect = new Visualizer(0);
            sampleRate = effect.getSamplingRate() / 1000;
            if (sampleRate <= 0) throw new IllegalStateException("Missing playback sample rate");
            boolean alreadyEnabled = effect.getEnabled();
            // Other clients can already be using this output effect. Read its existing buffer in that case.
            if (!alreadyEnabled) {
                int[] range = Visualizer.getCaptureSizeRange();
                int size = range[0];
                while (size > 0 && size < range[1] && size < 1 + 511 * (sampleRate / 48000.0)) size *= 2;
                if (size > 0 && size != effect.getCaptureSize()) effect.setCaptureSize(size);
                effect.setScalingMode(Visualizer.SCALING_MODE_NORMALIZED);
                int status = effect.setEnabled(true);
                if (status != Visualizer.SUCCESS) throw new IllegalStateException("Enabling capture returned " + status);
            }
            int size = effect.getCaptureSize();
            if (size <= 0) throw new IllegalStateException("Missing playback capture buffer");
            samples = new byte[size];
            Log.d("CanyonAudio", "Reading " + size + " playback samples at " + sampleRate + " Hz"
                    + (alreadyEnabled ? " from an active visualizer" : ""));
        }

        private void closeEffect() {
            if (effect != null) {
                try {
                    effect.release();
                } catch (RuntimeException unavailable) {
                    Log.i("CanyonAudio", "Could not release output visualizer", unavailable);
                }
                effect = null;
            }
            samples = null;
            reportedSignal = false;
            history.clear();
        }
    }
}
