// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** Tracks the frame in this surface's trail buffer and the preset's 60 Hz sampling clock. */
final class CanyonFeedback {
    final float[] matrix = new float[4];
    float frames;
    private float frameWidth = 1;
    private double phase;
    private double sceneSeconds = Double.NaN;
    private float backgroundGain, terrainGain, tiltX, tiltY;

    boolean updateView(double time, float background, float terrain, float horizontal, float vertical) {
        // Both surfaces follow the same terrain clock, even when only the other surface advances it.
        double elapsed = time - sceneSeconds;
        frames = elapsed > 0 && elapsed <= .25 ? (float) (elapsed * 60) : 0;
        boolean changed = sceneSeconds != time || backgroundGain != background || terrainGain != terrain
                || tiltX != horizontal || tiltY != vertical;
        sceneSeconds = time;
        backgroundGain = background;
        terrainGain = terrain;
        tiltX = horizontal;
        tiltY = vertical;
        return changed;
    }

    void reset() { phase = 0; }

    void setViewport(int width, int height) {
        frameWidth = Math.max(1f, 9f * width / (16f * height));
    }

    void setTransform(double xx, double yx, double xy, double yy) {
        // Rotate in the original 16:9 frame, then map the displacement back into the wider texture.
        matrix[0] = (float) xx;
        matrix[1] = (float) (yx * frameWidth);
        matrix[2] = (float) (xy / frameWidth);
        matrix[3] = (float) yy;
    }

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
        setTransform(xx, yx, xy, yy);
    }
}
