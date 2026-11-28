// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.util.Random;

/** Camera and shot clock shared by both wallpaper surfaces and the screensaver. */
final class GaiaFlight {
    // The rate converts elapsed seconds into units on the shot's camera clock.
    record Shot(float duration, float rate, float sunYaw, float sunPitch, boolean followSun, float[][] poses) {}

    private final int[] order = new int[GaiaPaths.SHOTS.length];
    private final Random random = new Random();
    private int cursor;
    private double phase;
    private boolean hasCut;

    GaiaFlight() {
        for (int i = 0; i < order.length; i++) order[i] = i;
        shuffle(-1);
    }

    Shot shot() { return GaiaPaths.SHOTS[order[cursor]]; }

    void advance(double elapsed) {
        phase += elapsed * shot().rate;
        while (phase >= shot().duration) {
            double overrun = (phase - shot().duration) / shot().rate;
            int previous = order[cursor];
            if (++cursor == order.length) shuffle(previous);
            phase = overrun * shot().rate;
            hasCut = true;
        }
    }

    float visibility() {
        float distance = (float) (shot().duration - phase);
        // The wallpaper already crossfades into Gaia on music start.
        if (hasCut) distance = Math.min(distance, (float) phase);
        // The lens cut happens inside the blackout. The fade runs on the shot clock.
        float x = Math.max(0, Math.min(1, (distance - .4f) / 1.6f));
        return x * x * (3 - 2 * x);
    }

    void pose(float[] out) {
        float[][] poses = shot().poses;
        double position = phase / shot().duration * (poses.length - 1);
        int i = Math.min(poses.length - 2, (int) position);
        float t = (float) (position - i);
        float[] a = poses[Math.max(0, i - 1)], b = poses[i];
        float[] c = poses[i + 1], d = poses[Math.min(poses.length - 1, i + 2)];
        for (int axis = 0; axis < out.length; axis++) {
            // Cubic interpolation keeps the angular velocity continuous between poses.
            float before = .5f * (c[axis] - a[axis]), after = .5f * (d[axis] - b[axis]);
            out[axis] = b[axis] + t * (before + t * (3 * (c[axis] - b[axis]) - 2 * before - after
                    + t * (2 * (b[axis] - c[axis]) + before + after)));
        }
    }

    private void shuffle(int previous) {
        for (int i = order.length - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            int value = order[i];
            order[i] = order[j];
            order[j] = value;
        }
        if (order[0] == previous) {
            order[0] = order[1];
            order[1] = previous;
        }
        cursor = 0;
    }
}
