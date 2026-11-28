// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

public final class OdysseyMotionCheck {
    public static void main(String[] args) {
        OdysseyMotion reference = ramp(60);
        for (int fps : new int[]{30, 90, 120}) {
            OdysseyMotion comparison = ramp(fps);
            assert reference.tick == comparison.tick;
            for (int i = 0; i < reference.history.length; i++)
                assert Math.abs(reference.history[i] - comparison.history[i]) < .00001f;
        }
        int born = (reference.tick & (OdysseyMotion.SAMPLES - 1)) * 3;
        float bass = reference.history[born];
        MusicBands quiet = new MusicBands();
        reference.advance(.1f, quiet);
        assert reference.history[born] == bass && bass > .99f : "Old strips changed with new audio";
        for (int i = 0; i < 60; i++) reference.advance(.1f, quiet);
        for (float sample : reference.history) assert sample == 0 : "Expired birth sample survived";
    }

    private static OdysseyMotion ramp(int fps) {
        OdysseyMotion motion = new OdysseyMotion();
        MusicBands bands = new MusicBands();
        for (int i = 1; i <= 8 * fps; i++) {
            bands.bass = (float) i / (8 * fps);
            bands.mids = .5f * bands.bass;
            bands.highs = .25f * bands.bass;
            motion.advance(1f / fps, bands);
        }
        return motion;
    }
}
