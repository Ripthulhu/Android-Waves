// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetManager;
import static android.opengl.GLES30.*;
import static org.lgxmb.wallpaper.WallpaperSettings.*;

/** Per-shot glare before scene transitions and display encoding. */
final class AddonGlare {
    enum Source {
        FRAME, ROTATED, BRUSHES, GAIA, GAIA_HDR;

        static Source forEffect(int mode) {
            return switch (mode) {
                case MUSIC_MODULAR -> ROTATED;
                case MUSIC_CONSCIOUS_THOUGHT -> BRUSHES;
                default -> FRAME;
            };
        }

        boolean transposeSeed(int width, int height) {
            return width < height && (this == ROTATED || this == BRUSHES);
        }

        int filterExtent(int width, int height) {
            // These two scenes rotate the landscape canvas, including its blur radii.
            if (transposeSeed(width, height))
                return SceneProjection.filterExtent(height, width);
            return SceneProjection.filterExtent(width, height);
        }
    }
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

    private final WaveRenderer.Program seed, box, blur, sum, copy;
    final WaveRenderer.Program gaiaCompose;
    private static final class Pyramid {
        final WaveRenderer.Target[] levels = new WaveRenderer.Target[9], rows = new WaveRenderer.Target[9];
        final WaveRenderer.Target[] horizontalSeeds = new WaveRenderer.Target[3];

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
    // Both orientations can be visible in one crossfade. Allocate the second set only as needed.
    private final Pyramid normal = new Pyramid(), rotated = new Pyramid();
    private final float[] filterWeights = new float[24], scaleWeights = new float[8];
    private final int format;
    private int width, height;
    private Profile lastProfile;
    private int blurRadius;

    AddonGlare(WaveRenderer renderer, AssetManager assets, WaveRenderer.Program copy, int format) throws Exception {
        this.format = format;
        this.copy = copy;
        seed = renderer.program(assets, "fullscreenVertex.vert", "addonGlareSeed.frag");
        box = renderer.program(assets, "fullscreenVertex.vert", "visualizerGlareDown.frag");
        seed.use();
        seed.i("uFixedPoint", format == GL_RGBA16F ? 0 : 1);
        blur = renderer.program(assets, "fullscreenVertex.vert", "addonGlareBlur.frag");
        sum = renderer.program(assets, "fullscreenVertex.vert", "addonGlareSum.frag");
        sum.use();
        glUniform1iv(sum.location("uLevels[0]"), 8, new int[]{0,1,2,3,4,5,6,7}, 0);
        gaiaCompose = renderer.program(assets, "gaiaVertex.vert", "gaiaGlareCompose.frag");
        gaiaCompose.use();
        gaiaCompose.i("uScene", 1);
    }

    private Pyramid prepare(WaveRenderer.Target source, Profile p, Source type) {
        if (source.width != width || source.height != height) {
            release();
            width = source.width;
            height = source.height;
        }
        int extent = type.filterExtent(width, height);
        // Short portraits can share a filter extent but need different first-pass shapes.
        boolean transpose = type.transposeSeed(width, height);
        Pyramid pyramid = transpose ? rotated : normal;
        WaveRenderer.Target[] levels = pyramid.levels, rows = pyramid.rows;
        float fit = Math.min(1f, 512f / extent);
        // The console's first scale is 512 x 256 on a 1920 x 1080 scene.
        int w = Math.max(1, Math.round(width * fit * (width < height ? 8f/9 : 1)));
        int h = Math.max(1, Math.round(height * fit * (width < height ? 1 : 8f/9)));
        for (int i = p.first; i < p.first + p.count; i++) {
            if (levels[i] != null) continue;
            int sw = Math.max(1, w >> i), sh = Math.max(1, h >> i);
            // These are shared across effects. Publish the pair only when both targets exist.
            WaveRenderer.Target level = new WaveRenderer.Target(sw, sh, format);
            try {
                rows[i] = new WaveRenderer.Target(sw, sh, format);
                levels[i] = level;
            } catch (RuntimeException error) {
                WaveRenderer.dispose(level);
                throw error;
            }
        }
        if (pyramid.horizontalSeeds[p.first] == null)
            pyramid.horizontalSeeds[p.first] = transpose
                    ? new WaveRenderer.Target(width, levels[p.first].height, format)
                    : new WaveRenderer.Target(levels[p.first].width, height, format);
        return pyramid;
    }

    static int kernel(float[] weights, int channel, float sigma) {
        return kernel(weights, channel, sigma, false);
    }

