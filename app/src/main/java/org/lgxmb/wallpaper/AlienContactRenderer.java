// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetManager;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import static android.opengl.GLES30.*;

final class AlienContactRenderer implements MusicEffect {
    private final WaveRenderer.Program program;
    private final AlienCells.Mesh mesh = new AlienCells.Mesh();
    private final int[] vao = new int[2], buffer = new int[2];
    private final FloatBuffer disks = ByteBuffer.allocateDirect(AlienCells.SITES * 8)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
    private final float[][] palette = new float[PatternPalette.ALIEN.length][];
    private int uploaded = -1, triangles;
    private AlienCells uploadedCells;
    private float meshHalfWidth;

    AlienContactRenderer(WaveRenderer renderer, AssetManager assets) throws Exception {
        program = renderer.program(assets, "alienCells.vert", "alienCells.frag");
        for (int i = 0; i < palette.length; i++) palette[i] = PatternPalette.unpack(PatternPalette.ALIEN[i]);
        glGenVertexArrays(2, vao, 0);
        glGenBuffers(2, buffer, 0);
        glBindVertexArray(vao[0]);
        glBindBuffer(GL_ARRAY_BUFFER, buffer[0]);
        for (int i = 0; i < 4; i++) {
            glEnableVertexAttribArray(i);
            glVertexAttribPointer(i, i == 3 ? 4 : 2, GL_FLOAT, false, 4*AlienCells.Mesh.STRIDE, 8*i);
            glVertexAttribDivisor(i, 1);
        }
        glBindVertexArray(vao[1]);
        glBindBuffer(GL_ARRAY_BUFFER, buffer[1]);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 2, GL_FLOAT, false, 8, 0);
        glVertexAttribDivisor(0, 1);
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
        if (motion == null || motion.displayCells == null || light <= 0) return;
        AlienCells cells = motion.displayCells;
        // A clipped junction has a two-unit dot plus its antialias fringe.
        // The cell camera spans 1080 / .8 = 1350 local units vertically.
        float halfWidth = Math.max(1440, 675f * target.width / target.height + 16);
        if (uploadedCells != cells || uploaded != cells.frame || halfWidth != meshHalfWidth) {
            triangles = mesh.update(cells, halfWidth, scene.musicTime);
            glBindBuffer(GL_ARRAY_BUFFER, buffer[0]);
            glBufferData(GL_ARRAY_BUFFER, mesh.triangles.remaining()*4, mesh.triangles, GL_DYNAMIC_DRAW);
            AlienCells slow = motion.displaySlowAlien;
            disks.clear();
            for (int i = 0; i < AlienCells.SITES; i++) disks.put(slow.x[i]).put(slow.y[i]);
            disks.flip();
            glBindBuffer(GL_ARRAY_BUFFER, buffer[1]);
            glBufferData(GL_ARRAY_BUFFER, disks.remaining()*4, disks, GL_DYNAMIC_DRAW);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
            uploadedCells = cells;
            uploaded = cells.frame;
            meshHalfWidth = halfWidth;
        }
        program.use();
        program.f2("uSize", target.width, target.height);
        float gain = Math.max(background, light);
        program.f3("uLight", background, gain, MusicEffect.foregroundOpacity(background, light));
        program.f("uWidthPhase", PatternMotion.alienWidthPhase(scene.musicTime));
        glUniform4fv(program.location("uPalette[0]"), ink.length/4, ink, 0);
        glUniform4fv(program.location("uSpread"), 1, motion.spreads, 0);
        glUniform4fv(program.location("uHeight"), 1, motion.heights, 0);
        glUniform4fv(program.location("uCentre"), 1, motion.centres, 0);
        glUniform4fv(program.location("uDotRadii"), 1, motion.dotRadii, 0);
        program.f("uBassWidth", motion.bassWidthAmount);
        glBindVertexArray(vao[0]);
        glDrawArraysInstanced(GL_TRIANGLES, 0, 3, triangles);
        // The slow background disks sit under the instrument ink, with no glare.
        glBindVertexArray(vao[1]);
        glUniform4fv(program.location("uSlowInk"), 1, PatternPalette.ALIEN_SLOW[variant], 0);
        glUniform4fv(program.location("uDotRadii"), 1, motion.slowDotRadii, 0);
        glEnable(GL_BLEND);
        glBlendEquation(GL_FUNC_ADD);
        glBlendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ZERO, GL_ONE);
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 6, 4, AlienCells.SITES);
        glDisable(GL_BLEND);
        glBindVertexArray(vao[0]);
        glUniform4fv(program.location("uDotRadii"), 1, motion.dotRadii, 0);
        glDrawArraysInstanced(GL_TRIANGLES, 3, 3, triangles);
        glBindVertexArray(0);
    }

    @Override public void release() {
        glDeleteBuffers(2, buffer, 0);
        glDeleteVertexArrays(2, vao, 0);
    }
}
