// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetManager;
import java.util.Arrays;
import static android.opengl.GLES30.*;
import static org.lgxmb.wallpaper.OdysseyData.*;

final class OdysseyRenderer implements MusicEffect {
    private final WaveRenderer.Program strips, shade, distortion;
    private final int[] texture = new int[2];
    private final int[] uploaded = new int[EMITTERS.length];
    private final float[] birthColours = new float[15];
    private OdysseyMotion previous;

    OdysseyRenderer(WaveRenderer renderer, AssetManager assets) throws Exception {
        strips = renderer.program(assets, "odysseyStrip.vert", "odysseyStrip.frag");
        shade = renderer.program(assets, "odysseyShade.vert", "odysseyShade.frag");
        distortion = renderer.program(assets, "odysseyDistort.vert", "sceneBlend.frag");
        glGenTextures(2, texture, 0);
        glBindTexture(GL_TEXTURE_2D, texture[1]);
        FibreRenderer.uploadField();
        glBindTexture(GL_TEXTURE_2D, texture[0]);
        glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGBA32F, 3 * OdysseyMotion.SLOTS, EMITTERS.length);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
    }

    @Override public void draw(WaveScene scene, float background, float light, int displayShortSide,
                               WaveRenderer.Target target) {
        target.bind();
        glBindVertexArray(0);
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_CULL_FACE);
        glDisable(GL_SCISSOR_TEST);
        glDisable(GL_BLEND);
        int preset = scene.musicVariant(WallpaperSettings.MUSIC_ODYSSEY);
        int sky = BACKGROUNDS[preset];
        float scale = background / 255f;
        glClearColor((sky >> 16) * scale, (sky >> 8 & 255) * scale, (sky & 255) * scale, 1);
        glClear(GL_COLOR_BUFFER_BIT);
        OdysseyMotion motion = scene.odysseyMotion;
        if (motion == null || (background <= 0 && light <= 0)) return;
        if (motion != previous) {
            Arrays.fill(uploaded, 0);
            previous = motion;
        }

        strips.use();
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, texture[0]);
        strips.i("uEvents", 0);
        strips.f2("uSize", target.width, target.height);
        strips.f("uLight", light);
        strips.f("uPart", motion.part);
        strips.f("uOpacity", MusicEffect.foregroundOpacity(background, light));
        glEnable(GL_BLEND);
        glBlendEquation(GL_FUNC_ADD);
        glBlendFuncSeparate(GL_ONE, GL_ONE_MINUS_SRC_ALPHA, GL_ZERO, GL_ONE);
        float halfSide = .5f * Math.min(target.width, target.height);
        float spin = preset == 4 ? (float) ((scene.musicTime * 60 * .0005) % (2 * Math.PI)) : 0;
        int lastPalette = -1;
        for (int layer : DRAW_ORDER) {
            if (layer == SHADE) {
                shade.use();
                shade.f2("uSize", target.width, target.height);
                shade.f("uRadius", SHADE_RADIUS[preset]);
                shade.i("uRound", preset == 4 ? 1 : 0);
                shade.f("uPhase", (float) ((motion.tick + motion.fraction) * .016 * .3 % 2));
                glBindTexture(GL_TEXTURE_2D, texture[1]);
                glDrawArrays(GL_TRIANGLE_STRIP, 0, target.width * 9 > target.height * 16 ? 512 : 256);
                strips.use();
                glBindTexture(GL_TEXTURE_2D, texture[0]);
                continue;
            }
            Emitter emitter = EMITTERS[layer];
            OdysseyMotion.EmitterState state = motion.emitters[layer];
            boolean tip = emitter.kind() == RIBBON && motion.part > 0;
            if ((state.count == 0 && !tip) || light <= 0) continue;
            int pending = Math.min(state.count, state.serial - uploaded[layer]);
            if (pending > 0) {
                int first = (state.serial - pending) & (OdysseyMotion.SLOTS - 1);
                int count = Math.min(pending, OdysseyMotion.SLOTS - first);
                upload(motion, layer, first, count);
                if (count < pending) upload(motion, layer, 0, pending - count);
                uploaded[layer] = state.serial;
            }
            Grid grid = GRIDS[emitter.grid()];
            Pose pose = POSES[VIEWS[emitter.views()][preset]];
            if (emitter.palette() != lastPalette) {
                lastPalette = emitter.palette();
                int[] palette = PALETTES[lastPalette];
                for (int p = 0; p < palette.length; p++) {
                    colour(birthColours, 3*p, MATERIALS[palette[p]].birth());
                }
                glUniform3fv(strips.location("uBirth[0]"), 5, birthColours, 0);
                Material material = MATERIALS[palette[preset]];
                int exit = material.exit();
                glUniform4f(strips.location("uExit"), (exit >> 16) / 255f, (exit >> 8 & 255) / 255f,
                        (exit & 255) / 255f, material.distance());
            }
            strips.i("uLayer", layer);
            strips.i("uFirst", state.serial - state.count);
            int skip = state.skippedStrips();
            strips.i("uSkip", skip);
            strips.i("uKind", emitter.kind());
            glUniform3i(strips.location("uGrid"), state.maxColumns, grid.mini(), grid.rows());
            strips.f2("uGaps", grid.gapMini(), grid.gapZ());
            // Share the camera coefficients across every strip and both projected edges.
            float roll = pose.roll() + spin;
            strips.f4("uCamera", (float) Math.cos(pose.pitch()), (float) Math.sin(pose.pitch()),
                    (float) Math.cos(roll), (float) Math.sin(roll));
            strips.f("uFocal", (float) (halfSide / Math.tan(.5 * emitter.fov())));
            glUniform4f(strips.location("uPose"), pose.x(), pose.y(), pose.scaleX(), pose.scaleZ());
            float[] v = state.rendered;
            strips.f("uFade", v[FADE]);
            int warp = v[AMPLITUDE] > 0 ? emitter.shader() : 0;
            strips.i("uWarp", warp);
            if (warp != 0) {
                float phase = state.renderPhase(emitter, motion.fraction);
                glUniform4f(strips.location("uShape"), phase, v[AMPLITUDE], v[FREQ_X], v[FREQ_Z]);
                if (warp == 2) strips.f3("uCellBlend", v[BLEND_X], v[BLEND_Y], v[RATE]);
            }
            strips.f3("uDepth", emitter.depth(), state.renderDistance(motion.fraction), v[EXIT_ALPHA]);
            strips.f("uCenterX", emitter.centerX());
            strips.i("uSpin", emitter.spins() ? 1 : 0);
            if (tip) {
                // Preview the next quad without changing either the birth ring or its upload cursor.
                strips.i("uTipSerial", state.serial);
                strips.f4("uTip", state.nextRotation(v), v[SPREAD], v[ANGLE_SPREAD], (float) state.travel(1));
                strips.f4("uTipBirth", state.phase, v[ALPHA], v[WIDTH], preset);
            }
            int cohorts = state.count + (tip ? 1 : 0);
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, cohorts * state.maxColumns * grid.mini() * grid.rows() - skip);
        }
        motion.events.position(0);
        glDisable(GL_BLEND);
    }

    // The captured 64 x 64 quad mesh warps the shade and strips together before glare.
    // Keep the caller's blend state so a dimmed background can use the same pass.
    void distort(WaveRenderer.Target raw, WaveRenderer.Target dest, int preset) {
        dest.bind();
        distortion.use();
        distortion.i("uSideways", preset == 1 ? 1 : 0);
        float shortSide = Math.min(raw.width, raw.height);
        distortion.f2("uExtent", raw.width * (9f / 16) / shortSide, raw.height / shortSide);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, raw.texture);
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 130, 64);
    }

    private void upload(OdysseyMotion motion, int layer, int slot, int count) {
        motion.events.position((layer * OdysseyMotion.SLOTS + slot) * OdysseyMotion.STRIDE);
        glTexSubImage2D(GL_TEXTURE_2D, 0, 3*slot, layer, 3*count, 1, GL_RGBA, GL_FLOAT, motion.events);
    }

    private static void colour(float[] array, int offset, int rgb) {
        array[offset] = (rgb >> 16) / 255f;
        array[offset + 1] = (rgb >> 8 & 255) / 255f;
        array[offset + 2] = (rgb & 255) / 255f;
    }

    @Override public void release() { glDeleteTextures(2, texture, 0); }
}
