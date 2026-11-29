// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.nio.FloatBuffer;

public final class ConsciousFlockCheck {
    public static void main(String[] args) {
        float[] quiet = run(60, false), playing = run(60, true);
        float[] slow = run(30, true), fast = run(120, true);
        float difference = 0;
        int onScreen = 0;
        for (int i = 0; i < playing.length; i++) {
            assert Float.isFinite(playing[i]);
            assert Math.abs(playing[i]-slow[i]) < .01f && Math.abs(playing[i]-fast[i]) < .01f;
            difference += Math.abs(quiet[i]-playing[i]);
        }
        // Individual members can follow the figure eight beyond the edges.
        for (int i = 0; i < playing.length; i += ConsciousFlock.STAMP_FLOATS) {
            if (Math.abs(playing[i]) <= 960 && Math.abs(playing[i+1]) <= 540) onScreen++;
        }
        assert onScreen > 0;
        assert difference / playing.length > 10 : "The flocks should travel differently with music";
        for (int preset = 0; preset < 6; preset++) {
            ConsciousFlock flock = new ConsciousFlock();
            flock.setVariant(preset);
            flock.advance(1f/60, new MusicBands());
            assert flock.variant == preset;
            for (float channel : flock.pigments) assert channel >= 0 && channel <= 1;
        }
        ConsciousFlock paint = new ConsciousFlock();
        MusicBands quietBands = new MusicBands();
        while (paint.ticks < 6000 && paint.clearAlpha(paint.ticks) < .999f)
            paint.advance(1f/60,quietBands);
        assert paint.clearAlpha(paint.ticks) >= .999f : "Expected an authored canvas wipe";
        assert paint.replayStart() == paint.ticks : "Surface handoff replayed already erased paint";
        paint.setVariant(1);
        assert paint.oldestStamp() > paint.ticks : "A preset change replayed another preset's ink";
    }

    private static float[] run(int fps, boolean music) {
        ConsciousFlock flock = new ConsciousFlock();
        MusicBands bands = new MusicBands();
        if (music) {
            float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
            java.util.Arrays.fill(signal, 0.8f);
            for (int i = 0; i < 60; i++) bands.advance(1f/60, signal);
        }
        for (int i = 0; i < 8*fps; i++) flock.advance(1f/fps,bands);
        int count = ConsciousFlock.VISIBLE*ConsciousFlock.STAMP_FLOATS;
        FloatBuffer buf = FloatBuffer.allocate(count);
        flock.writeStamps(buf,flock.ticks);
        return buf.array();
    }
}
