// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.util.Arrays;

/** Playback levels for the music scenes. Filaments keeps its three smoothed bands. */
final class MusicBands {
    static final int K = 0, B = 1, H = 2, S = 3;
    static final int CANYON_LEVELS = 128, INPUTS = 32, SNAPSHOT_SIZE = CANYON_LEVELS + INPUTS;
    private static final int[] FIRST_BIN = {0, 7, 15, 25};
    // The PS3 scales each width by its detector's fraction of 256 bins, clamps to one,
    // then truncates each width before advancing to the next band.
    private static final int[][] WIDTHS = {
            {1, 1, 1, 1, 1, 1, 1, 3}, {1, 1, 1, 1, 1, 1, 1, 2},
            {1, 1, 1, 1, 1, 1, 1, 2}, {2, 4, 4, 7, 10, 28, 53, 117}
    };
    private static final float[] GAINS = {.35f, .45f, .5f, .6f};
    private final float[] inputs = new float[INPUTS];
    private final float[] tickSpectrum = new float[CANYON_LEVELS];
    private final float[] priorSpectrum = new float[CANYON_LEVELS];
    private long lastFrameNs = Long.MIN_VALUE, originNs, ticks;
    private float tickBass, tickMids, tickHighs;
    float bass, mids, highs;
    boolean heldInput;

    float input(int detector, int band) { return inputs[8 * detector + band]; }

    void sampleInputs(MusicSnapshots history, long afterNs, long timeNs) {
        long latest = history.readPeakTime(afterNs, timeNs, CANYON_LEVELS, inputs);
        heldInput = latest != Long.MIN_VALUE && latest <= afterNs;
    }

    static void measure(float[] magnitudes, float[] output) {
        int out = CANYON_LEVELS;
        for (int detector = 0; detector < WIDTHS.length; detector++) {
            int bin = FIRST_BIN[detector];
            for (int width : WIDTHS[detector]) {
                int end = bin + width;
                float peak = 0;
                while (bin < end) peak = Math.max(peak, magnitudes[bin++]);
                // Canyon normalizes its FFT by 512. The add-on compares unscaled magnitudes.
                peak *= 512;
                if (peak > 1) peak = 1 + .1f * (peak - 1);
                output[out++] = Math.min(1, peak * GAINS[detector] / 3);
            }
        }
    }

    void advance(float seconds, float[] spectrum) {
        if (!(seconds > 0)) return;
        heldInput = false;
        if (spectrum != null && spectrum.length >= SNAPSHOT_SIZE)
            System.arraycopy(spectrum, CANYON_LEVELS, inputs, 0, INPUTS);
        else Arrays.fill(inputs, 0);
        if (spectrum == null || spectrum.length < CANYON_LEVELS) smooth(seconds, 0, 0, 0);
        else smooth(seconds, peak(spectrum, 64, 69), peak(spectrum, 69, 92), peak(spectrum, 92, 128));
    }

    // Measure peaks on the same 60 Hz grid at every display rate. An intermediate
    // frame previews the open tick without applying its attack a second time.
    void advanceFilaments(MusicSnapshots history, long previousNs, long nowNs) {
        long start = Math.max(previousNs, nowNs - 100_000_000L);
        if (lastFrameNs != start) {
            originNs = start;
            ticks = 0;
        } else {
            bass = tickBass;
            mids = tickMids;
            highs = tickHighs;
        }
        lastFrameNs = nowNs;
        long after = originNs + Math.round(ticks * 1e9 / 60);
        while (true) {
            long end = originNs + Math.round((ticks + 1) * 1e9 / 60);
            if (end > nowNs) break;
            filamentStep(history, after, end, false);
            after = end;
            ticks++;
        }
        tickBass = bass;
        tickMids = mids;
        tickHighs = highs;
        if (nowNs > after) filamentStep(history, after, nowNs, true);
    }

    private void filamentStep(MusicSnapshots history, long after, long end, boolean preview) {
        long first = history.readPeakStart(after, end, 0, tickSpectrum);
        float low = peak(tickSpectrum, 64, 69);    // Through 370 Hz
        float mid = peak(tickSpectrum, 69, 92);    // Through 3.75 kHz
        float high = peak(tickSpectrum, 92, 128);
        boolean held = first <= after;
        // Reuse the scratch buffer for the last reading before this tick.
        long last = held ? first : history.readPeakTime(after, after, 0, tickSpectrum);
        if (last == Long.MIN_VALUE || (held && !preview)) {
            smooth((end - after) * 1e-9f, low, mid, high);
            return;
        }
        history.read(last - 1, 0, priorSpectrum);
        float heldLow = carry(bass, low, held, 64, 69);
        float heldMid = carry(mids, mid, held, 69, 92);
        float heldHigh = carry(highs, high, held, 92, 128);
        // Finish a sustained attack up to the quiet packet. Starting release
        // at the tick boundary would undo motion already shown in a preview.
        if (held || heldLow != low || heldMid != mid || heldHigh != high) {
            long until = held ? end : first;
            smooth((until - after) * 1e-9f, heldLow, heldMid, heldHigh);
            after = until;
        }
        if (end > after) smooth((end - after) * 1e-9f, low, mid, high);
    }

    private float carry(float level, float target, boolean held, int start, int end) {
        // Only continue the part present in two consecutive packets.
        float sustained = Math.min(peak(tickSpectrum, start, end), peak(priorSpectrum, start, end));
        if (held) return Math.min(target, Math.max(level, sustained));
        return sustained > level ? Math.max(target, sustained) : target;
    }

    private void smooth(float seconds, float low, float mid, float high) {
        float attack = (float) -Math.expm1(-seconds / .055);
        float release = (float) -Math.expm1(-seconds / .28);
        bass += (low - bass) * (low > bass ? attack : release);
        mids += (mid - mids) * (mid > mids ? attack : release);
        highs += (high - highs) * (high > highs ? attack : release);
    }

    // Use the upper edges and the matching left-channel edges on stereo input.
    private static float peak(float[] spectrum, int start, int end) {
        float loudest = 0;
        for (int i = start; i < end; i++) {
            if (spectrum[i] > loudest) loudest = spectrum[i];
            // Lower edges 1..63 correspond to upper edges 64..126. Skip DC.
            if (i < 127 && spectrum[i - 63] > loudest) loudest = spectrum[i - 63];
        }
        // A strong midrange tone measures around 1.7 in the analyzer's log units.
        return Math.min(1, loudest / 1.75f);
    }
}
