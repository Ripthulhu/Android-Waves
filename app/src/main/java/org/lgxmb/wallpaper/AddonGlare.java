// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetManager;
import static android.opengl.GLES30.*;
import static org.lgxmb.wallpaper.WallpaperSettings.*;

/** Per-shot glare before scene transitions and display encoding. */
final class AddonGlare {
    private static final float GAIA_SUN_GAIN = 3.4f;
    enum Source { FRAME, BRUSHES, GAIA }
    record Profile(float level, float threshold, int first, int count, float power,
                   float redRadius, float greenRadius, float blueRadius) {
        Profile(float level, float threshold, int count, float power, float radius) {
            this(level, threshold, 0, count, power, radius, radius, radius);
        }
    }

    private static Profile standard(float level, float threshold) {
        return new Profile(level, threshold, 2, 1.5f, 2.2f);
    }
    private static Profile odyssey(float level, float threshold, int scales) {
        return new Profile(level, threshold, scales, .625f, 2.9f);
    }
    private static final Profile FIBRE_GLARE = standard(.75f, .366667f);
    private static final Profile[] FIBRE = {null, FIBRE_GLARE, FIBRE_GLARE, null, FIBRE_GLARE, FIBRE_GLARE};
    private static final Profile[] MODULAR = {null, standard(1.4f, .116667f), null, null, standard(1, .116667f), null};
    private static final Profile[] ALLSEEING = {null, standard(1.6f, .183333f), null, null,
            new Profile(1.5f, .366667f, 2, 1, 2.758333f, 1.253f, 1.395333f, 1.212333f)};
    private static final Profile[] ODYSSEY = {
            odyssey(2.6f,.175f,7), odyssey(1.666667f,.041667f,1), odyssey(2.555556f,.166667f,7),
            odyssey(1.361111f,.1f,7), odyssey(.958333f,.175f,7)};
    private static final Profile BRUSH = new Profile(.3f, .183333f, 1, 1.5f, 2.9f);
    private static final Profile[] CONSCIOUS = {BRUSH, new Profile(0,.183333f,1,1.5f,2.9f),
            new Profile(0,1.358333f,1,0,2.9f), BRUSH, new Profile(1.2f,.183333f,1,1.5f,2.9f), BRUSH};

    static Profile profile(int mode, int variant) {
        return switch (mode) {
            case MUSIC_FIBRE -> FIBRE[variant];
            case MUSIC_MODULAR -> MODULAR[variant];
            case MUSIC_ALLSEEING -> ALLSEEING[variant];
            case MUSIC_ODYSSEY -> ODYSSEY[variant];
            case MUSIC_CONSCIOUS_THOUGHT -> CONSCIOUS[variant];
            default -> null;
        };
    }

    private final WaveRenderer.Program seed, blur, sum, copy;
    private final WaveRenderer.Target[] levels = new WaveRenderer.Target[9], rows = new WaveRenderer.Target[9];
    private final WaveRenderer.Target[] horizontalSeeds = new WaveRenderer.Target[3];
    private final float[] filterWeights = new float[24], scaleWeights = new float[8];
    private final int format;
    private int width, height;
    private Profile lastProfile;

    AddonGlare(WaveRenderer renderer, AssetManager assets, WaveRenderer.Program copy, int format) throws Exception {
        this.format = format;
        this.copy = copy;
        seed = renderer.program(assets, "fullscreenVertex.vert", "addonGlareSeed.frag");
        blur = renderer.program(assets, "fullscreenVertex.vert", "addonGlareBlur.frag");
        sum = renderer.program(assets, "fullscreenVertex.vert", "addonGlareSum.frag");
        sum.use();
        glUniform1iv(sum.location("uLevels[0]"), 8, new int[]{0,1,2,3,4,5,6,7}, 0);
    }

    private void prepare(WaveRenderer.Target source, Profile p) {
        if (source.width != width || source.height != height) {
            release();
            width = source.width;
            height = source.height;
        }
        float fit = Math.min(1f, 512f / Math.max(width,height));
        // The console's first scale is 512 x 256 on a 1920 x 1080 scene.
        int w = Math.max(1, Math.round(width * fit * (width < height ? 8f/9 : 1)));
        int h = Math.max(1, Math.round(height * fit * (width < height ? 1 : 8f/9)));
        for (int i = p.first; i < p.first + p.count; i++) {
            if (levels[i] != null) continue;
            int sw = Math.max(1, w >> i), sh = Math.max(1, h >> i);
            levels[i] = new WaveRenderer.Target(sw, sh, format);
            rows[i] = new WaveRenderer.Target(sw, sh, format);
        }
        WaveRenderer.Target horizontal = horizontalSeeds[p.first];
        // Keep the solar mask's alpha precision through the first reduction on fixed-point GPUs.
        int seedFormat = format == GL_RGB10_A2 ? source.format : format;
        if (horizontal == null || horizontal.format != seedFormat) {
            WaveRenderer.Target next = new WaveRenderer.Target(levels[p.first].width, height, seedFormat);
            WaveRenderer.dispose(horizontal);
            horizontalSeeds[p.first] = next;
        }
    }

