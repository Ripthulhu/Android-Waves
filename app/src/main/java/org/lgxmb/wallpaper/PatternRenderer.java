// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetManager;

import static android.opengl.GLES30.*;

/** Curves are instanced strips. Dots and straight bars use one round-ended quad each. */
final class PatternRenderer implements MusicEffect {
    private final WaveRenderer.Program program;
    private final float red, green, blue;
    private final int segments, curves, marks;

    static PatternRenderer allseeing(WaveRenderer renderer, AssetManager assets) throws Exception {
        return new PatternRenderer(renderer, assets, "allseeing.vert", 5, 37, 45, 64, 308, 440);
    }

    static PatternRenderer modular(WaveRenderer renderer, AssetManager assets) throws Exception {
        return new PatternRenderer(renderer, assets, "modular.vert", 254, 235, 235, 40, ModularMotion.CABLES, 108);
    }

    private PatternRenderer(WaveRenderer renderer, AssetManager assets, String vertex,
                            int red, int green, int blue, int segments, int curves, int marks) throws Exception {
        program = renderer.program(assets, vertex, "patternStroke.frag");
        this.red = red / 255f;
        this.green = green / 255f;
        this.blue = blue / 255f;
        this.segments = segments;
        this.curves = curves;
        this.marks = marks;
    }

    @Override public void draw(WaveScene scene, float background, float light,
                               int displayShortSide, WaveRenderer.Target target) {
        target.bind();
        glBindVertexArray(0);
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_CULL_FACE);
        glClearColor(red * background, green * background, blue * background, 1);
        glClear(GL_COLOR_BUFFER_BIT);
        if (light <= 0f) return;
        program.use();
        program.f2("uSize", target.width, target.height);
        program.f("uTime", (float) scene.musicTime);
        program.f3("uAudio", scene.musicBands.bass, scene.musicBands.mids, scene.musicBands.highs);
        program.f("uLight", light);
        int ages = program.location("uPatchAge[0]");
        if (ages >= 0) glUniform1fv(ages, ModularMotion.CABLES, scene.modularMotion.ages, 0);
        glEnable(GL_BLEND);
        glBlendEquation(GL_FUNC_ADD);
        glBlendFuncSeparate(GL_ONE, GL_ONE_MINUS_SRC_ALPHA, GL_ZERO, GL_ONE);
        program.i("uMarks", 0);
        program.i("uSegments", segments);
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 2 * (segments + 1), curves);
        program.i("uMarks", 1);
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, marks);
        glDisable(GL_BLEND);
    }
}
