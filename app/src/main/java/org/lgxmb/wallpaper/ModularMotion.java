// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.util.Arrays;

/** Each musical onset sends one patch across the panel. A sustained tone holds the gate closed. */
final class ModularMotion {
    static final int CABLES = 12;
    final float[] ages = new float[CABLES];
    private final float[] average = new float[3];
    private final boolean[] gated = new boolean[3];
    private final int[] next = {0, 1, 2};

    ModularMotion() { Arrays.fill(ages, 1.25f); }

    void advance(float dt, MusicBands bands) {
        if (!(dt > 0)) return;
        for (int i = 0; i < ages.length; i++) ages[i] = Math.min(1.25f, ages[i] + dt);
        float follow = (float) -Math.expm1(-dt / .5);
        detect(0, bands.bass, follow);
        detect(1, bands.mids, follow);
        detect(2, bands.highs, follow);
    }

    private void detect(int channel, float level, float follow) {
        float rise = level - average[channel];
        average[channel] += follow * rise;
        if (rise <= .015f) gated[channel] = false;
        if (!gated[channel] && level > .13f && rise > .065f) {
            gated[channel] = true;
            int slot = next[channel];
            if (ages[slot] >= 1f) {
                ages[slot] = 0;
                next[channel] = (slot + 3) % CABLES;
            }
        }
    }
}
