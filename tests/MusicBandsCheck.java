// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.util.Arrays;

public final class MusicBandsCheck {
    public static void main(String[] args) {
        CanyonSpectrum analyzer = new CanyonSpectrum();
        byte[] samples = new byte[512];
        float[] bands = new float[128];
        int[] notes = {94, 1500, 9000};
        for (int i = 0; i < notes.length; i++) {
            for (int j = 0; j < samples.length; j++)
                samples[j] = (byte) (128 + Math.round(96 * Math.sin(j * 2 * Math.PI * notes[i] / 48_000)));
            analyzer.analyze(samples, 48_000, bands);
            MusicBands motion = new MusicBands();
            motion.advance(1, bands);
            float[] level = {motion.bass, motion.mids, motion.highs};
            assert level[i] > .6f : notes[i] + " Hz peak " + level[i];
            for (int j = 0; j < level.length; j++)
                if (i != j) assert level[j] < level[i] * .7f : notes[i] + " Hz leaked to band " + j;
        }

        Arrays.fill(bands, 30);
        float expected = cycle(30, bands);
        assert Math.abs(cycle(60, bands) - expected) < 1e-6;
        assert Math.abs(cycle(120, bands) - expected) < 1e-6;
        MusicBands silent = new MusicBands();
        silent.advance(0, bands);
        assert silent.bass == 0 && silent.mids == 0 && silent.highs == 0;
        silent.advance(1, new float[0]);
        assert silent.bass == 0 && silent.mids == 0 && silent.highs == 0;

        float[] extended = new float[MusicBands.SNAPSHOT_SIZE];
        analyzer.analyze(samples, 48_000, extended);
        analyzer.analyze(samples, 48_000, bands);
        assert Arrays.equals(bands, Arrays.copyOf(extended, bands.length));
        float[] bins = new float[256];
        bins[7] = 1f / 512; // The last K band overlaps the first B band.
        bins[23] = 11f / 512;
        bins[249] = 1; // Last bin of S7.
        MusicBands.measure(bins, extended);
        silent.advance(1, extended);
        assert Math.abs(silent.input(MusicBands.K, 7) - .35f / 3) < 1e-6;
        assert Math.abs(silent.input(MusicBands.B, 0) - .45f / 3) < 1e-6;
        assert Math.abs(silent.input(MusicBands.H, 7) - 1f / 3) < 1e-6;
        assert silent.input(MusicBands.S, 6) == 0 && silent.input(MusicBands.S, 7) == 1;
        silent.advance(1, null);
        assert silent.input(MusicBands.S, 7) == 0;
        MusicSnapshots history = new MusicSnapshots();
        Arrays.fill(extended, 0);
        for (int ms = 1; ms <= 116; ms++) {
            extended[MusicBands.CANYON_LEVELS + 2] = ms == 8 ? 1 : 0;
            history.record(ms * 1_000_000L, extended);
        }
        silent.sampleInputs(history, 0, 100_000_000L);
        assert silent.input(MusicBands.K, 2) == 1 : "Keep an early beat during a slow frame at the fastest poll rate";
        checkFrameWindows();
    }

    private static void checkFrameWindows() {
        MusicSnapshots history = new MusicSnapshots();
        float[] bands = new float[MusicBands.SNAPSHOT_SIZE];
        history.record(1_000_000L, bands);
        // The 16.67 ms callback is late enough that the 17 ms note has already arrived.
        bands[92] = 1;
        history.record(17_000_000L, bands);
        assert history.readFrame(0, 16_666_667L, bands) && bands[92] == 0 : "Note appeared a frame early";
        bands[92] = 0;
        history.record(33_000_000L, bands);
        assert history.readFrame(16_666_667L, 33_333_333L, bands) && bands[92] == 1 : "Lost the short note";
        assert history.readFrame(33_333_333L, 50_000_000L, bands) && bands[92] == 0 : "Repeated the note";
        assert history.readFrame(Long.MIN_VALUE, 50_000_000L, bands) && bands[92] == 0 : "Replayed on startup";
        assert history.readFrame(0, 150_000_000L, bands) && bands[92] == 0 : "Replayed after a pause";
        assert !history.readFrame(0, 300_000_000L, bands) : "Held an expired sample";

        // A live stall still simulates its final 100 ms. Keep just that part of the audio.
        bands[91] = 1;
        history.record(80_000_000L, bands);
        bands[91] = 0;
        history.record(95_000_000L, bands);
        assert history.readFrame(0, 150_000_000L, bands) && bands[91] == 1 && bands[92] == 0
                : "Peak window disagrees with the simulation after a stall";
        assert history.readFrame(Long.MIN_VALUE, 150_000_000L, bands) && bands[91] == 0 : "Replayed on startup";
    }

    private static float cycle(int fps, float[] bands) {
        MusicBands motion = new MusicBands();
        for (int i = 0; i < fps / 2; i++) motion.advance(1f / fps, bands);
        assert motion.bass > .99f && motion.bass <= 1;
        assert motion.mids == motion.bass && motion.highs == motion.bass;
        for (int i = 0; i < fps / 2; i++) motion.advance(1f / fps, null);
        float tail = motion.bass;
        assert tail > .1f && tail < .2f && motion.mids == tail && motion.highs == tail;
        motion.advance(5, new float[128]);
        assert motion.bass < .001f && motion.mids < .001f && motion.highs < .001f;
        return tail;
    }
}
