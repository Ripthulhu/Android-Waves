// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetManager;

import static android.opengl.GLES30.*;

/** Small glare pyramid shared by Home and Purple Wave. */
final class VisualizerGlare {
    private static final float[] WAVE_WEIGHTS = normalized(.191f, .292f, .447f, .683f, 1.044f, 1.595f);

    private final WaveRenderer.Program down;
    private WaveRenderer.Program sum, copy, blur;
    private final WaveRenderer.Target[] levels = new WaveRenderer.Target[6];
    private final WaveRenderer.Target[] waveRows = new WaveRenderer.Target[6];
    private final float[] weights = new float[levels.length];
    private final int format;
    private WaveRenderer.Target waveGlare, brightSeed;
    private int sourceWidth, sourceHeight;

    VisualizerGlare(WaveRenderer renderer, AssetManager assets, int format) throws Exception {
        this.format = format;
        down = renderer.program(assets, "fullscreenVertex.vert", "visualizerGlareDown.frag");
    }

    void prepare(int width, int height) {
        if (width == sourceWidth && height == sourceHeight && waveGlare != null) return;
        if (width != sourceWidth || height != sourceHeight) {
            release();
            sourceWidth = width;
            sourceHeight = height;
        }
        // Fit the original glare widths to the orientation. A small display needs no upsampling here.
        float scale = Math.min(1f, 512f / Math.max(width, height));
        int w = Math.max(1, Math.round(width * scale)), h = Math.max(1, Math.round(height * scale));
        w = Math.max(1, w / 4);
        h = Math.max(1, h / 4);
        waveGlare = new WaveRenderer.Target(w, h, format);
        for (int level = 0; level < levels.length; level++) {
            levels[level] = new WaveRenderer.Target(Math.max(1, w >> level), Math.max(1, h >> level), format);
        }
    }

    void prepareWave(WaveRenderer renderer, AssetManager assets, WaveRenderer.Program copy) throws Exception {
        if (sum == null) {
            blur = renderer.program(assets, "fullscreenVertex.vert", "visualizerGlareBlur.frag");
            sum = renderer.program(assets, "fullscreenVertex.vert", "visualizerGlareSum.frag");
            sum.use();
            glUniform1iv(sum.location("uLevels[0]"), 6, new int[]{0, 1, 2, 3, 4, 5}, 0);
            this.copy = copy;
        }
        for (int i = 0; i < waveRows.length; i++) {
            if (waveRows[i] == null) {
                WaveRenderer.Target target = levels[i];
                waveRows[i] = new WaveRenderer.Target(target.width, target.height, format);
            }
        }
    }

    int homeTexture(WaveRenderer.Target wave, float amount, float[] band) {
        glDisable(GL_BLEND);
        down.use();
        down.f2("uKnee", .08f, .32f);
        down.i("uSparseWave", 1);
        // The Home halo only needs the broad blur. Reuse scratch levels from the music scenes.
        seed(wave, levels[0], band);
        downsample(levels[0], levels[2]);
        downsample(levels[2], levels[3]);
        // Resolve the coarse halo in scratch space so the screen pass still needs one lookup.
        levels[1].bind();
        glBindTexture(GL_TEXTURE_2D, levels[3].texture);
        down.f2("uBoxSize", 0, 0);
        down.f("uGain", amount);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        return levels[1].texture;
    }

    void add(WaveRenderer.Target scene, float amount, float brightness, float[] band) {
        if (amount <= 0 || brightness <= 0) return;
        filter(scene, amount, brightness, band);

        scene.bind();
        copy.use();
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, waveGlare.texture);
        glEnable(GL_BLEND);
        glBlendEquation(GL_FUNC_ADD);
        glBlendFuncSeparate(GL_ONE, GL_ONE, GL_ZERO, GL_ONE);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        glDisable(GL_BLEND);
    }

    private void filter(WaveRenderer.Target source, float amount, float brightness, float[] band) {
        glDisable(GL_BLEND);
        down.use();
        down.f2("uKnee", .38f * brightness, .68f * brightness);
        down.i("uSparseWave", 0);
        seed(source, levels[0], band);
        for (int level = 1; level < levels.length; level++)
            downsample(levels[level - 1], levels[level]);

        blur.use();
        for (int i = 0; i < waveRows.length; i++) {
            WaveRenderer.Target target = levels[i], row = waveRows[i];
            glBindTexture(GL_TEXTURE_2D, target.texture);
            row.bind();
            blur.f2("uStep", 1f / row.width, 0);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            glBindTexture(GL_TEXTURE_2D, row.texture);
            target.bind();
            blur.f2("uStep", 0, 1f / target.height);
            glDrawArrays(GL_TRIANGLES, 0, 3);
        }

        waveGlare.bind();
        sum.use();
        for (int i = 0; i < levels.length; i++) {
            glActiveTexture(GL_TEXTURE0 + i);
            glBindTexture(GL_TEXTURE_2D, levels[i].texture);
            weights[i] = WAVE_WEIGHTS[i] * amount;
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
        glActiveTexture(GL_TEXTURE0);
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
        for (int i = 0; i < waveRows.length; i++) {
            WaveRenderer.dispose(waveRows[i]);
            waveRows[i] = null;
        }
        WaveRenderer.dispose(waveGlare);
        WaveRenderer.dispose(brightSeed);
        waveGlare = brightSeed = null;
    }

    private static float[] normalized(float... values) {
        float total = 0;
        for (float weight : values) total += weight;
        for (int i = 0; i < values.length; i++) values[i] /= total;
        return values;
    }
}
