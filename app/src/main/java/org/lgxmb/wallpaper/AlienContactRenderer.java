// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetManager;
import static android.opengl.GLES30.*;

final class AlienContactRenderer implements MusicEffect {
    private final WaveRenderer.Program program;
    private final AlienCells.Mesh mesh = new AlienCells.Mesh();
    private final int[] vao = new int[1], buffer = new int[1];
    private final float[][] palette = new float[PatternPalette.ALIEN.length][];
    private int uploaded = -1, triangles;
    private float meshHalfWidth;

    AlienContactRenderer(WaveRenderer renderer, AssetManager assets) throws Exception {
        program = renderer.program(assets, "alienCells.vert", "alienCells.frag");
        for (int i = 0; i < palette.length; i++) palette[i] = PatternPalette.unpack(PatternPalette.ALIEN[i]);
        glGenVertexArrays(1, vao, 0);
        glGenBuffers(1, buffer, 0);
        glBindVertexArray(vao[0]);
        glBindBuffer(GL_ARRAY_BUFFER, buffer[0]);
        for (int i = 0; i < 4; i++) {
            glEnableVertexAttribArray(i);
            glVertexAttribPointer(i, i == 3 ? 1 : 2, GL_FLOAT, false, 4*AlienCells.Mesh.STRIDE, 8*i);
            glVertexAttribDivisor(i, 1);
        }
        glBindVertexArray(0);
        glBindBuffer(GL_ARRAY_BUFFER, 0);
    }

    @Override public void draw(WaveScene scene, float background, float light, int displayShortSide,
                               WaveRenderer.Target target) {
        target.bind();
        glDisable(GL_BLEND);
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_CULL_FACE);
        int variant = scene.musicVariant(WallpaperSettings.MUSIC_ALIEN_CONTACT);
        float[] ink = palette[variant];
        glClearColor(ink[0]*background, ink[1]*background, ink[2]*background, 1);
        glClear(GL_COLOR_BUFFER_BIT);
        PatternMotion motion = scene.patternMotion;
        if (motion == null || motion.alien == null || light <= 0) return;
        float halfWidth = Math.max(1440, 540f * target.width / target.height + 1);
        if (uploaded != motion.alien.frame || halfWidth != meshHalfWidth) {
            triangles = mesh.update(motion.alien, halfWidth);
            glBindBuffer(GL_ARRAY_BUFFER, buffer[0]);
            glBufferData(GL_ARRAY_BUFFER, mesh.triangles.remaining()*4, mesh.triangles, GL_DYNAMIC_DRAW);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
            uploaded = motion.alien.frame;
            meshHalfWidth = halfWidth;
        }
        program.use();
        program.f2("uSize", target.width, target.height);
        float gain = Math.max(background, light);
        program.f3("uLight", background, gain, MusicEffect.foregroundOpacity(background, light));
        program.f("uWidthPhase", (float) (.5 - .5*Math.cos(scene.musicTime * Math.PI * .25)));
        glUniform4fv(program.location("uPalette[0]"), ink.length/4, ink, 0);
        glUniform4fv(program.location("uSpread"), 1, motion.spreads, 0);
        glUniform4fv(program.location("uHeight"), 1, motion.heights, 0);
        glUniform4fv(program.location("uCentre"), 1, motion.centres, 0);
        glUniform4fv(program.location("uDotRadii"), 1, motion.dotRadii, 0);
        program.f("uBassWidth", motion.bassWidthAmount);
        glBindVertexArray(vao[0]);
        glDrawArraysInstanced(GL_TRIANGLES, 0, 6, triangles);
        glBindVertexArray(0);
    }

    @Override public void release() {
        glDeleteBuffers(1, buffer, 0);
        glDeleteVertexArrays(1, vao, 0);
    }
}
