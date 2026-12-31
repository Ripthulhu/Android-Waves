// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** Tracks the frame in this surface's trail buffer and the preset's 60 Hz sampling clock. */
final class CanyonFeedback {
    final float[] matrix = new float[4];
    float frames;
    private float frameWidth = 1;
    private double sceneSeconds = Double.NaN;
    private final double[] intervals = new double[6];
    private int nextInterval, intervalCount;
    private float backgroundGain, terrainGain, tiltX, tiltY;

    boolean updateView(double time, float background, float terrain, float horizontal, float vertical) {
        // Both surfaces follow the same terrain clock, even when only the other surface advances it.
        double elapsed = time - sceneSeconds;
        frames = trailFrames(elapsed);
        boolean changed = sceneSeconds != time || backgroundGain != background || terrainGain != terrain
                || tiltX != horizontal || tiltY != vertical;
        sceneSeconds = time;
        backgroundGain = background;
        terrainGain = terrain;
        tiltX = horizontal;
        tiltY = vertical;
        return changed;
    }

    // Blue and Voyage rotate a single prior image. One late draw otherwise
    // swings the entire reflection out and back. Estimate only the trail's
    // cadence, trimming one long and one short interval from the recent draws.
    private float trailFrames(double elapsed) {
        if (elapsed == 0) return 0;
        // One missed draw at the 30 fps cap spans 66.7 ms. Allow that outlier
        // only on a slow cadence, keeping the normal cutoff on faster surfaces.
        boolean slow = intervalCount >= 2 && intervals[(nextInterval + intervals.length - 1) % intervals.length] >= .025;
        if (!(elapsed > 0 && elapsed <= (slow ? .075 : .05))) {
            nextInterval = intervalCount = 0;
            return elapsed > 0 && elapsed <= .25 ? (float) (elapsed * 60) : 0;
        }
        intervals[nextInterval] = elapsed;
        nextInterval = (nextInterval + 1) % intervals.length;
        if (intervalCount < intervals.length) intervalCount++;
        if (intervalCount < 3) return (float) (elapsed * 60);
        double low = elapsed, high = elapsed, sum = 0;
        for (int i = 0; i < intervalCount; i++) {
            low = Math.min(low, intervals[i]);
            high = Math.max(high, intervals[i]);
            sum += intervals[i];
        }
        return (float) ((sum - low - high) * 60 / (intervalCount - 2));
    }

    void reset() { setTransform(1, 0, 0, 1); }

    float retention(float perTick, boolean hasHistory) {
        return hasHistory && frames > 0 && perTick > 0 ? (float) Math.pow(perTick, frames) : 0;
    }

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
        double cos = Math.cos(angle), sin = Math.sin(angle);
        double a = cos*scaleX, b = -sin*scaleY, c = sin*scaleX, d = cos*scaleY;
        if (frames == 1) {
            setTransform(a, c, b, d);
            return;
        }

        int ticks = (int) frames;
        double t = frames - ticks;
        double xx = 1, xy = 0, yx = 0, yy = 1;
        if (t > 0) {
            // Use the same power of the whole rotation × scale matrix A at every subframe.
            // By Cayley-Hamilton A^t = u I + v A. Its eigenvalues are m ± sqrt(m² - r²).
            double r = Math.sqrt(scaleX * scaleY), m = .5 * (a + d);
            // Near m = -r even the square root can magnify a tiny change of preset.
            // Widen the transition for unequal scales (arithmetic vs geometric mean).
            double margin = Math.max(.1 * r, .5 * (scaleX + scaleY) - r);
            double weight = Math.abs(angle) > Math.PI ? 0 : Math.max(0, Math.min(1, (m + r) / margin));
            if (weight > 0) {
                double u, v;
                if (t == .5) {
                    v = 1 / Math.sqrt(2 * (m + r));
                    u = r * v;
                } else if (Math.abs(m - r) < 1e-10 * r) {
                    // Repeated positive eigenvalue. Use the derivative in the divided difference.
                    double power = Math.pow(r, t);
                    v = t * power / r;
                    u = (1 - t) * power;
                } else if (m > r) {
                    double high = m + Math.sqrt((m - r) * (m + r)), low = r*r / high;
                    double small = Math.pow(low, t);
                    v = (Math.pow(high, t) - small) / (high - low);
                    u = small - v * low;
                } else {
                    double imag = Math.sqrt((r - m) * (r + m));
                    double turn = t * Math.atan2(imag, m), power = Math.pow(r, t);
                    v = power * Math.sin(turn) / imag;
                    u = power * Math.cos(turn) - m * v;
                }
                xx = u + v*a;
                xy = v*b;
                yx = v*c;
                yy = u + v*d;
            }
            if (weight < 1) {
                // Manual fades can reach two distinct negative eigenvalues (no real square
                // root). Ease into separate rotation and scale before that singularity.
                // This also keeps Volvic's multi-turn rotation unwrapped.
                weight *= weight * (3 - 2 * weight);
                double x = Math.pow(scaleX, t), y = Math.pow(scaleY, t);
                double ct = Math.cos(angle*t), st = Math.sin(angle*t);
                xx = weight*xx + (1 - weight)*ct*x;
                xy = weight*xy - (1 - weight)*st*y;
                yx = weight*yx + (1 - weight)*st*x;
                yy = weight*yy + (1 - weight)*ct*y;
            }
        }
        // A dropped frame can span up to 15 complete ticks. Keep those exact in every fade.
        for (int i = 0; i < ticks; i++) {
            double nextXX = xx*a + xy*c, nextYX = yx*a + yy*c;
            xy = xx*b + xy*d;
            yy = yx*b + yy*d;
            xx = nextXX;
            yx = nextYX;
        }
        setTransform(xx, yx, xy, yy);
    }
}
