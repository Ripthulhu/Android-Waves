package org.lgxmb.wallpaper;

public final class SceneProjectionCheck {
    private static void near(float actual, float expected) {
        if (Math.abs(actual - expected) > .00001f) throw new AssertionError(actual + " != " + expected);
    }
    private static float row(float[] matrix, int row, float[] point) {
        float sum = 0;
        for (int i = 0; i < 4; i++) sum += matrix[row * 4 + i] * point[i];
        return sum;
    }

    public static void main(String[] args) {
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
        int[][] surfaces = {{1920, 1080}, {1080, 2400}, {2992, 1344}, {1080, 1080}, {1600, 900}};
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
