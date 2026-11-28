// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** Smoothed bass, midrange and treble from the shared playback spectrum. */
final class MusicBands {
    float bass, mids, highs;

    void advance(float seconds, float[] spectrum) {
        if (!(seconds > 0)) return;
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
