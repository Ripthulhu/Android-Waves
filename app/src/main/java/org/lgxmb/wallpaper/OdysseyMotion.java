// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** Birth intensities carried down the tunnel by the rays, pulse rows and ribbons. */
final class OdysseyMotion {
    static final int SAMPLES = 128;
    final float[] history = new float[SAMPLES * 3];
    int tick = SAMPLES;
    double fraction;
    private float previousBass, previousMids, previousHighs;

    void advance(float seconds, MusicBands bands) {
        if (!(seconds > 0)) return;
        double ticks = seconds * 24.0;
        double end = fraction + ticks;
        int crossed = (int) end;
        for (int i = 1; i <= crossed; i++) {
            float t = (float) ((i - fraction) / ticks);
            int slot = (++tick & (SAMPLES - 1)) * 3;
            history[slot] = previousBass + t * (bands.bass - previousBass);
            history[slot + 1] = previousMids + t * (bands.mids - previousMids);
            history[slot + 2] = previousHighs + t * (bands.highs - previousHighs);
        }
        fraction = end - crossed;
        previousBass = bands.bass;
        previousMids = bands.mids;
        previousHighs = bands.highs;
    }
}
