// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.audiofx.Visualizer;
import android.media.projection.MediaProjection;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import androidx.annotation.RequiresApi;
import java.util.Arrays;

/** Wallpaper, preview and dream share one playback reader. */
final class CanyonAudio {
    private static Capture shared;
    private final Context context;
    private Capture capture;
    private boolean frameRateAudio;

    CanyonAudio(Context context) {
        this.context = context.getApplicationContext();
    }

    static synchronized void refreshSource() {
        if (shared != null) shared.schedule(0);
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
        private static final int PLAYBACK_RATE = 48_000;
        private static final int RECORD_BUFFER_BYTES = 16_384;
        private final Context context;
        private final HandlerThread thread = new HandlerThread("Canyon audio");
        private final Handler handler;
        private final CanyonSpectrum spectrum = new CanyonSpectrum();
        private final MusicSnapshots history = new MusicSnapshots();
        private final float[] next = new float[MusicBands.SNAPSHOT_SIZE];
        private int users, fastUsers;
        private Visualizer effect;
        private MediaProjection projection;
        private AudioRecord recorder;
        private short[] stereo, mono;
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
            boolean idle;
            synchronized (CanyonAudio.class) {
                idle = users == 0;
                if (idle) shared = null;
            }
            if (idle) {
                closeInput();
                thread.quitSafely();
                return;
            }
            int delay = 5000;
            MediaProjection source = PlaybackCaptureService.projection();
            try {
                if (projection != source) {
                    closeInput();
                    projection = source;
                    reportedFailure = false;
                    retryDelay = 250;
                }
                if (effect != null || recorder != null
                        || context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    if (source != null && Build.VERSION.SDK_INT >= 29) {
                        if (recorder == null) openRecorder(source);
                        int count = recorder.read(stereo, 0, stereo.length, AudioRecord.READ_NON_BLOCKING);
                        if (count < 0) throw new IllegalStateException("Playback capture read returned " + count);
                        if (count > 0) {
                            CanyonSpectrum.playbackWaveform(stereo, count, mono, samples);
                            submitLevels();
                        }
                    } else {
                        if (effect == null) openEffect();
                        // Android can report a successful, silent read after another client disables the effect.
                        if (!effect.getEnabled()) throw new IllegalStateException("Playback visualizer was disabled");
                        int status = effect.getWaveForm(samples);
                        if (status != Visualizer.SUCCESS)
                            throw new IllegalStateException("Waveform read returned " + status);
                        submitLevels();
                    }
                    reportedFailure = false;
                    retryDelay = 250;
                    delay = 33;
                }
            } catch (RuntimeException | LinkageError unavailable) {
                if (!reportedFailure) Log.i("CanyonAudio", "Playback levels unavailable", unavailable);
                reportedFailure = true;
                closeInput();
                delay = retryDelay;
                retryDelay = Math.min(5000, retryDelay * 2);
            }
            synchronized (CanyonAudio.class) {
                // The add-on samples its layer inputs on a 60 Hz clock.
                if (users == 0 || PlaybackCaptureService.projection() != source) schedule(0);
                else schedule(delay == 33 && fastUsers > 0 ? 16 : delay);
            }
        }

        private void submitLevels() {
            spectrum.analyze(samples, sampleRate, next);
            history.record(System.nanoTime(), next);
            if (!reportedSignal) for (float band : next) {
                if (band > .01f) {
                    Log.d("CanyonAudio", recorder != null
                            ? "Receiving music levels from playback capture" : "Receiving music levels");
                    reportedSignal = true;
                    break;
                }
            }
        }

        @RequiresApi(29)
        private void openRecorder(MediaProjection source) {
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                throw new SecurityException("Playback audio permission was revoked");
            AudioPlaybackCaptureConfiguration capture = new AudioPlaybackCaptureConfiguration.Builder(source)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build();
            AudioFormat format = new AudioFormat.Builder().setSampleRate(PLAYBACK_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build();
            int minimum = AudioRecord.getMinBufferSize(PLAYBACK_RATE, AudioFormat.CHANNEL_IN_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT);
            recorder = new AudioRecord.Builder().setAudioFormat(format)
                    .setBufferSizeInBytes(Math.max(minimum, RECORD_BUFFER_BYTES))
                    .setAudioPlaybackCaptureConfig(capture).build();
            stereo = new short[recorder.getBufferSizeInFrames() * 2];
            mono = new short[CanyonSpectrum.WINDOW_SIZE];
            samples = new byte[mono.length];
            sampleRate = recorder.getSampleRate();
            recorder.startRecording();
            if (recorder.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING)
                throw new IllegalStateException("Playback capture did not start");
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

        private void closeInput() {
            if (recorder != null) {
                try {
                    recorder.release();
                } catch (RuntimeException unavailable) {
                    Log.i("CanyonAudio", "Could not release playback capture", unavailable);
                }
                recorder = null;
                stereo = mono = null;
            }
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
