// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetManager;

import static android.opengl.GLES30.*;

/** Small glare pyramid shared by Home and Purple Wave. */
final class VisualizerGlare {
    private static final float PURPLE_POWER = .738001f;

    private final WaveRenderer.Program down, sum, blur;
    private final WaveRenderer.Target[] levels = new WaveRenderer.Target[6];
    private WaveRenderer.Target waveRows;
    private final float[] weights = new float[levels.length];
    private final float[] taps = new float[24];
    private final int format;
    private WaveRenderer.Target brightSeed, resolved;
    private int sourceWidth, sourceHeight;
    private float power, musicMix, threshold;
    private float blurRed, blurGreen, blurBlue;

    VisualizerGlare(WaveRenderer renderer, AssetManager assets, int format) throws Exception {
        this.format = format;
        down = renderer.program(assets, "fullscreenVertex.vert", "visualizerGlareDown.frag");
        blur = renderer.program(assets, "fullscreenVertex.vert", "addonGlareBlur.frag");
        sum = renderer.program(assets, "fullscreenVertex.vert", "visualizerGlareSum.frag");
        sum.use();
        glUniform1iv(sum.location("uLevels[0]"), 6, new int[]{0, 1, 2, 3, 4, 5}, 0);
    }

    void prepare(int width, int height, float sampleFit) {
        // A live mesh or resolution change can switch paths without resizing this pyramid.
        down.use();
        down.f("uWaveEdgeFit", sampleFit);
        if (width == sourceWidth && height == sourceHeight && resolved != null) return;
        release();
        sourceWidth = width;
        sourceHeight = height;
        // Fit the original glare widths to the orientation. A small display needs no upsampling here.
        float scale = Math.min(1f, 512f / SceneProjection.filterExtent(width, height));
        // The 16:9 frame uses a 128 x 64 seed. Rotate that aspect correction in portrait.
        int w = Math.max(1, Math.round(width * scale * (width < height ? 8f / 9 : 1)) / 4);
        int h = Math.max(1, Math.round(height * scale * (width < height ? 1 : 8f / 9)) / 4);
        int rows = 0;
        for (int level = 0; level < levels.length; level++) {
            levels[level] = new WaveRenderer.Target(Math.max(1, w >> level), Math.max(1, h >> level), format);
            rows += levels[level].height;
        }
        waveRows = new WaveRenderer.Target(w, rows, format);
        // Give the cubic reconstruction room between the original 64 rows.
        // Home and Purple can then composite it with a single bilinear lookup.
        resolved = new WaveRenderer.Target(Math.min(width, 3 * w), Math.min(height, 3 * h), format);
    }

    void profile(BackgroundClock clock, float musicMix) {
        this.musicMix = musicMix;
        power = clock.waveGlarePower + (PURPLE_POWER - clock.waveGlarePower) * musicMix;
        threshold = clock.waveThreshold(musicMix);
        float red = clock.waveBlurRed(musicMix), green = clock.waveBlurGreen(musicMix);
        float blue = clock.waveBlurBlue(musicMix);
        if (red == blurRed && green == blurGreen && blue == blurBlue) return;
        blurRed = red;
        blurGreen = green;
        blurBlue = blue;
        int r = AddonGlare.kernel(taps, 0, red, true);
        int g = AddonGlare.kernel(taps, 1, green, true);
        int b = AddonGlare.kernel(taps, 2, blue, true);
        blur.use();
        blur.i("uBounded", 0);
        blur.i("uRadius", Math.max(r, Math.max(g, b)));
        glUniform3fv(blur.location("uWeight[0]"), 8, taps, 0);
    }

