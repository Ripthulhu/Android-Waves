package org.lgxmb.wallpaper;

import java.nio.file.Files;
import java.nio.file.Path;
import org.json.JSONObject;

public final class SceneProjectionCheck {
    private static void near(float actual, float expected) {
        if (Math.abs(actual - expected) > .00001f) throw new AssertionError(actual + " != " + expected);
    }
    private static float row(float[] matrix, int row, float[] point) {
        float sum = 0;
        for (int i = 0; i < 4; i++) sum += matrix[row * 4 + i] * point[i];
        return sum;
    }

    private static void checkShoulder(int width, int height, double span, double limit) {
        // waveFrame.glsl uses 2*(x-.25)^2 here. The chord misses its
        // midpoint by half the squared span in the added width alone.
        double extra = width * (1.0 - SceneProjection.scaleX(width, height));
        double error = extra * span * span / 4;
        assert error >= 0 && error <= limit : width + " wide shoulder error " + error + " px";
    }

    private static void checkWideFrame() throws Exception {
        JSONObject reference = new JSONObject(Files.readString(Path.of("app/src/main/assets/reference.json")));
        WaveSimulation wave = new WaveSimulation(reference);
        double[] basis = WaveSimulation.array(reference.getJSONArray("basis"), 512);
        // The daytime seed's widest diagonal within the curved shoulder
        // joins vertices 10126 and 9999 of the 128 x 128 grid.
        float[] p = new float[4];
        wave.meshPoint(14, 79, basis, p);
        double right = p[0] / p[3];
        wave.meshPoint(15, 78, basis, p);
        double left = p[0] / p[3];
        assert .25 <= left && left < right && right <= .75;

        checkShoulder(1920, 1080, right - left, 0);
        checkShoulder(2992, 1344, right - left, .92);
        checkShoulder(6720, 2560, right - left, 3.3);
        checkShoulder(7680, 1440, right - left, 7.8);
        // The reduced mesh samples odd indices after zero. This diagonal
        // crosses a shoulder where both endpoints still have full brightness.
        wave.meshPoint(15, 77, basis, p);
        double a = Math.abs(p[0] / p[3]);
        wave.meshPoint(13, 79, basis, p);
        double b = Math.abs(p[0] / p[3]), mid = (a + b) / 2;
        assert a > .25 && mid < .75 && b > .75;
        // One endpoint extends beyond the quadratic shoulder onto the linear edge.
        double chord = ((a-.25)*(a-.25) + .25 + b-.75) - 2*(mid-.25)*(mid-.25);
        double error = chord * (2992 - 1344 * 16./9) / 2;
        assert error > 3.32 && error < 3.33;
        near(SceneProjection.waveSampleFit(1344, 2992, 64, true), 0);
        near(SceneProjection.waveSampleFit(1920, 1080, 64, true), 0);
        near(SceneProjection.waveSampleFit(2992, 1344, 64, true), 1 - SceneProjection.scaleX(2992, 1344));
        near(SceneProjection.waveSampleFit(2992, 1344, 64, false), 0);
        near(SceneProjection.waveSampleFit(2992, 1344, 128, true), 0);
        near(SceneProjection.waveSampleFit(6720, 2560, 64, false), 1 - SceneProjection.scaleX(6720, 2560));
        near(SceneProjection.waveSampleFit(1344, 2992), 0);
        near(SceneProjection.waveSampleFit(2992, 1344), 0);
        near(SceneProjection.waveSampleFit(6720, 2560), 1 - SceneProjection.scaleX(6720, 2560));
        near(SceneProjection.waveSampleFit(7680, 1440), 2f/3);
        checkVisibleBand(wave, basis);
    }

