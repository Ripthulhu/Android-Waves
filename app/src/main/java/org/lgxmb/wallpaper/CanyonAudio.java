// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.audiofx.Visualizer;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;
import java.util.Arrays;
import java.util.concurrent.ForkJoinPool;

/** Wallpaper, preview and dream share one playback reader. */
final class CanyonAudio {
    private static Capture shared;
    private final Context context;
    private Capture capture;
    private boolean shizukuAudio;

    CanyonAudio(Context context) {
        this.context = context.getApplicationContext();
    }

    void listenFor(int mode, boolean useShizuku, int responseBoostDb) {
        if (!WallpaperSettings.usesSpectrum(mode)) {
            stop();
            return;
        }
        boolean sessionFallback = Build.VERSION.SDK_INT >= 29 && useShizuku;
        if (capture != null && shizukuAudio == sessionFallback && capture.allowShizuku == sessionFallback
                && capture.responseBoostDb == responseBoostDb) return;
        synchronized (CanyonAudio.class) {
            if (shared == null) {
                shared = new Capture(context);
                ForkJoinPool.commonPool().execute(shared::start);
            }
            if (capture == null) {
                capture = shared;
                if (++capture.users == 1) {
                    capture.resumeLookup = sessionFallback && ShizukuPlayback.prefersSessionOnResume();
                    capture.schedule(0);
                }
            }
            shizukuAudio = sessionFallback;
            capture.responseBoostDb = responseBoostDb;
            if (capture.allowShizuku != sessionFallback) {
                capture.allowShizuku = sessionFallback;
                capture.invalidateSession(false);
            }
        }
    }

    void playbackChanged() {
        if (!shizukuAudio || capture == null) return;
        synchronized (CanyonAudio.class) {
            if (capture.allowShizuku && capture.sessionLookup) {
                capture.sourceRevision++;
                ShizukuPlayback.refreshSession();
                capture.schedule(0);
            }
        }
    }

    void stop() {
        stop(false);
    }

    void stop(boolean keepShizuku) {
        if (capture == null) return;
        synchronized (CanyonAudio.class) {
            if (--capture.users == 0) capture.invalidateSession(keepShizuku);
            capture = null;
        }
    }

    boolean snapshot(long previousFrameNs, long frameNs, float[] output) {
        MusicSnapshots ready = history();
        if (ready != null) return ready.readFrame(previousFrameNs, frameNs, output);
        Arrays.fill(output, 0);
        return false;
    }

    boolean isListening() { return capture != null; }

    MusicSnapshots history() { return capture != null ? capture.history : null; }

    private static final class Capture extends HandlerThread {
        private final Context context;
        private final Runnable read = this::poll;
        private Handler handler;
        private CanyonSpectrum spectrum;
        private final PlaybackSessionFallback fallback = new PlaybackSessionFallback();
        private volatile MusicSnapshots history;
        private final float[] next = new float[MusicBands.SNAPSHOT_SIZE];
        private volatile int responseBoostDb;
        private volatile boolean allowShizuku;
        private int users;
        private boolean sessionLookup, resumeLookup;
        private volatile long sourceRevision;
        private long observedRevision;
        private Visualizer effect;
        private int effectSession;
        private byte[] samples;
        private int sampleRate;
        private boolean inputHasSignal, reportedFailure, reportedSignal;
        private int retryDelay = 250;

        Capture(Context context) {
            super("Canyon audio");
            this.context = context;
        }

        @Override protected void onLooperPrepared() {
            spectrum = new CanyonSpectrum();
            MusicSnapshots snapshots = new MusicSnapshots();
            synchronized (CanyonAudio.class) {
                history = snapshots;
                handler = new Handler(getLooper());
            }
            poll();
        }

        void schedule(long delay) {
            // The first poll uses the latest users and settings, including a stop during startup.
            if (handler == null) return;
            handler.removeCallbacks(read);
            handler.postDelayed(read, delay);
        }

        // Called while holding the shared reader lock so an old reader cannot disconnect a new one.
        void invalidateSession(boolean keepShizuku) {
            sourceRevision++;
            if (history != null) history.clear();
            stopSessionLookup(keepShizuku);
            schedule(0);
        }

        private void stopSessionLookup(boolean keepShizuku) {
            if (!sessionLookup) return;
            sessionLookup = false;
            if (keepShizuku) ShizukuPlayback.pause();
            else ShizukuPlayback.setEnabled(false);
        }

        private void poll() {
            boolean idle;
            boolean discoverSession;
            boolean lookupActive;
            boolean resume;
            long revision;
            synchronized (CanyonAudio.class) {
                idle = users == 0;
                if (idle) shared = null;
                discoverSession = allowShizuku;
                lookupActive = sessionLookup;
                resume = resumeLookup;
                resumeLookup = false;
                revision = sourceRevision;
            }
            if (idle) {
                closeInput();
                // A stop can queue another immediate read while this callback waits for the lock.
                quit();
                return;
            }
            int delay = 5000;
            long now = SystemClock.elapsedRealtime();
            try {
                if (observedRevision != revision) {
                    if (!lookupActive) {
                        inputHasSignal = false;
                        fallback.reset();
                    }
                    observedRevision = revision;
                }
                if (resume && discoverSession) fallback.resume();
                if (effect != null
                        || context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    readEffect(discoverSession, revision, now);
                    reportedFailure = false;
                    retryDelay = 250;
                    delay = samples == null ? 16 : CanyonSpectrum.captureIntervalMs(samples.length, sampleRate);
                    delay = (int) Math.max(1, delay - (SystemClock.elapsedRealtime() - now));
                }
            } catch (RuntimeException | LinkageError unavailable) {
                if (!reportedFailure) Log.i("CanyonAudio", "Playback levels unavailable", unavailable);
                reportedFailure = true;
                if (discoverSession) {
                    if (effectSession == 0) fallback.mixRead(false, now);
                    else synchronized (CanyonAudio.class) {
                        if (sourceRevision == revision) stopSessionLookup(false);
                    }
                }
                closeInput();
                delay = discoverSession ? Math.min(retryDelay, 750) : retryDelay;
                retryDelay = Math.min(5000, retryDelay * 2);
            }
            synchronized (CanyonAudio.class) {
                if (users == 0 || sourceRevision != revision) schedule(0);
                else schedule(delay);
            }
        }

