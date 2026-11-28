// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetManager;

import static android.opengl.GLES30.*;

/** Small glare pyramid shared by Home, Purple Wave, and Gaia. */
final class VisualizerGlare {
    private static final float[] WAVE_WEIGHTS = normalized(.191f, .292f, .447f, .683f, 1.044f, 1.595f, 0, 0);
    private static final float[] EARTH_WEIGHTS = normalized(10.227f, 7.051f, 4.861f, 3.351f, 2.310f, 1.593f, 1.098f, .757f);

    private final WaveRenderer.Program down, sum, copy, blur;
    private final WaveRenderer.Target[] levels = new WaveRenderer.Target[8];
    private final WaveRenderer.Target[] waveRows = new WaveRenderer.Target[6];
    private final float[] weights = new float[levels.length];
    private final int format;
    private WaveRenderer.Target waveGlare, earthGlare, brightSeed;
    private int sourceWidth, sourceHeight;

    VisualizerGlare(WaveRenderer renderer, AssetManager assets, WaveRenderer.Program copy, int format) throws Exception {
        this.copy = copy;
        this.format = format;
        down = renderer.program(assets, "fullscreenVertex.vert", "visualizerGlareDown.frag");
        sum = renderer.program(assets, "fullscreenVertex.vert", "visualizerGlareSum.frag");
        blur = renderer.program(assets, "fullscreenVertex.vert", "visualizerGlareBlur.frag");
        sum.use();
        glUniform1iv(sum.location("uLevels[0]"), 8, new int[]{0, 1, 2, 3, 4, 5, 6, 7}, 0);
    }

    void prepare(int width, int height, boolean earth) {
        int start = earth ? 0 : 2;
        if (width == sourceWidth && height == sourceHeight && (earth ? earthGlare : waveGlare) != null) return;
        if (width != sourceWidth || height != sourceHeight) {
            release();
            sourceWidth = width;
            sourceHeight = height;
        }
        // Fit the original glare widths to the orientation. A small display needs no upsampling here.
        float scale = Math.min(1f, 512f / Math.max(width, height));
        int w = Math.max(1, Math.round(width * scale)), h = Math.max(1, Math.round(height * scale));
        if (earth) {
            earthGlare = new WaveRenderer.Target(Math.max(1, w / 2), Math.max(1, h / 2), format);
        } else {
            waveGlare = new WaveRenderer.Target(Math.max(1, w / 4), Math.max(1, h / 4), format);
        }
        for (int level = start; level < levels.length; level++) {
            if (levels[level] == null) {
                levels[level] = new WaveRenderer.Target(Math.max(1, w >> level), Math.max(1, h >> level), format);
            }
        }
    }

    void prepareWave() {
        for (int i = 0; i < waveRows.length; i++) {
            if (waveRows[i] == null) {
                WaveRenderer.Target target = levels[i + 2];
                waveRows[i] = new WaveRenderer.Target(target.width, target.height, format);
            }
        }
    }

    int homeTexture(WaveRenderer.Target wave, float amount, float[] band) {
        glDisable(GL_BLEND);
        down.use();
        down.f2("uKnee", .08f, .32f);
        down.i("uSparseWave", 1);
        down.f("uGain", 1);
        // The Home halo only needs the broad blur. Reuse scratch levels from the music scenes.
        seed(wave, levels[2], band);
        downsample(levels[2].texture, levels[4]);
        down.f("uGain", amount);
        downsample(levels[4].texture, levels[5]);
        return levels[5].texture;
    }

    void add(WaveRenderer.Target scene, boolean earth, float amount, float brightness, float[] band) {
        if (amount <= 0 || brightness <= 0) return;
        prepare(sourceWidth, sourceHeight, earth);
        if (!earth) prepareWave();
        float threshold = earth ? .62f : .38f;
        int glare = filter(scene, earth, earth ? EARTH_WEIGHTS : WAVE_WEIGHTS,
                amount, threshold * brightness, (threshold + .30f) * brightness, band);

        scene.bind();
        copy.use();
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, glare);
        glEnable(GL_BLEND);
        glBlendEquation(GL_FUNC_ADD);
        glBlendFuncSeparate(GL_ONE, GL_ONE, GL_ZERO, GL_ONE);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        glDisable(GL_BLEND);
    }

    private int filter(WaveRenderer.Target source, boolean earth, float[] profile, float amount,
                       float threshold, float shoulder, float[] band) {
        glDisable(GL_BLEND);
        down.use();
        down.f("uGain", 1);
        int start = earth ? 0 : 2;
        down.f2("uKnee", threshold, shoulder);
        down.i("uSparseWave", 0);
        seed(source, levels[start], band);
        for (int level = start + 1; level < levels.length; level++)
            downsample(levels[level - 1].texture, levels[level]);

        if (!earth) {
            blur.use();
            for (int i = 0; i < waveRows.length; i++) {
                WaveRenderer.Target target = levels[start + i], row = waveRows[i];
                glBindTexture(GL_TEXTURE_2D, target.texture);
                row.bind();
                blur.f2("uStep", 1f / row.width, 0);
                glDrawArrays(GL_TRIANGLES, 0, 3);
                glBindTexture(GL_TEXTURE_2D, row.texture);
                target.bind();
                blur.f2("uStep", 0, 1f / target.height);
                glDrawArrays(GL_TRIANGLES, 0, 3);
            }
        }

        WaveRenderer.Target combined = earth ? earthGlare : waveGlare;
        combined.bind();
        sum.use();
        sum.i("uWide", earth ? 1 : 0);
        for (int i = 0; i < levels.length; i++) {
            glActiveTexture(GL_TEXTURE0 + i);
            glBindTexture(GL_TEXTURE_2D, levels[Math.min(start + i, levels.length - 1)].texture);
            weights[i] = profile[i] * amount;
        }
        glUniform1fv(sum.location("uWeight[0]"), weights.length, weights, 0);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        return combined.texture;
    }

    private void seed(WaveRenderer.Target source, WaveRenderer.Target first, float[] band) {
        WaveRenderer.Target filtered = first;
        if (source.width > 4 * first.width || source.height > 4 * first.height) {
            if (brightSeed == null) {
                int w = (sourceWidth + 3) / 4, h = (sourceHeight + 3) / 4;
                brightSeed = new WaveRenderer.Target(w, h, format);
            }
            filtered = brightSeed;
        }
        filtered.bind();
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, source.texture);
        down.f2("uWaveBand", band == null ? 0 : band[0], band == null ? 1 : band[1]);
        glUniform2i(down.location("uSeedSize"), filtered.width, filtered.height);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        glUniform2i(down.location("uSeedSize"), 0, 0);
        if (filtered != first) {
            first.bind();
            glBindTexture(GL_TEXTURE_2D, filtered.texture);
            down.f2("uBoxSize", (float)filtered.width / first.width, (float)filtered.height / first.height);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            down.f2("uBoxSize", 0, 0);
        }
    }

    private void downsample(int texture, WaveRenderer.Target target) {
        target.bind();
        down.f2("uStep", .33f / target.width, .33f / target.height);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, texture);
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
        WaveRenderer.dispose(earthGlare);
        WaveRenderer.dispose(brightSeed);
        waveGlare = earthGlare = brightSeed = null;
    }

    private static float[] normalized(float... values) {
        float total = 0;
        for (float weight : values) total += weight;
        for (int i = 0; i < values.length; i++) values[i] /= total;
        return values;
    }
}