    static int kernel(float[] weights, int channel, float sigma) {
        int radius = Math.min(7, (int)(sigma * 2.5f));
        float total = 0;
        for (int i = 0; i < 8; i++) {
            float value = i <= radius ? (float)Math.exp(-.5 * i * i / (sigma * sigma)) : 0;
            weights[3*i + channel] = value;
            total += i == 0 ? value : 2 * value;
        }
        for (int i = 0; i <= radius; i++) weights[3*i + channel] /= total;
        return radius;
    }

    static void scaleWeights(Profile p, float level, float[] weights) {
        float total = 0, weight = 1;
        for (int i = 0; i < p.count; i++) {
            weights[i] = weight;
            total += weight;
            weight *= p.power;
        }
        for (int i = 0; i < p.count; i++) weights[i] *= level * level / total;
    }

    private static void draw(int texture, WaveRenderer.Target target) {
        target.bind();
        glBindTexture(GL_TEXTURE_2D, texture);
        glDrawArrays(GL_TRIANGLES, 0, 3);
    }

    void add(WaveRenderer.Target scene, Profile p, float level, float threshold, float white, Source source) {
        if (level <= 0 || white <= 0) return;
        boolean gaia = source == Source.GAIA;
        glActiveTexture(GL_TEXTURE0);
        prepare(scene, p);
        glDisable(GL_BLEND);
        WaveRenderer.Target first = levels[p.first], horizontal = horizontalSeeds[p.first];
        seed.use();
        seed.f("uWhite", white);
        seed.i("uGaia", gaia ? 1 : 0);
        seed.i("uBrushesOnly", source == Source.BRUSHES ? 1 : 0);
        seed.f("uSunGain", 0);
        seed.f("uThreshold", gaia ? threshold : threshold * white);
        seed.i("uHorizontal", 1);
        seed.f("uFootprint", (float) width / horizontal.width);
        draw(scene.texture, horizontal);
        seed.i("uHorizontal", 0);
        seed.f("uFootprint", (float) height / first.height);
        draw(horizontal.texture, first);

        // Build the reduced images from the unblurred seed. Each size has its own pair of filters.
        copy.use();
        for (int i = p.first + 1; i < p.first + p.count; i++) draw(levels[i-1].texture, levels[i]);
        if (gaia) {
            seed.use();
            seed.f("uSunGain", GAIA_SUN_GAIN);
            draw(horizontal.texture, first);
        }
        blur.use();
        if (lastProfile != p) {
            int r = kernel(filterWeights, 0, p.redRadius);
            int g = kernel(filterWeights, 1, p.greenRadius);
            int b = kernel(filterWeights, 2, p.blueRadius);
            glUniform3fv(blur.location("uWeight[0]"), 8, filterWeights, 0);
            blur.i("uRadius", Math.max(r, Math.max(g,b)));
            lastProfile = p;
        }
        for (int i = p.first; i < p.first + p.count; i++) {
            WaveRenderer.Target target = levels[i];
            blur.f2("uStep", 1f / target.width, 0);
            draw(target.texture, rows[i]);
            blur.f2("uStep", 0, 1f / target.height);
            draw(rows[i].texture, target);
        }
        sum.use();
        sum.i("uCount", p.count);
        sum.f("uGaiaWhite", gaia ? white : 0f);
        scaleWeights(p, level, scaleWeights);
        if (gaia) scaleWeights[0] *= GAIA_SUN_GAIN;
        glUniform1fv(sum.location("uWeight[0]"), p.count, scaleWeights, 0);
        for (int i = 0; i < scaleWeights.length; i++) {
            glActiveTexture(GL_TEXTURE0 + i);
            glBindTexture(GL_TEXTURE_2D, levels[p.first + Math.min(i,p.count-1)].texture);
        }
        glActiveTexture(GL_TEXTURE0);
        if (p.count > 1) {
            rows[p.first].bind();
            glDrawArrays(GL_TRIANGLES, 0, 3);
            glBindTexture(GL_TEXTURE_2D, rows[p.first].texture);
            copy.use();
        }
        scene.bind();
        glEnable(GL_BLEND);
        glBlendEquation(GL_FUNC_ADD);
        glBlendFuncSeparate(GL_ONE, GL_ONE, GL_ZERO, GL_ONE);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        glDisable(GL_BLEND);
    }

    void release() {
        for (int i = 0; i < levels.length; i++) {
            WaveRenderer.dispose(levels[i]);
            WaveRenderer.dispose(rows[i]);
            levels[i] = rows[i] = null;
        }
        for (int i = 0; i < horizontalSeeds.length; i++) {
            WaveRenderer.dispose(horizontalSeeds[i]);
            horizontalSeeds[i] = null;
        }
    }
}