    static int kernel(float[] weights, int channel, float sigma, boolean animated) {
        // The console uses floor(3 sigma) taps including the centre on each side.
        float span = 3 * sigma;
        int next = Math.max(1, (int) span);
        // Fade in the new outer pair near each boundary during a continuous wave blend.
        // None of the captured profiles needs a fractional pair.
        float fade = animated && next < 8 ? Math.max(0, 1 - 4 * (next + 1 - span)) : 0;
        fade *= fade * (3 - 2 * fade);
        int radius = Math.min(7, fade > 0 ? next : next - 1);
        float total = 0;
        for (int i = 0; i < 8; i++) {
            float value = i <= radius ? (float)Math.exp(-.5 * i * i / (sigma * sigma)) : 0;
            if (i == next) value *= fade;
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

    WaveRenderer.Target add(WaveRenderer.Target scene, WaveRenderer.Target gaiaOutput,
                           Profile p, float level, float threshold, float white, Source source) {
        return add(scene, gaiaOutput, p, level, threshold, white, source, 0, 0);
    }

    WaveRenderer.Target add(WaveRenderer.Target scene, WaveRenderer.Target gaiaOutput,
                           Profile p, float level, float threshold, float white, Source source,
                           int variant, float background) {
        if (level <= 0 || white <= 0) return scene;
        boolean gaiaHdr = source == Source.GAIA_HDR;
        boolean gaia = source == Source.GAIA || gaiaHdr;
        glActiveTexture(GL_TEXTURE0);
        Pyramid pyramid = prepare(scene, p, source);
        WaveRenderer.Target[] levels = pyramid.levels, rows = pyramid.rows;
        glDisable(GL_BLEND);
        WaveRenderer.Target first = levels[p.first], horizontal = pyramid.horizontalSeeds[p.first];
        seed.use();
        seed.f("uWhite", white);
        seed.i("uGaia", gaia ? 1 : 0);
        seed.i("uBrushesOnly", source == Source.BRUSHES ? 1 : 0);
        if (source == Source.BRUSHES) {
            int sky = ConsciousFlock.BACKGROUNDS[variant];
            float scale = background / 255f;
            seed.f3("uBrushBackground", (sky >> 16) * scale, (sky >> 8 & 255) * scale, (sky & 255) * scale);
        }
        seed.f("uThreshold", gaia ? threshold : threshold * white);
        // The threshold follows the landscape canvas X reduction, even on a portrait screen.
        boolean transpose = source.transposeSeed(width, height);
        seed.i("uTranspose", transpose ? 1 : 0);
        seed.i("uHorizontal", 1);
        seed.f("uFootprint", transpose ? (float) height / horizontal.height : (float) width / horizontal.width);
        draw(scene.texture, horizontal);
        seed.i("uHorizontal", 0);
        seed.f("uFootprint", transpose ? (float) width / first.width : (float) height / first.height);
        draw(horizontal.texture, first);

        // Build the reduced images from the unblurred seed. Each size has its own pair of filters.
        for (int i = p.first + 1; i < p.first + p.count; i++) {
            WaveRenderer.Target from = levels[i-1], to = levels[i];
            // A bilinear tap drops the outer columns in an odd reduction such as 3 to 1.
            if (from.width > 2 * to.width || from.height > 2 * to.height) {
                box.use();
                box.f2("uBoxSize", (float) from.width / to.width, (float) from.height / to.height);
            } else {
                copy.use();
            }
            draw(from.texture, to);
        }
        boolean changed = lastProfile != p;
        if (changed) {
            int r = kernel(filterWeights, 0, p.redRadius);
            int g = kernel(filterWeights, 1, p.greenRadius);
            int b = kernel(filterWeights, 2, p.blueRadius);
            blurRadius = Math.max(r, Math.max(g, b));
            lastProfile = p;
        }
        // A centre-only kernel leaves every reduced image unchanged (Gaia 4 and 4a).
        if (blurRadius > 0) {
            blur.use();
            if (changed) {
                glUniform3fv(blur.location("uWeight[0]"), 8, filterWeights, 0);
                blur.i("uRadius", blurRadius);
            }
            blur.i("uBounded", gaia ? 1 : 0);
            for (int i = p.first; i < p.first + p.count; i++) {
                WaveRenderer.Target target = levels[i];
                blur.f2("uStep", 1f / target.width, 0);
                draw(target.texture, rows[i]);
                blur.f2("uStep", 0, 1f / target.height);
                draw(rows[i].texture, target);
            }
        }
        sum.use();
        sum.i("uCount", p.count);
        sum.f("uGaiaWhite", gaia ? white : 0f);
        sum.i("uGaiaHdr", gaiaHdr ? 1 : 0);
        scaleWeights(p, level, scaleWeights);
        if (gaia) GaiaGlare.adjustHalo(p, scaleWeights, height, format != GL_RGBA16F);
        glUniform1fv(sum.location("uWeight[0]"), p.count, scaleWeights, 0);
        for (int i = 0; i < scaleWeights.length; i++) {
            glActiveTexture(GL_TEXTURE0 + i);
            glBindTexture(GL_TEXTURE_2D, levels[p.first + Math.min(i,p.count-1)].texture);
        }
        glActiveTexture(GL_TEXTURE0);
        if (p.count > 1 || gaia) {
            rows[p.first].bind();
            glDrawArrays(GL_TRIANGLES, 0, 3);
            if (gaia) {
                gaiaCompose.use();
                gaiaCompose.f("uWhite", white);
                gaiaCompose.i("uHdr", gaiaHdr ? 1 : 0);
                gaiaCompose.i("uFixedPoint", gaiaOutput.format == GL_RGBA8 ? 1 : 0);
                glActiveTexture(GL_TEXTURE1);
                glBindTexture(GL_TEXTURE_2D, scene.texture);
                glActiveTexture(GL_TEXTURE0);
                draw(rows[p.first].texture, gaiaOutput);
                return gaiaOutput;
            }
            glBindTexture(GL_TEXTURE_2D, rows[p.first].texture);
            copy.use();
        }
        scene.bind();
        glEnable(GL_BLEND);
        glBlendEquation(GL_FUNC_ADD);
        glBlendFuncSeparate(GL_ONE, GL_ONE, GL_ZERO, GL_ONE);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        glDisable(GL_BLEND);
        return scene;
    }

    boolean hasTargets() { return width != 0; }

    void release() {
        if (!hasTargets()) return;
        normal.release();
        rotated.release();
        width = height = 0;
    }
}
