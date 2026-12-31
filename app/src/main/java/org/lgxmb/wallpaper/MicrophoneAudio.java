// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.media.AudioRouting;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Private to one explicitly opened fullscreen microphone session. */
final class MicrophoneAudio {
    // Finish releasing the previous recorder before starting another after a quick focus change.
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(0, 1, 5, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(), task -> new Thread(task, "Waves microphone"));
    private final Context context;
    private final Handler mainHandler;
    private final Runnable onFailure;
    private final MusicSnapshots history = new MusicSnapshots();
    private volatile CountDownLatch session;
    private int boostDb;
    private volatile float gain = 1;

    MicrophoneAudio(Context context, Handler mainHandler, Runnable onFailure) {
        this.context = context.getApplicationContext();
        this.mainHandler = mainHandler;
        this.onFailure = onFailure;
    }

    synchronized void start(int responseBoostDb) {
        if (responseBoostDb != boostDb) {
            boostDb = responseBoostDb;
            gain = (float) Math.pow(10, boostDb / 20.0);
        }
        if (session != null) return;
        CountDownLatch stop = new CountDownLatch(1);
        session = stop;
        WORKER.execute(() -> capture(stop));
    }

    synchronized void stop() {
        CountDownLatch stop = session;
        if (stop == null) return;
        session = null;
        stop.countDown();
        history.clear();
    }

    boolean snapshot(long previousFrameNs, long frameNs, float[] output) {
        return history.readFrame(previousFrameNs, frameNs, output);
    }

    MusicSnapshots history() { return history; }

    @SuppressLint("MissingPermission") // The activity requests RECORD_AUDIO before showing this session.
    private void capture(CountDownLatch stop) {
        if (session != stop) return;
        AudioRecord record = null;
        AtomicBoolean checkRoute = new AtomicBoolean(true);
        AudioRouting.OnRoutingChangedListener routing = ignored -> checkRoute.set(true);
        try {
            AudioManager audioManager = context.getSystemService(AudioManager.class);
            if (audioManager.isMicrophoneMute()) throw new IllegalStateException("Phone microphone is muted");
            // Builder defaults to mono PCM16 at the device's preferred rate.
            record = new AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.MIC).build();
            for (AudioDeviceInfo device : audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
                if (device.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC && record.setPreferredDevice(device)) break;
            }
            record.addOnRoutingChangedListener(routing, null);
            if (session != stop) return;
            record.startRecording();
            if (session != stop) return;
            if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING)
                throw new IllegalStateException("Phone microphone did not start");

            int rate = record.getSampleRate();
            short[] samples = new short[Math.max(128, rate / 60)];
            float[] levels = new float[MusicBands.SNAPSHOT_SIZE];
            CanyonSpectrum spectrum = new CanyonSpectrum();
            int filled = 0;
            long nextMuteCheck = 0;
            while (session == stop) {
                int count = record.read(samples, filled, samples.length - filled, AudioRecord.READ_NON_BLOCKING);
                if (count < 0) throw new IllegalStateException("Microphone read returned " + count);
                filled += count;
                if (filled < samples.length) {
                    // Sleep until the missing samples are due. Focus loss wakes this wait immediately.
                    long waitNs = (samples.length - filled) * 1_000_000_000L / rate;
                    if (stop.await(Math.max(2_000_000L, waitNs), TimeUnit.NANOSECONDS)) return;
                    continue;
                }
                if (checkRoute.getAndSet(false)) {
                    AudioDeviceInfo routed = record.getRoutedDevice();
                    if (routed == null || routed.getType() != AudioDeviceInfo.TYPE_BUILTIN_MIC)
                        throw new IllegalStateException("Phone microphone unavailable on this route");
                }
                if (isDigitalSilence(samples)) {
                    // A client silenced by Android keeps receiving successful reads of zero PCM.
                    long now = SystemClock.elapsedRealtime();
                    if (now >= nextMuteCheck) {
                        if (isInputMuted(audioManager, record)) throw new IllegalStateException("Phone microphone is silenced");
                        nextMuteCheck = now + 1000;
                    }
                    Arrays.fill(levels, 0);
                } else {
                    spectrum.analyze(samples, rate, levels, true, gain);
                }
                synchronized (this) {
                    if (session == stop) history.record(System.nanoTime(), levels);
                }
                filled = 0;
            }
        } catch (InterruptedException | RuntimeException unavailable) {
            if (unavailable instanceof InterruptedException) Thread.currentThread().interrupt();
            if (session == stop) {
                Log.i("MicrophoneAudio", "Phone microphone unavailable", unavailable);
                mainHandler.post(() -> {
                    if (session == stop) onFailure.run();
                });
            }
        } finally {
            if (record != null) {
                try {
                    record.removeOnRoutingChangedListener(routing);
                } finally {
                    record.release(); // Also stops capture.
                }
            }
        }
    }

    private static boolean isInputMuted(AudioManager audioManager, AudioRecord record) {
        if (audioManager.isMicrophoneMute()) return true;
        if (Build.VERSION.SDK_INT < 29) return false;
        AudioRecordingConfiguration config = record.getActiveRecordingConfiguration();
        return config != null && config.isClientSilenced();
    }

    private static boolean isDigitalSilence(short[] samples) {
        for (short sample : samples) if (sample != 0) return false;
        return true;
    }
}
