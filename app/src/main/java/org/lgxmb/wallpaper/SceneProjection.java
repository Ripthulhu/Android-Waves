/* LG-XMB, 2026. SPDX-License-Identifier: GPL-3.0-or-later */
package org.lgxmb.wallpaper;

/** Camera placement shared by wave projection, particle projection and clipping. */
final class SceneProjection {
    private static final float NATIVE_ASPECT = 16f / 9;

    // Scale relative to the original frame height. Wide screens fit the original edges in waveFrame.glsl.
    static float scaleX(int width, int height) {
        return NATIVE_ASPECT * height / width;
    }

    static float waveSampleFit(int width, int height) {
        return waveSampleFit(width, height, 128, true);
    }

    // The seed's largest midpoint errors fit effective spans of .078 and .153.
    // Keep the existing 128 rule for all grids. At native resolution also fit
    // the finished coarse sheet when its estimated chord error exceeds 2 pixels.
    // Reduced targets showed extra shimmer from resampling in the phone replay.
    static float waveSampleFit(int width, int height, int grid, boolean nativeSize) {
        float extra = width - NATIVE_ASPECT * height;
        boolean coarse = grid == 64 && nativeSize && extra * .153f * .153f > 8;
        return coarse || extra * .078f * .078f > 4 ? Math.max(0, 1 - scaleX(width, height)) : 0;
    }

    // Blur kernels are calibrated on the 16:9 camera. A wider desktop adds
    // columns to each filter instead of reducing its vertical sampling density.
    static int filterExtent(int width, int height) {
        return Math.min(Math.max(width, height), Math.round(NATIVE_ASPECT * height));
    }

    static float particleSpread(int width, int height) {
        // No change in landscape. Tall portrait doubles post-birth Y travel,
        // while the birth point and the dimensions of every sparkle stay put.
        return Math.max(0, Math.min(1, (float) height / Math.max(1, width) - 1));
    }

    static float lift(int positionPercent) {
        return (.5f - positionPercent / 100f) * 2;
    }

    static int frameRowOffset(int height, float lift) {
        // Raster rows are sampled at half-pixels. Include centres on the lower edge.
        return (int) Math.ceil(height * lift * .5f - .5f);
    }

    static void particleRows(float[] original, float[] result, float scaleX, float pan, float lift) {
        System.arraycopy(original, 0, result, 0, 16);
        for (int i = 0; i < 4; i++) {
            result[i] = original[i] * scaleX + pan * original[12 + i];
            result[4 + i] = original[4 + i] + lift * original[12 + i];
        }
    }

    static void waveBand(float[] controls, float lift, int height, float[] result) {
        float low = 1, high = -1;
        for (int i = 0; i < controls.length; i += 4) {
            if (controls[i + 3] <= .00001f) { result[0] = 0; result[1] = 1; return; }
            float y = controls[i + 1] / controls[i + 3];
            low = Math.min(low, y);
            high = Math.max(high, y);
        }
        float margin = 24f / Math.max(1, height);
        result[0] = Math.max(0, (low + lift + 1) * .5f - margin);
        result[1] = Math.min(1, (high + lift + 1) * .5f + margin);
    }
}