    int homeTexture(WaveRenderer.Target wave, int backdrop, int musicBackdrop, float scaleX, float pan,
                    float backgroundGain, float[] band) {
        glDisable(GL_BLEND);
        down.use();
        down.f2("uKnee", .08f, .32f);
        down.i("uSparseWave", 1);
        // The same crop as the final composite. Sample the slowly varying backdrop once per seed.
        float crop = 1 / Math.max(1, scaleX);
        down.f4("uBackdropParams", crop, -.5f * pan * crop, musicMix, backgroundGain);
        down.i("uBackdrop", 1);
        down.i("uMusicBackdrop", 2);
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, backdrop);
        glActiveTexture(GL_TEXTURE2);
        glBindTexture(GL_TEXTURE_2D, musicBackdrop);
        filter(wave, .07f * (1 - musicMix), band);
        return resolved.texture;
    }

    void add(WaveRenderer.Target scene, WaveRenderer.Program copy, float amount, float brightness, float[] band) {
        if (amount <= 0 || brightness <= 0) return;
        glDisable(GL_BLEND);
        down.use();
        down.f2("uKnee", threshold * brightness, brightness);
        down.i("uSparseWave", 0);
        down.i("uBackdrop", 0);
        down.i("uMusicBackdrop", 0);
        filter(scene, amount, band);

        scene.bind();
        copy.use();
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, resolved.texture);
        glEnable(GL_BLEND);
        glBlendEquation(GL_FUNC_ADD);
        glBlendFuncSeparate(GL_ONE, GL_ONE, GL_ZERO, GL_ONE);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        glDisable(GL_BLEND);
    }

    private void filter(WaveRenderer.Target source, float amount, float[] band) {
        glActiveTexture(GL_TEXTURE0);
        seed(source, levels[0], band);
        for (int level = 1; level < levels.length; level++)
            downsample(levels[level - 1], levels[level]);

        // All horizontal passes are independent. Stack them into one render pass
        // so a tile GPU doesn't have to submit a separate surface for each row set.
        blur.use();
        glUniform2i(blur.location("uPackedRows"), 0, 0);
        glBindFramebuffer(GL_FRAMEBUFFER, waveRows.framebuffer);
        int y = 0;
        for (WaveRenderer.Target target : levels) {
            glBindTexture(GL_TEXTURE_2D, target.texture);
            glViewport(0, y, target.width, target.height);
            blur.f2("uStep", 1f / target.width, 0);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            y += target.height;
        }
        glBindTexture(GL_TEXTURE_2D, waveRows.texture);
        y = 0;
        for (WaveRenderer.Target target : levels) {
            target.bind();
            glUniform2i(blur.location("uPackedRows"), y, target.height);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            y += target.height;
        }

        // Resolve once at the intermediate size for the final bilinear composite.
        resolved.bind();
        sum.use();
        scaleWeights(power, amount, weights);
        for (int i = 0; i < levels.length; i++) {
            glActiveTexture(GL_TEXTURE0 + i);
            glBindTexture(GL_TEXTURE_2D, levels[i].texture);
        }
        glUniform1fv(sum.location("uWeight[0]"), weights.length, weights, 0);
        glDrawArrays(GL_TRIANGLES, 0, 3);
    }

    private void seed(WaveRenderer.Target source, WaveRenderer.Target first, float[] band) {
        WaveRenderer.Target filtered = first;
        int width = first.width, height = first.height;
        if (source.width > 4 * first.width || source.height > 4 * first.height) {
            width = (source.width + 3) / 4;
            height = (source.height + 3) / 4;
            // Home can use a smaller source than Purple Wave in the same frame.
            if (brightSeed == null || brightSeed.width < width || brightSeed.height < height) {
                WaveRenderer.Target next = new WaveRenderer.Target(width, height, format);
                WaveRenderer.dispose(brightSeed);
                brightSeed = next;
            }
            filtered = brightSeed;
        }
        glBindFramebuffer(GL_FRAMEBUFFER, filtered.framebuffer);
        glViewport(0, 0, width, height);
        glBindTexture(GL_TEXTURE_2D, source.texture);
        down.f2("uWaveBand", band == null ? 0 : band[0], band == null ? 1 : band[1]);
        glUniform2i(down.location("uSeedSize"), width, height);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        glUniform2i(down.location("uSeedSize"), 0, 0);
        if (filtered != first) {
            first.bind();
            glBindTexture(GL_TEXTURE_2D, filtered.texture);
            down.f2("uBoxSize", (float)width / first.width, (float)height / first.height);
            glDrawArrays(GL_TRIANGLES, 0, 3);
        }
    }

    private void downsample(WaveRenderer.Target source, WaveRenderer.Target target) {
        target.bind();
        down.f2("uBoxSize", (float) source.width / target.width, (float) source.height / target.height);
        glBindTexture(GL_TEXTURE_2D, source.texture);
        glDrawArrays(GL_TRIANGLES, 0, 3);
    }

    void release() {
        for (int level = 0; level < levels.length; level++) {
            WaveRenderer.dispose(levels[level]);
            levels[level] = null;
        }
        WaveRenderer.dispose(waveRows);
        waveRows = null;
        WaveRenderer.dispose(brightSeed);
        brightSeed = null;
        WaveRenderer.dispose(resolved);
        resolved = null;
    }

    // HDR.mnu GLARE SUM POW is the ratio from a fine level to the next coarser one.
    static void scaleWeights(float power, float amount, float[] weights) {
        float total = 0, weight = 1;
        for (int i = 0; i < weights.length; i++) {
            weights[i] = weight;
            total += weight;
            weight *= power;
        }
        float gain = amount / total;
        for (int i = 0; i < weights.length; i++) weights[i] *= gain;
    }
}