    private static void checkVisibleBand(WaveSimulation wave, double[] basis) {
        float[] packed = new float[32], band = new float[2];
        for (int i = 0; i < packed.length; i++) {
            packed[i] = (float) basis[(i / 4) * 64 + i % 4];
            assert packed[i] >= 0;
        }
        float sx = SceneProjection.scaleX(1344, 2992);
        SceneProjection.waveBand(wave.controls, .2f, 2992, band);
        float full = band[1] - band[0];
        SceneProjection.visibleWaveBand(wave.controls, packed, sx, 0, .2f, 1344, 2992, band);
        assert band[1] - band[0] < full * .65f : "Offscreen folds should leave the FXAA band";

        for (float music : new float[]{0, .5f, 1}) {
            wave.setMusicBlend(music);
            wave.setPhoneMotion(1, -1, 1);
            wave.advance(.75f);
            for (int grid : new int[]{64, 128}) {
                for (int[] size : new int[][]{{1344,2992}, {672,1496}, {813,1803}, {1024,1024}}) {
                    int w = size[0], h = size[1];
                    float scale = SceneProjection.scaleX(w, h);
                    for (float offset : new float[]{-1, -.3f, 0, .7f, 1}) {
                        float pan = (scale - 1) * offset, lift = .6f * offset;
                        SceneProjection.waveBand(wave.controls, lift, h, band);
                        float lo = band[0], hi = band[1];
                        SceneProjection.visibleWaveBand(wave.controls, packed, scale, pan, lift, w, h, band);
                        assert band[0] >= lo && band[1] <= hi;
                        checkMeshBand(wave, basis, grid, scale, pan, lift, h, band);
                    }
                }
            }
        }
        band[0] = .11f; band[1] = .91f;
        SceneProjection.visibleWaveBand(wave.controls, packed, 1.5f, 0, 0, 1400, 1200, band);
        near(band[0], .11f); near(band[1], .91f);
        wave.controls[3] = 0;
        SceneProjection.visibleWaveBand(wave.controls, packed, sx, 0, 0, 1344, 2992, band);
        near(band[0], .11f); near(band[1], .91f);
    }

    private static void checkBandEdges() {
        float[] controls = new float[19 * 19 * 4], basis = new float[32], band = new float[2];
        // Put the first two patches 1.5 pixels beyond the right edge. A guard
        // of two pixels must retain the first patch's high, isolated fold.
        for (int i = 0; i < controls.length; i += 4) {
            int column = i / 4 % 19;
            controls[i] = column < 2 ? .5015f : 0;
            controls[i + 1] = column == 0 ? .8f : 0;
            controls[i + 3] = 1;
        }
        for (int i = 0; i < 32; i += 4) basis[i] = 1;
        SceneProjection.waveBand(controls, 0, 2000, band);
        SceneProjection.visibleWaveBand(controls, basis, 2, 0, 0, 1000, 2000, band);
        near(band[1], .9f + 24f / 2000);

        // Only the coarse mesh connects the tall first column directly to
        // column 3 on the opposite side. Both endpoints are off screen.
        for (int i = 0; i < controls.length; i += 4) controls[i] = i / 4 % 19 < 2 ? -1 : 1;
        for (int i = 1; i < 8; i++) {
            basis[4 * i] = 0;
            basis[4 * i + (i < 3 ? 1 : 2)] = 1;
        }
        SceneProjection.waveBand(controls, 0, 2000, band);
        SceneProjection.visibleWaveBand(controls, basis, 2, 0, 0, 1000, 2000, band);
        near(band[1], .9f + 24f / 2000);
    }

    private static void checkMeshBand(WaveSimulation wave, double[] basis, int grid,
                                      float scale, float pan, float lift, int height, float[] band) {
        // Check the drawn cells independently, including cells that straddle a
        // screen edge without any of their four vertices inside the viewport.
        float[] point = new float[4], xs = new float[grid * grid], ys = new float[grid * grid];
        for (int y = 0; y < grid; y++) for (int x = 0; x < grid; x++) {
            int u = grid == 128 || x == 0 ? x : x * 2 + 1;
            int v = grid == 128 || y == 0 ? y : y * 2 + 1;
            wave.meshPoint(u, v, basis, point);
            int i = y * grid + x;
            xs[i] = scale * point[0] / point[3] + pan;
            ys[i] = .5f * (point[1] / point[3] + lift + 1);
            if (x == 0 || y == 0) continue;
            int j = i - grid;
            if (Math.min(Math.min(xs[i], xs[i-1]), Math.min(xs[j], xs[j-1])) > 1
                    || Math.max(Math.max(xs[i], xs[i-1]), Math.max(xs[j], xs[j-1])) < -1) continue;
            float low = Math.min(Math.min(ys[i], ys[i-1]), Math.min(ys[j], ys[j-1]));
            float high = Math.max(Math.max(ys[i], ys[i-1]), Math.max(ys[j], ys[j-1]));
            assert band[0] <= Math.max(0, low - 24f / height) + .00001f : "Clipped lower wave edge";
            assert band[1] >= Math.min(1, high + 24f / height) - .00001f : "Clipped upper wave edge";
        }
    }

