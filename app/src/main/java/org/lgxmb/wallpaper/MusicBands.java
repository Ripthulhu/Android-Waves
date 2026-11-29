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
    float bass, mids, highs;

    float input(int detector, int band) { return inputs[8 * detector + band]; }

    void sampleInputs(MusicSnapshots history, long afterNs, long timeNs) {
        history.readPeaks(afterNs, timeNs, CANYON_LEVELS, inputs);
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
        if (spectrum != null && spectrum.length >= SNAPSHOT_SIZE)
            System.arraycopy(spectrum, CANYON_LEVELS, inputs, 0, INPUTS);
        else Arrays.fill(inputs, 0);
        float low = 0, mid = 0, high = 0;
        if (spectrum != null && spectrum.length >= 128) {
            // The second half holds the upper edges of 64 bands in ascending frequency.
            // The first half repeats those samples one bin later and includes DC.
            low = peak(spectrum, 64, 69);    // Through 370 Hz
            mid = peak(spectrum, 69, 92);    // Through 3.75 kHz
            high = peak(spectrum, 92, 128);
        }
        float attack = (float) -Math.expm1(-seconds / .055);
        float release = (float) -Math.expm1(-seconds / .28);
        bass += (low - bass) * (low > bass ? attack : release);
        mids += (mid - mids) * (mid > mids ? attack : release);
        highs += (high - highs) * (high > highs ? attack : release);
    }

    private static float peak(float[] spectrum, int start, int end) {
        float loudest = 0;
        for (int i = start; i < end; i++) {
            if (spectrum[i] > loudest) loudest = spectrum[i];
        }
        // A strong midrange tone measures around 1.7 in the analyzer's log units.
        return Math.min(1, loudest / 1.75f);
    }
}
