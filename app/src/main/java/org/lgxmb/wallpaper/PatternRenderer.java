// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetManager;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static android.opengl.GLES30.*;

final class PatternRenderer implements MusicEffect {
    private final WaveRenderer.Program program;
    private final int mode;
    private final float[][] palettes;
    private final int[] layout = new int[1], stencil = new int[1];
    private int stencilWidth, stencilHeight;
    private final WaveRenderer.Program fade, present;
    private WaveRenderer.Target history;
    private long lastFrame = -1;
    private int lastVariant;

    static PatternRenderer allseeing(WaveRenderer renderer, AssetManager assets) throws Exception {
        return new PatternRenderer(renderer, assets, WallpaperSettings.MUSIC_ALLSEEING);
    }

    static PatternRenderer modular(WaveRenderer renderer, AssetManager assets) throws Exception {
        return new PatternRenderer(renderer, assets, WallpaperSettings.MUSIC_MODULAR);
    }

    private PatternRenderer(WaveRenderer renderer, AssetManager assets, int mode) throws Exception {
        this.mode = mode;
        boolean modular = mode == WallpaperSettings.MUSIC_MODULAR;
        program = renderer.program(assets, modular ? "modular.vert" : "allseeing.vert", "patternStroke.frag");
        fade = modular ? renderer.program(assets, "fullscreenVertex.vert", "modularFade.frag") : null;
        present = modular ? renderer.program(assets, "fullscreenVertex.vert", "consciousCanvas.frag") : null;
        int[][] banks = modular ? PatternPalette.MODULAR : PatternPalette.ALLSEEING;
        palettes = new float[banks.length][];
        for (int i = 0; i < banks.length; i++) palettes[i] = PatternPalette.unpack(banks[i]);
        if (modular) {
            present.use();
            present.i("uOpaque", 1);
            // Three RGBA texels per bar hold its home position, two widths per side and group offset.
            byte[] rows = WaveRenderer.read(assets, "modular-layout.bin");
            int bars = ModularRoutes.FIRST_BAR[5];
            if (rows.length != bars*48) throw new IllegalStateException("Invalid Modular bar layout");
            ByteBuffer data = ByteBuffer.allocateDirect(rows.length).order(ByteOrder.LITTLE_ENDIAN);
            data.put(rows).flip();
            glGenTextures(1, layout, 0);
            glBindTexture(GL_TEXTURE_2D, layout[0]);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
            glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA32F,3,bars,0,GL_RGBA,GL_FLOAT,data);
            glBindTexture(GL_TEXTURE_2D,0);
            glGenRenderbuffers(1,stencil,0);
        } else {
            // Twelve signed-distance silhouettes measured in the Allseeing GPU capture.
            byte[] shapes = WaveRenderer.read(assets, "allseeing-shapes.bin");
            if (shapes.length != 512 * 384) throw new IllegalStateException("Invalid Allseeing shape atlas");
            ByteBuffer data = ByteBuffer.allocateDirect(shapes.length);
            data.put(shapes).flip();
            glGenTextures(1, layout, 0);
            glBindTexture(GL_TEXTURE_2D, layout[0]);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_R8, 512, 384, 0, GL_RED, GL_UNSIGNED_BYTE, data);
            glBindTexture(GL_TEXTURE_2D, 0);
        }
    }

    @Override public void draw(WaveScene scene, float background, float light,
                               int displayShortSide, WaveRenderer.Target target) {
        target.bind();
        glBindVertexArray(0);
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_CULL_FACE);
        int variant = scene.musicVariant(mode);
        float[] ink = palettes[variant];
        ModularMotion motion = mode == WallpaperSettings.MUSIC_MODULAR ? scene.modularMotion : null;
        if (light <= 0) {
            glClearColor(ink[0]*background, ink[1]*background, ink[2]*background, 1);
            glClear(GL_COLOR_BUFFER_BIT);
            return;
        }
        float alpha = motion == null ? 1 : motion.clearAlpha(variant);
        if (alpha < .9999f) {
            // Trails need continuous alpha, even on devices using an RGB10_A2 display target.
            int format = target.format == GL_RGB10_A2 ? GL_RGBA8 : target.format;
            if (history == null || history.width != target.width || history.height != target.height
                    || history.format != format) {
                discardHistory();
                history = new WaveRenderer.Target(target.width, target.height, format);
            }
            history.bind();
            if (lastFrame >= 0 && motion.frame >= lastFrame && lastVariant == variant) {
                if (motion.frame == lastFrame) {
                    presentHistory(target, ink, background, light);
                    return;
                }
                alpha = 1 - (float) Math.pow(1 - alpha, motion.frame - lastFrame);
            } else alpha = 1;
            lastFrame = motion.frame;
            lastVariant = variant;
        } else {
            if (history != null) discardHistory();
            alpha = 1;
        }
        if (alpha == 1) {
            if (history != null) glClearColor(0,0,0,0);
            else glClearColor(ink[0]*background, ink[1]*background, ink[2]*background, 1);
            glClear(GL_COLOR_BUFFER_BIT);
        } else {
            fade.use();
            fade.f4("uBackground", 0,0,0,alpha);
            glEnable(GL_BLEND);
            glBlendEquation(GL_FUNC_ADD);
            glBlendFunc(GL_ZERO, GL_ONE_MINUS_SRC_ALPHA);
            glDrawArrays(GL_TRIANGLES, 0, 3);
        }
        program.use();
        program.f2("uSize", target.width, target.height);
        program.f("uLight", history != null ? 1 : light);
        program.f("uOpacity", history != null ? 1 : MusicEffect.foregroundOpacity(background, light));
        glEnable(GL_BLEND);
        glBlendEquation(GL_FUNC_ADD);
        glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
        if (mode == WallpaperSettings.MUSIC_MODULAR) {
            if (scene.modularMotion != null) drawModular(scene.modularMotion, target, ink);
        } else if (scene.patternMotion != null) {
            MusicBands bands = scene.musicBands;
            program.f("uTime", (float) scene.musicTime);
            glUniform4fv(program.location("uHatPhase[0]"), 128, scene.patternMotion.hatPhase, 0);
            program.f3("uAudio", bands.input(0,0), bands.input(3,3), bands.input(1,4));
            glUniform4fv(program.location("uPalette[0]"), ink.length/4, ink, 0);
            glUniform2fv(program.location("uTurn[0]"), 6, scene.patternMotion.turns, 0);
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, layout[0]);
            program.i("uShapes", 0);
            program.i("uMarks", 0);
            program.i("uShapePass", 1);
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, 516);
            program.i("uMarks", 1);
            program.i("uShapePass", 0);
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, 248+512);
            if (scene.patternMotion.accentOpacity > 0) {
                program.i("uMarks", 2);
                program.i("uShapePass", 1);
                program.f2("uBassAccent", scene.patternMotion.accentTurn, scene.patternMotion.accentOpacity);
                glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, 256);
            }
            glBindTexture(GL_TEXTURE_2D, 0);
        }
        glDisable(GL_BLEND);
        if (history != null) presentHistory(target, ink, background, light);
    }

    // Apply display gains after accumulating the bars so a brightness fade preserves their trails.
    private void presentHistory(WaveRenderer.Target target, float[] ink, float background, float light) {
        target.bind();
        glDisable(GL_BLEND);
        present.use();
        present.f3("uBackground", ink[0]*background, ink[1]*background, ink[2]*background);
        present.f2("uLight", light, MusicEffect.foregroundOpacity(background, light));
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D,history.texture);
        glDrawArrays(GL_TRIANGLES,0,3);
        glBindTexture(GL_TEXTURE_2D,0);
    }

    @Override public void discardHistory() {
        WaveRenderer.dispose(history);
        history = null;
        lastFrame = -1;
    }

    private void drawModular(ModularMotion motion, WaveRenderer.Target target, float[] ink) {
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, layout[0]);
        program.i("uLayout",0);
        if (stencilWidth != target.width || stencilHeight != target.height) {
            glBindRenderbuffer(GL_RENDERBUFFER,stencil[0]);
            glRenderbufferStorage(GL_RENDERBUFFER,GL_STENCIL_INDEX8,target.width,target.height);
            glBindRenderbuffer(GL_RENDERBUFFER,0);
            stencilWidth = target.width;
            stencilHeight = target.height;
        }
        glFramebufferRenderbuffer(GL_FRAMEBUFFER,GL_STENCIL_ATTACHMENT,GL_RENDERBUFFER,stencil[0]);
        glEnable(GL_STENCIL_TEST);
        glStencilMask(0xff);
        glClearStencil(0);
        glClear(GL_STENCIL_BUFFER_BIT);
        glStencilOp(GL_KEEP,GL_KEEP,GL_REPLACE);
        for (int i=0; i<motion.layers.length; i++) {
            ModularMotion.Layer layer = motion.layers[i];
            if (layer.opacity <= 0) continue;
            glStencilFunc(GL_GREATER,i+1,0xff);
            int offset = 4*(i+1);
            glUniform4f(program.location("uInk"),ink[offset],ink[offset+1],ink[offset+2],layer.opacity);
            glUniform4fv(program.location("uEntry[0]"),32,layer.entry,0);
            glUniform3fv(program.location("uChannels"),1,layer.channels,0);
            program.i("uMarks",1);
            int first = ModularRoutes.FIRST_BAR[i];
            program.i("uFirst",first);
            glDrawArraysInstanced(GL_TRIANGLE_STRIP,0,4,ModularRoutes.FIRST_BAR[i+1]-first);
            if (layer.active == 0) continue;
            glUniform2iv(program.location("uEnds[0]"),layer.active,layer.barEnds,0);
            glUniform2fv(program.location("uTips[0]"),layer.active,layer.tips,0);
            program.i("uMarks",0);
            glDrawArraysInstanced(GL_TRIANGLE_STRIP,0,128,layer.active);
        }
        glDisable(GL_STENCIL_TEST);
        glFramebufferRenderbuffer(GL_FRAMEBUFFER,GL_STENCIL_ATTACHMENT,GL_RENDERBUFFER,0);
        glBindTexture(GL_TEXTURE_2D,0);
    }

    @Override public void release() {
        discardHistory();
        if (layout[0] != 0) glDeleteTextures(1,layout,0);
        if (stencil[0] != 0) glDeleteRenderbuffers(1,stencil,0);
    }
}