        private void readEffect(boolean discoverSession, long revision, long now) {
            if (!prepareEffect(discoverSession, revision, now)
                    || (effectSession != 0 && !currentSession(revision))) return;
            // Android can report a successful, silent read after another client disables the effect.
            if (!effect.getEnabled()) throw new IllegalStateException("Playback visualizer was disabled");
            int status = effect.getWaveForm(samples);
            if (status != Visualizer.SUCCESS) throw new IllegalStateException("Waveform read returned " + status);
            if (discoverSession && (effectSession == 0 || !inputHasSignal)) {
                boolean signal = PlaybackSessionFallback.hasSignal(samples);
                if (effectSession == 0) {
                    fallback.mixRead(signal, now);
                    if (signal) synchronized (CanyonAudio.class) {
                        if (sourceRevision == revision && (!inputHasSignal || sessionLookup)) {
                            stopSessionLookup(false);
                            ShizukuPlayback.releasePaused();
                        }
                    }
                }
                // A newly attached effect can report silence while its buffer is still filling.
                inputHasSignal |= signal;
                if (!inputHasSignal) return;
            }
            submitLevels(revision, now);
        }

        private boolean currentSession(long revision) {
            return sourceRevision == revision && ShizukuPlayback.latestSession() == effectSession;
        }

        private boolean prepareEffect(boolean discoverSession, long revision, long now) {
            if (discoverSession && fallback.shouldLookup(effectSession, now)) {
                synchronized (CanyonAudio.class) {
                    if (users > 0 && sourceRevision == revision) {
                        if (!sessionLookup) {
                            sessionLookup = true;
                            ShizukuPlayback.setEnabled(true);
                        }
                        ShizukuPlayback.requestSession();
                    }
                }
            }
            int session = discoverSession ? ShizukuPlayback.latestSession() : 0;
            // Leave the effect open while its route is rechecked. Resume reads only after approval.
            if (sourceRevision != revision || session == PlaybackSessionFallback.RECHECKING_SESSION) return false;
            if (effectSession != session) closeInput();
            if (effect == null) openEffect(session);
            return true;
        }

        private void submitLevels(long revision, long now) {
            spectrum.analyzePlayback(samples, sampleRate, next, now, responseBoostDb);
            synchronized (CanyonAudio.class) {
                if (users == 0 || sourceRevision != revision || (effectSession != 0 && !currentSession(revision))) return;
                history.record(System.nanoTime(), next);
            }
            if (!reportedSignal) for (float band : next) {
                if (band > .01f) {
                    Log.d("CanyonAudio", effectSession != 0
                            ? "Receiving music levels from Shizuku playback session" : "Receiving music levels");
                    reportedSignal = true;
                    break;
                }
            }
        }

        private void openEffect(int session) {
            effectSession = session;
            effect = new Visualizer(session);
            sampleRate = effect.getSamplingRate() / 1000;
            if (sampleRate <= 0) throw new IllegalStateException("Missing playback sample rate");
            boolean alreadyEnabled = effect.getEnabled();
            // Other clients can already be using this output effect. Read its existing buffer in that case.
            if (!alreadyEnabled) {
                int[] range = Visualizer.getCaptureSizeRange();
                int size = range[0];
                // Allow at least 16 ms of samples when the driver supports it.
                while (size > 0 && size < range[1] && size < 1 + 767 * (sampleRate / 48000.0)) size *= 2;
                if (size > 0 && size != effect.getCaptureSize()) effect.setCaptureSize(size);
                effect.setScalingMode(Visualizer.SCALING_MODE_NORMALIZED);
                int status = effect.setEnabled(true);
                if (status != Visualizer.SUCCESS) throw new IllegalStateException("Enabling capture returned " + status);
            }
            int size = effect.getCaptureSize();
            if (size <= 0) throw new IllegalStateException("Missing playback visualizer buffer");
            samples = new byte[size];
            Log.d("CanyonAudio", "Reading " + size + " playback samples at " + sampleRate + " Hz"
                    + (alreadyEnabled ? " from an active visualizer" : ""));
        }

        private void closeInput() {
            if (effect != null) {
                try {
                    effect.release();
                } catch (RuntimeException unavailable) {
                    Log.i("CanyonAudio", "Could not release output visualizer", unavailable);
                }
                effect = null;
            }
            samples = null;
            spectrum.resetPlaybackLevel();
            effectSession = 0;
            inputHasSignal = false;
            reportedSignal = false;
            history.clear();
        }
    }
}
