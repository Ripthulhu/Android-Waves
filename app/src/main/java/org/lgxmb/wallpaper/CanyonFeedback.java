// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** Tracks the frame in this surface's trail buffer and the preset's 60 Hz sampling clock. */
final class CanyonFeedback {
    final float[] matrix = new float[4];
    private double phase;
    private long frame = Long.MIN_VALUE;
    private float backgroundGain, terrainGain, tiltX, tiltY;

    boolean updateView(long stamp, float background, float terrain, float horizontal, float vertical) {
        boolean changed = frame != stamp || backgroundGain != background || terrainGain != terrain
                || tiltX != horizontal || tiltY != vertical;
        frame = stamp;
        backgroundGain = background;
        terrainGain = terrain;
        tiltX = horizontal;
        tiltY = vertical;
        return changed;
    }

    void reset() { phase = 0; }

    void advance(double scaleX, double scaleY, double angle, double frames) {
        double xx = 1, xy = 0, yx = 0, yy = 1;
        while (frames > 0) {
            double step = Math.min(frames, 1 - phase);
            double end = phase + step;
            // Between phases a and b, use R(1-a) scale^(b-a) R(b-1).
            // Adjacent rotations cancel, leaving the exact stock rotation × scale per tick.
            double before = angle * (1 - phase), after = angle * (end - 1);
            double cb = Math.cos(before), sb = Math.sin(before);
            double ca = Math.cos(after), sa = Math.sin(after);
            double x = step == 1 ? scaleX : Math.pow(scaleX, step);
            double y = step == 1 ? scaleY : Math.pow(scaleY, step);
            double a = cb*x*ca - sb*y*sa, b = -cb*x*sa - sb*y*ca;
            double c = sb*x*ca + cb*y*sa, d = -sb*x*sa + cb*y*ca;
            double nextXX = xx*a + xy*c, nextYX = yx*a + yy*c;
            xy = xx*b + xy*d;
            yy = yx*b + yy*d;
            xx = nextXX;
            yx = nextYX;
            phase = end == 1 ? 0 : end;
            frames -= step;
        }
        matrix[0] = (float) xx;
        matrix[1] = (float) yx;
        matrix[2] = (float) xy;
        matrix[3] = (float) yy;
    }
}
