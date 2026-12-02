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
        }
    }

    private static void check(double x, double y, double angle, double[] expected, double... intervals) {
        CanyonFeedback feedback = new CanyonFeedback();
        double[] result = {1, 0, 0, 1};
        for (double elapsed : intervals) {
            feedback.advance(x, y, angle, elapsed);
            float[] m = feedback.matrix;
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
