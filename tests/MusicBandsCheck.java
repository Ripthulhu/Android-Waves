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
