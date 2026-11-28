// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.nio.FloatBuffer;

public final class ConsciousFlockCheck {
    public static void main(String[] args) {
        float[] quiet = run(60, false), playing = run(60, true);
        float[] slow = run(30, true), fast = run(120, true);
        float difference = 0;
        for (int i = 0; i < playing.length; i++) {
            assert Float.isFinite(playing[i]) && Math.abs(playing[i]) < 1800;
            assert Math.abs(playing[i]-slow[i]) < .01f && Math.abs(playing[i]-fast[i]) < .01f;
            difference += Math.abs(quiet[i]-playing[i]);
        }
        assert difference / playing.length > 10 : "The flocks should travel differently with music";
    }

    private static float[] run(int fps, boolean music) {
        ConsciousFlock flock = new ConsciousFlock();
        MusicBands bands = new MusicBands();
        if (music) { bands.bass = .82f; bands.mids = .7f; bands.highs = .5f; }
        for (int i = 0; i < 8*fps; i++) flock.advance(1f/fps,bands);
        FloatBuffer buf = FloatBuffer.allocate(2*ConsciousFlock.VISIBLE*(1 + ConsciousFlock.HISTORY));
        flock.writeTracks(buf);
        return buf.array();
    }
}
