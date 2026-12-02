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
import android.os.SystemClock;
import android.util.Log;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

/** Private to one explicitly opened fullscreen microphone session. */
final class MicrophoneAudio {
    private final AudioManager audioManager;
    private final Runnable onFailure;
    private final MusicSnapshots history = new MusicSnapshots();
    private volatile Thread worker;
    private AudioRecord active;
    private int boostDb;
    private volatile float gain = 1;

    MicrophoneAudio(Context context, Runnable onFailure) {
        audioManager = context.getSystemService(AudioManager.class);
        this.onFailure = onFailure;
    }

    synchronized void start(int responseBoostDb) {
        if (responseBoostDb != boostDb) {
            boostDb = responseBoostDb;
            gain = (float) Math.pow(10, boostDb / 20.0);
        }
        if (worker != null) return;
        worker = new Thread(this::capture, "Waves microphone");
        worker.start();
    }

    synchronized void stop() {
        worker = null;
        history.clear();
        if (active == null) return;
        try {
            active.stop(); // Wakes a blocking read. The worker releases the recorder.
        } catch (IllegalStateException unavailable) {
            Log.i("MicrophoneAudio", "Microphone already stopped", unavailable);
        }
        active = null;
    }

    boolean snapshot(long previousFrameNs, float[] output) {
        long now = System.nanoTime();
        if (previousFrameNs < now - 100_000_000L) previousFrameNs = now;
        return history.readPeaks(previousFrameNs, now, 0, output);
    }

    MusicSnapshots history() { return history; }

    @SuppressLint("MissingPermission") // The activity requests RECORD_AUDIO before showing this session.
    private void capture() {
        Thread self = Thread.currentThread();
        AudioRecord record = null;
        AtomicBoolean checkRoute = new AtomicBoolean(true);
        AudioRouting.OnRoutingChangedListener routing = ignored -> checkRoute.set(true);
        try {
            if (audioManager.isMicrophoneMute()) throw new IllegalStateException("Phone microphone is muted");
            // Builder defaults to mono PCM16 at the device's preferred rate.
            record = new AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.MIC).build();
            for (AudioDeviceInfo device : audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
                if (device.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC && record.setPreferredDevice(device)) break;
            }
            record.addOnRoutingChangedListener(routing, null);
            synchronized (this) {
                if (worker != self) return;
                record.startRecording();
                if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING)
                    throw new IllegalStateException("Phone microphone did not start");
                active = record;
            }

            int rate = record.getSampleRate();
            short[] samples = new short[Math.max(128, rate / 60)];
            float[] levels = new float[MusicBands.SNAPSHOT_SIZE];
            CanyonSpectrum spectrum = new CanyonSpectrum();
            int filled = 0;
            long nextMuteCheck = 0;
            while (worker == self) {
                int count = record.read(samples, filled, samples.length - filled, AudioRecord.READ_BLOCKING);
                if (count <= 0) throw new IllegalStateException("Microphone read returned " + count);
                filled += count;
                if (filled < samples.length) continue;
                if (checkRoute.getAndSet(false)) {
                    AudioDeviceInfo routed = record.getRoutedDevice();
                    if (routed == null || routed.getType() != AudioDeviceInfo.TYPE_BUILTIN_MIC)
                        throw new IllegalStateException("Phone microphone unavailable on this route");
                }
                if (isDigitalSilence(samples)) {
                    // A client silenced by Android keeps receiving successful reads of zero PCM.
                    long now = SystemClock.elapsedRealtime();
                    if (now >= nextMuteCheck) {
                        if (isInputMuted(record)) throw new IllegalStateException("Phone microphone is silenced");
                        nextMuteCheck = now + 1000;
                    }
                    Arrays.fill(levels, 0);
                } else {
                    spectrum.analyze(samples, rate, levels, true, gain);
                }
                synchronized (this) {
                    if (worker == self) history.record(System.nanoTime(), levels);
                }
                filled = 0;
            }
        } catch (RuntimeException unavailable) {
            if (worker == self) {
                Log.i("MicrophoneAudio", "Phone microphone unavailable", unavailable);
                onFailure.run();
            }
        } finally {
            synchronized (this) {
                if (active == record) active = null;
            }
            if (record != null) {
                record.removeOnRoutingChangedListener(routing);
                record.release();
            }
        }
    }

    private boolean isInputMuted(AudioRecord record) {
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
