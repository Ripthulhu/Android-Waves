// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.util.Random;

/** Camera and shot clock shared by both wallpaper surfaces and the screensaver. */
final class GaiaFlight {
    private static final double TAP_FADE_SECONDS = .65;
    private static final double AUTO_FADE_WINDOW = 2; // Shot clock units, including the dark hold.
    private static final double AUTO_DARK_HOLD = .4;
    // The rate converts elapsed seconds into units on the shot's camera clock.
    record Shot(float duration, float rate, float sunYaw, float sunPitch, boolean followSun, float[][] poses) {}

    private final int[] order = new int[GaiaPaths.SHOTS.length];
    private final Random random = new Random();
    private int cursor;
    private double phase;
    private float initialExposure;
    private double tappedEnd = Double.POSITIVE_INFINITY;
    private double trackEnd = Double.POSITIVE_INFINITY;
    private boolean tappedStart;
    private boolean hasCut;

    GaiaFlight() {
        for (int i = 0; i < order.length; i++) order[i] = i;
        shuffle(-1);
        initialExposure = GaiaPaths.LIGHTS[shotIndex()].exposure();
    }

    int shotIndex() { return order[cursor]; }

    Shot shot() { return GaiaPaths.SHOTS[shotIndex()]; }

    float shotProgress() { return (float) (phase / shot().duration()); }

    static void projection(float verticalDegrees, float aspect, float[] aperture) {
        float reference = (float) Math.tan(Math.toRadians(verticalDegrees) * .5);
        float vertical = reference * Math.max(1, .70f / aspect);
        aperture[0] = vertical * aspect;
        aperture[1] = vertical;
        // Every crop narrower than the original shot can lose the limb, including 4:3.
        aperture[2] = reference * (16f / 9);
    }

    void nextAngle() {
        requestCut(true);
    }

    // A distinct playing item shortens the shot without retiming its camera path.
    void onTrackChanged() {
        requestCut(false);
    }

    private boolean requestCut(boolean tap) {
        // A running fade-out will already switch to the next angle in darkness.
        if (Double.isFinite(tappedEnd) || Double.isFinite(trackEnd)
                || shot().duration - phase < AUTO_FADE_WINDOW) return false;
        // During fade-in, queue one full-length fade-out after the shot reaches full light.
        double tapLength = TAP_FADE_SECONDS * shot().rate;
        double start = phase;
        if (hasCut) start = Math.max(start, tappedStart ? tapLength : AUTO_FADE_WINDOW);
        if (tap) tappedEnd = start + tapLength;
        else trackEnd = start + AUTO_FADE_WINDOW;
        return true;
    }

    // Desktop commands are queued individually. A new cut must not reverse
    // an incoming shot's brightness while it is still fading in.
    boolean tryQueuedAngle() {
        return visibility() >= 1 && requestCut(true);
    }

    private double automaticEnd() { return Math.min(shot().duration, trackEnd); }

    void advance(double elapsed) {
        phase += elapsed * shot().rate;
        while (phase >= Math.min(automaticEnd(), tappedEnd)) {
            double cut = Math.min(automaticEnd(), tappedEnd);
            double overrun = (phase - cut) / shot().rate;
            float outgoingExposure = exposureAt(cut);
            tappedStart = Double.isFinite(tappedEnd);
            tappedEnd = Double.POSITIVE_INFINITY;
            trackEnd = Double.POSITIVE_INFINITY;
            int previous = order[cursor];
            if (++cursor == order.length) shuffle(previous);
            initialExposure = GaiaPaths.clampExposure(shotIndex(), outgoingExposure);
            phase = overrun * shot().rate;
            hasCut = true;
        }
    }

    float exposure() { return exposureAt(phase); }

    private float exposureAt(double shotPhase) {
        float target = GaiaPaths.LIGHTS[shotIndex()].exposure();
        if (initialExposure == target) return target;
        // The stock camera closes 1% of the remaining exposure gap per 60 Hz frame.
        double frames = shotPhase * 60 / shot().rate;
        return (float) (target + (initialExposure - target) * Math.pow(.99, frames));
    }

    float visibility() {
        double distance = automaticEnd() - phase;
        // Automatic cuts use the shot clock. Tap fades use elapsed seconds on either lens.
        if (hasCut && !tappedStart) distance = Math.min(distance, phase);
        double tapLength = TAP_FADE_SECONDS * shot().rate;
        double tapFade = (tappedEnd - phase) / tapLength;
        if (tappedStart) tapFade = Math.min(tapFade, phase / tapLength);
        double autoFade = (distance - AUTO_DARK_HOLD) / (AUTO_FADE_WINDOW - AUTO_DARK_HOLD);
        float x = (float) Math.max(0, Math.min(1, Math.min(autoFade, tapFade)));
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
