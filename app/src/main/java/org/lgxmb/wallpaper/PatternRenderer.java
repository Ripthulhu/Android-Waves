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
    private ModularMotion owner;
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
            ModularRoutes.prepareGroups(data.asFloatBuffer());
            glGenTextures(1, layout, 0);
            glBindTexture(GL_TEXTURE_2D, layout[0]);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
            glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA32F,3,bars,0,GL_RGBA,GL_FLOAT,data);
            glBindTexture(GL_TEXTURE_2D,0);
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
        ModularMotion modular = mode == WallpaperSettings.MUSIC_MODULAR ? scene.modularMotion : null;
        if (light <= 0) {
            glClearColor(ink[0]*background, ink[1]*background, ink[2]*background, 1);
            glClear(GL_COLOR_BUFFER_BIT);
            return;
        }
        if (modular != null) {
            drawModularFrame(modular, target, variant, ink, background, light);
            return;
        }
        glClearColor(ink[0]*background, ink[1]*background, ink[2]*background, 1);
        glClear(GL_COLOR_BUFFER_BIT);
        if (mode == WallpaperSettings.MUSIC_MODULAR) return;
        program.use();
        program.f2("uSize", target.width, target.height);
        program.f("uLight", light);
        program.f("uOpacity", MusicEffect.foregroundOpacity(background, light));
        glEnable(GL_BLEND);
        glBlendEquation(GL_FUNC_ADD);
        glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
        if (scene.patternMotion != null) {
            PatternMotion motion = scene.patternMotion;
            motion.sampleOrbits(scene.musicTime);
            program.f2("uOrbit", motion.ringAngle, motion.hatAngle);
            glUniform4fv(program.location("uJumpPhase[0]"), motion.jumpPhase.length/4, motion.jumpPhase, 0);
            glUniform4fv(program.location("uHatPhase[0]"), 128, motion.displayHats, 0);
            program.f3("uAudio", motion.audio[0], motion.audio[1], motion.audio[2]);
            program.f3("uKick", motion.audio[3], motion.audio[4], motion.audio[5]);
            float snap = motion.dotSnap < .001f ? 0 : motion.dotSnap;
            program.f3("uDotResponse", motion.dotScale, motion.dotTint, snap);
            glUniform4fv(program.location("uPalette[0]"), ink.length/4, ink, 0);
            glUniform2fv(program.location("uTurn[0]"), 6, motion.displayTurns, 0);
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, layout[0]);
            program.i("uShapes", 0);
            program.i("uMarks", 0);
            program.i("uShapePass", 1);
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, 516);
            program.i("uMarks", 1);
            program.i("uShapePass", 0);
            program.i("uFirstMark", 0);
            if (snap > 0) {
                // Only the inner S6 dots quantize individual vertices.
                glDrawArraysInstanced(GL_TRIANGLE_FAN, 0, 39, 128);
                program.i("uFirstMark", 128);
            }
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, (snap > 0 ? 120 : 248) + 512);
            if (motion.accentOpacity > 0) {
                program.i("uMarks", 2);
                program.i("uShapePass", 1);
                program.f2("uBassAccent", motion.accentTurn, motion.accentOpacity);
                glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, 256);
            }
            boolean balls = motion.ballOpacity > .0001f;
            boolean snare = motion.snareOpacity > .0001f;
            if (balls || snare) {
                program.i("uShapePass", 0);
                program.i("uBallVariant", variant);
            }
            if (balls) {
                motion.sampleBalls(scene.musicTime, target.width, target.height);
                program.i("uMarks", 3);
                program.i("uFirstMark", 0);
                program.f("uBallOpacity", motion.ballOpacity);
                glUniform4fv(program.location("uBallXY[0]"), motion.ballCentres.length/4, motion.ballCentres, 0);
                glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 72, (snare ? 1 : 2) * PatternMotion.BALLS);
            }
            // The snare loops sit between the two H5 outlines in the draw order.
            if (snare) {
                program.i("uMarks", 4);
                program.f4("uSnare", motion.snareOrbit, motion.snareTurn, motion.snareWobble, motion.snareOpacity);
                glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 2 * (7 * 24 + 1), 27);
                if (balls) {
                    program.i("uMarks", 3);
                    program.i("uFirstMark", PatternMotion.BALLS);
                    glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 72, PatternMotion.BALLS);
                }
            }
            glBindTexture(GL_TEXTURE_2D, 0);
        }
        glDisable(GL_BLEND);
    }

    private void drawModularFrame(ModularMotion motion, WaveRenderer.Target target, int variant,
                                  float[] ink, float background, float light) {
        float clear = motion.clearAlpha(variant);
        float opacity = MusicEffect.foregroundOpacity(background, light);
        if (clear >= .9999f) {
            if (history != null) discardHistory();
            glClearColor(ink[0]*background, ink[1]*background, ink[2]*background, 1);
            glClear(GL_COLOR_BUFFER_BIT);
            drawModular(motion.display(), target, ink, light, background*(1-opacity));
        } else {
            // Trails need continuous alpha even on an RGB10_A2 display.
            int format = target.format == GL_RGB10_A2 ? GL_RGBA8 : target.format;
            if (history != null && (history.width != target.width || history.height != target.height
                    || history.format != format)) discardHistory();
            boolean resume = owner == motion && lastVariant == variant && lastFrame <= motion.frame
                    && motion.frame - lastFrame <= ModularMotion.MAX_TICKS;
            long first = resume ? lastFrame + 1 : (motion.frame < ModularMotion.MAX_TICKS ? 0 : motion.frame);
            boolean carry = resume && history != null;
            if (history == null) history = new WaveRenderer.Target(target.width, target.height, format);
            if (first <= motion.frame) history.bind();
            // A 30 Hz draw spans two independent paints, each with its own pose and decay.
            for (long tick = first; tick <= motion.frame; tick++) {
                float decay = motion.clearAlpha(variant, tick);
                if (decay >= .9999f) {
                    // A non-trail tick would have discarded the history.
                    carry = false;
                    continue;
                }
                if (!carry) {
                    glClearColor(0,0,0,0);
                    glClear(GL_COLOR_BUFFER_BIT);
                } else {
                    fade.use();
                    fade.f4("uBackground", 0,0,0,decay);
                    glEnable(GL_BLEND);
                    glBlendEquation(GL_FUNC_ADD);
                    glBlendFunc(GL_ZERO, GL_ONE_MINUS_SRC_ALPHA);
                    glDrawArrays(GL_TRIANGLES, 0, 3);
                }
                drawModular(motion.paint(tick), history, ink, 1, 0);
                carry = true;
            }
            presentHistory(motion, target, ink, background, light, opacity, clear);
        }
        owner = motion;
        lastFrame = motion.frame;
        lastVariant = variant;
        glDisable(GL_BLEND);
    }

    private void presentHistory(ModularMotion motion, WaveRenderer.Target target, float[] ink,
                                float background, float light, float opacity, float clear) {
        float fraction = motion.fraction;
        float retained = fraction > 0 ? 1-clear : 1;
        target.bind();
        glDisable(GL_BLEND);
        present.use();
        present.f3("uBackground", ink[0]*background, ink[1]*background, ink[2]*background);
        present.f2("uLight", light*retained, opacity*retained);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D,history.texture);
        glDrawArrays(GL_TRIANGLES,0,3);
        glBindTexture(GL_TEXTURE_2D,0);
        // Composite all projected layers over a full tick of decay first. Mixing
        // the two complete images once preserves the colour of overlapping bars.
        if (fraction > 0) {
            drawModular(motion.display(), target, ink, light, background*(1-opacity));
            present.use();
            present.f2("uLight", light, opacity);
            glBindTexture(GL_TEXTURE_2D,history.texture);
            glBlendColor(fraction,fraction,fraction,fraction);
            glBlendFunc(GL_ONE_MINUS_CONSTANT_COLOR, GL_CONSTANT_COLOR);
            glDrawArrays(GL_TRIANGLES,0,3);
            glBindTexture(GL_TEXTURE_2D,0);
        }
    }

    @Override public void discardHistory() {
        WaveRenderer.dispose(history);
        history = null;
        owner = null;
        lastFrame = -1;
    }

    // Non-trail poses still draw through the stencil. Only drop it when Modular leaves the scene.
    void discardStencil() {
        if (stencil[0] == 0) return;
        glDeleteRenderbuffers(1,stencil,0);
        stencil[0] = stencilWidth = stencilHeight = 0;
    }

    private void drawModular(ModularMotion.Pose[] poses, WaveRenderer.Target target, float[] ink,
                             float light, float lift) {
        program.use();
        program.f2("uSize", target.width, target.height);
        program.f("uLight", 1);
        program.f("uOpacity", 1);
        glEnable(GL_BLEND);
        glBlendEquation(GL_FUNC_ADD);
        glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, layout[0]);
        program.i("uLayout",0);
        if (stencilWidth != target.width || stencilHeight != target.height) {
            if (stencil[0] == 0) glGenRenderbuffers(1,stencil,0);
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
        for (int i=0; i<poses.length; i++) {
            ModularMotion.Pose pose = poses[i];
            if (pose.opacity <= 0) continue;
            glStencilFunc(GL_GREATER,i+1,0xff);
            int offset = 4*(i+1);
            glUniform4f(program.location("uInk"), ink[offset]*light + ink[0]*lift,
                    ink[offset+1]*light + ink[1]*lift, ink[offset+2]*light + ink[2]*lift, pose.opacity);
            glUniform4fv(program.location("uEntry[0]"),32,pose.entry,0);
            glUniform3fv(program.location("uChannels"),1,pose.channels,0);
            program.i("uActive",pose.contactCount);
            if (pose.contactCount > 0)
                glUniform4fv(program.location("uContacts[0]"),pose.contactCount,pose.contacts,0);
            program.i("uMarks",1);
            int first = ModularRoutes.FIRST_BAR[i];
            program.i("uFirst",first);
            glDrawArraysInstanced(GL_TRIANGLE_STRIP,0,4,ModularRoutes.FIRST_BAR[i+1]-first);
            if (pose.active == 0) continue;
            glUniform2iv(program.location("uEnds[0]"),pose.active,pose.barEnds,0);
            glUniform2fv(program.location("uTips[0]"),pose.active,pose.tips,0);
            program.i("uMarks",0);
            glDrawArraysInstanced(GL_TRIANGLE_STRIP,0,128,pose.active);
        }
        glDisable(GL_STENCIL_TEST);
        glFramebufferRenderbuffer(GL_FRAMEBUFFER,GL_STENCIL_ATTACHMENT,GL_RENDERBUFFER,0);
        glBindTexture(GL_TEXTURE_2D,0);
    }

    @Override public void release() {
        discardHistory();
        if (layout[0] != 0) glDeleteTextures(1,layout,0);
        discardStencil();
    }
}
