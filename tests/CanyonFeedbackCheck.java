package org.lgxmb.wallpaper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class CanyonFeedbackCheck {
    public static void main(String[] args) throws Exception {
        CanyonFeedback wallpaper = new CanyonFeedback();
        assert wallpaper.updateView(10, 1, 1, 0, 0);
        assert !wallpaper.updateView(10, 1, 1, 0, 0);
        assert wallpaper.updateView(11, 1, 1, 0, 0) : "The dream advanced the shared terrain";
        assert wallpaper.updateView(11, .5f, 1, 0, 0) : "Background gain changed during handoff";
        assert wallpaper.updateView(11, .5f, .8f, 0, 0) : "Terrain gain changed during handoff";
        assert wallpaper.updateView(11, .5f, .8f, .3f, 0) : "Camera moved";
        assert !wallpaper.updateView(11, .5f, .8f, .3f, 0);
        CanyonTerrain shared = new CanyonTerrain();
        CanyonFeedback owner = new CanyonFeedback(), preview = new CanyonFeedback();
        owner.updateView(0, 1, 1, 0, 0);
        preview.updateView(0, 1, 1, 0, 0);
        for (int tick = 1; tick <= 20; tick++) {
            shared.advance(1f / 60, 20, 1, 1, null);
            assert owner.updateView(shared.elapsedSeconds, 1, 1, 0, 0) && Math.abs(owner.frames - 1) < 1e-5;
            if (tick % 2 == 0) {
                shared.advance(0, 20, 1, 1, null);
                assert preview.updateView(shared.elapsedSeconds, 1, 1, 0, 0) && Math.abs(preview.frames - 2) < 1e-5
                        : "A 30 Hz observer needs two trail steps from the 60 Hz owner";
                assert !preview.updateView(shared.elapsedSeconds, 1, 1, 0, 0) && preview.frames == 0
                        : "Redrawing a paused scene must preserve the previous image";
            }
        }
        assert preview.updateView(shared.elapsedSeconds + .5, 1, 1, 0, 0) && preview.frames == 0
                : "Discard stale trails when a surface misses a long stretch of animation";
        assert preview.retention(.84f, true) == 0;
        for (int hz : new int[]{30, 60, 90, 120, 144}) {
            checkCadence(hz);
            CanyonFeedback trail = new CanyonFeedback();
            float preset = .84f;
            trail.updateView(0, 1, 1, 0, 0);
            double remaining = 1;
            for (int frame = 1; frame <= hz / 6; frame++) {
                trail.updateView(frame / (double) hz, 1, 1, 0, 0);
                assert trail.retention(preset, false) == 0 : "A new trail must start clean";
                assert trail.retention(0, true) == 0 : "A dry preset must ignore history";
                remaining *= trail.retention(preset, true);
            }
            assert Math.abs(remaining - Math.pow(preset, 10)) < 1e-6 : "Different trail decay at " + hz;
        }
        List<String> rows = Files.readAllLines(Path.of("app/src/main/assets/canyon-presets.csv"));
        for (String row : rows.subList(1, rows.size())) {
            String[] fields = row.split(",");
            double x = Double.parseDouble(fields[36]), y = Double.parseDouble(fields[37]);
            double angle = Double.parseDouble(fields[38]), c = Math.cos(angle), s = Math.sin(angle);
            double[] stock = {c*x, s*x, -s*y, c*y};
            check(x, y, angle, stock, 1);
            check(x, y, angle, stock, .5, .5);
            double[] twice = multiply(stock, stock);
            check(x, y, angle, twice, 2);
            check(x, y, angle, twice, .375, 1.125, .5);
            check(x, y, angle, twice, 2./3, 2./3, 2./3);
            // Twelve 144 Hz frames cover exactly five stock frames.
            double[] intervals = new double[12];
            java.util.Arrays.fill(intervals, 60. / 144);
            double[] five = multiply(multiply(twice, twice), stock);
            check(x, y, angle, five, intervals);
            check(x, y, angle, five, .3125, 2.75, .9375, 1);
            CanyonFeedback trail = new CanyonFeedback();
            trail.advance(x, y, angle, .375);
            trail.advance(x, y, angle, 1);
            for (int i = 0; i < 4; i++)
                assert trail.matrix[i] == (float) stock[i] : "A late frame shifted the next 60 Hz sample";
        }
        // 14:19:48 packet 4001. The old alternating halves sampled x = 1716.661 and 1699.963.
        CanyonFeedback packet = new CanyonFeedback();
        for (int width : new int[]{1920, 2560}) {
            packet.setViewport(width, 1080);
            for (int frame = 0; frame < 8; frame++) {
                packet.advance(.78720933, 1.02460992, Math.atan2(.29370582, .9558959), .5);
                float[] m = packet.matrix;
                double dx = .375 * 1920 / width, dy = -.375;
                assert Math.abs(width * (m[0]*dx + m[2]*dy) - (1708.058 - 960)) < .001;
                assert Math.abs(1080 * (.5 + m[1]*dx + m[3]*dy) - 185.026) < .001;
            }
        }
        check(.25, 1, Math.acos(.8), new double[]{.2, .15, -.6, .8}, .375, .625);
        // Blue 02 → 03 crosses a repeated positive eigenvalue. Manual changes from
        // Voyage 02 and Volvic 04 to Blue 03 also cross the negative branch.
        checkFade(.8, 1.01, .3);
        checkFade(.01, .01, 2.78);
        checkFade(.01, .01, 10.57);
    }

    private static void checkCadence(int hz) {
        CanyonFeedback trail = new CanyonFeedback();
        double step = 1. / hz, time = 0;
        trail.updateView(time, 1, 1, 0, 0);
        for (int i = 1; i <= 24; i++) {
            if (i == 8) continue;
            time = i * step + (i == 16 ? .0005 : 0);
            trail.updateView(time, 1, 1, 0, 0);
            assert Math.abs(trail.frames - step * 60) < 1e-6 : "History jumped at " + hz + " Hz, frame " + i;
            assert Math.abs(trail.retention(.4f, true) - Math.pow(.4, 60 * step)) < 1e-6;
            assert !trail.updateView(time, 1, 1, 0, 0) && trail.frames == 0;
        }
        // A genuine change of refresh rate must replace the old sample interval.
        for (int i = 0; i < 6; i++) trail.updateView(time += 1. / 60, 1, 1, 0, 0);
        assert trail.frames == 1;
        trail.updateView(time += 4. / 60, 1, 1, 0, 0);
        assert trail.frames == 4 : "A 67 ms gap at 60 fps is more than one missed draw";
        for (int i = 0; i < 12; i++) {
            trail.updateView(time += (1 + i % 2) / 144., 1, 1, 0, 0);
            if (i >= 5) assert trail.frames == .625f : "Alternating cadence should average 96 Hz";
        }
        trail.updateView(time += .1, 1, 1, 0, 0);
        assert trail.frames == 6 : "Preserve long missed-frame transforms";
        trail.updateView(time + step, 1, 1, 0, 0);
        assert Math.abs(trail.frames - step * 60) < 1e-6 : "A pause left stale timing";
    }

    private static void checkFade(double x, double y, double angle) {
        CanyonFeedback trail = new CanyonFeedback();
        for (int hz : new int[]{90, 120, 144}) {
            float[] previous = new float[4];
            for (int frame = 0; frame <= 18 * hz; frame++) {
                double t = frame / (18. * hz);
                t *= t * (3 - 2*t);
                trail.advance(x + (.01 - x)*t, y + (1.51 - y)*t, angle + (.79 - angle)*t, 60. / hz);
                float[] m = trail.matrix;
                assert m[0]*m[3] > m[1]*m[2] : "History flipped during a preset blend";
                for (int i = 0; i < 4; i++) {
                    if (frame > 0) assert Math.abs(m[i] - previous[i]) < .05
                            : "History jumped in a preset blend at " + hz + " Hz";
                    previous[i] = m[i];
                }
            }
        }
    }

    private static void check(double x, double y, double angle, double[] expected, double... intervals) {
        CanyonFeedback feedback = new CanyonFeedback();
        double[] result = {1, 0, 0, 1};
        float[] last = null;
        double lastElapsed = 0;
        for (double elapsed : intervals) {
            feedback.advance(x, y, angle, elapsed);
            float[] m = feedback.matrix;
            if (last != null && elapsed == lastElapsed)
                assert java.util.Arrays.equals(last, m) : "Alternating history lookups";
            last = m.clone();
            lastElapsed = elapsed;
            result = multiply(result, new double[]{m[0], m[1], m[2], m[3]});
        }
        for (int i = 0; i < 4; i++)
            assert Math.abs(result[i] - expected[i]) < 1e-5 : "Trail moved with frame rate";
    }

    private static double[] multiply(double[] a, double[] b) {
        return new double[]{a[0]*b[0]+a[2]*b[1], a[1]*b[0]+a[3]*b[1],
                            a[0]*b[2]+a[2]*b[3], a[1]*b[2]+a[3]*b[3]};
    }
}