    public static void main(String[] args) throws Exception {
        checkWideFrame();
        checkBandEdges();
        // The 512-wide reference buffer has 288 rows at 16:9. Preserve these
        // and the 640-wide focus filter's 360 rows across physical desktops.
        for (int[] size : new int[][]{{3840,2160}, {6720,2560}, {3360,1280}, {7680,1440}}) {
            int extent = SceneProjection.filterExtent(size[0], size[1]);
            assert Math.round(size[1] * 512f / extent) == 288;
            assert Math.round(size[1] * 640f / extent) == 360;
        }
        assert SceneProjection.filterExtent(1080, 2404) == 2404;
        assert SceneProjection.filterExtent(1920, 1200) == 1920;
        assert SceneProjection.filterExtent(6720, 2560) / 640 == 7;
        near(SceneProjection.lift(40), .2f);
        near(SceneProjection.lift(50), 0);
        near(SceneProjection.lift(20), .6f);
        near(SceneProjection.lift(80), -.6f);
        for (int height : new int[]{5, 96, 377, 1344, 2992}) {
            for (float lift : new float[]{-.6f, -.2f, 0, .2f, .6f}) {
                float shift = height * lift * .5f;
                int rows = SceneProjection.frameRowOffset(height, lift);
                for (int y = 0; y < height; y++) {
                    float source = (y + .5f) - shift;
                    boolean drawn = y >= Math.max(0, rows) && y < height + Math.min(0, rows);
                    assert drawn == (source >= 0 && source < height) : "Lift exposed an offscreen source row";
                }
            }
        }
        float[] original = {1.2f, .1f, .2f, .3f, .2f, 1.7f, .1f, -.1f,
                0, .2f, .8f, -.3f, .1f, .2f, .7f, 1.4f};
        float[] projected = new float[16];
        float[] point = {.3f, -.7f, .5f, 1};
        int[][] surfaces = {{1920, 1080}, {1080, 2400}, {1344, 2992}, {2992, 1344},
                {1080, 1080}, {1600, 900}, {6720, 2560}, {7680, 1440}};
        for (int[] size : surfaces) {
            float sx = SceneProjection.scaleX(size[0], size[1]);
            near(sx * size[0] / size[1], 16f / 9);
            for (float offset : new float[]{0, .5f, 1}) {
                ScrollMotion launcher = new ScrollMotion();
                launcher.setOffsets(offset, .5f, .5f, 0);
                float pan = launcher.pan(sx, true, 1);
                if (sx >= 1) {
                    float left = (-1 - pan) / sx, right = (1 - pan) / sx;
                    assert left >= -1.00001f && right <= 1.00001f : "Narrow screens pan inside the stock frame";
                    if (offset == 0) near(left, -1);
                    if (offset == 1) near(right, 1);
                } else {
                    // The wide shader fits the stock edges around this centred camera.
                    near(pan, 0);
                }
                float lift = SceneProjection.lift(40);
                float projectionScale = Math.max(1, sx);
                SceneProjection.particleRows(original, projected, projectionScale, pan, lift);
                float w = row(original, 3, point);
                // Particle centres and wave clip coordinates must undergo the
                // same screen-space translation, including perspective W.
                near(row(projected, 0, point) / w, row(original, 0, point) / w * projectionScale + pan);
                near(row(projected, 1, point) / w, row(original, 1, point) / w + lift);
                near(row(projected, 2, point), row(original, 2, point));
                near(row(projected, 3, point), w);
            }
        }
        float[] controls = {0, -.4f, 0, 1, 2, 1.4f, 0, 2, -.3f, -1.2f, 0, 3};
        float[] band = new float[2];
        for (float lift : new float[]{-.6f, 0, .2f, .6f}) {
            SceneProjection.waveBand(controls, lift, 2400, band);
            for (int i = 0; i < controls.length; i += 4) {
                float screen = (controls[i + 1] / controls[i + 3] + lift + 1) * .5f;
                if (screen >= 0 && screen <= 1)
                    assert screen >= band[0] && screen <= band[1] : "Raised wave must stay inside compositor band";
            }
        }
        SceneProjection.waveBand(controls, .2f, 2400, band);
        near(band[0], .39f); near(band[1], .96f);
        controls[3] = 0;
        SceneProjection.waveBand(controls, .2f, 2400, band);
        near(band[0], 0); near(band[1], 1);
        System.out.println("Scene projection checks passed");
    }
}
