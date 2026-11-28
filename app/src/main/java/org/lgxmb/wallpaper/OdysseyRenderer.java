// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetManager;
import static android.opengl.GLES30.*;

final class OdysseyRenderer implements MusicEffect {
    private final WaveRenderer.Program strips;

    OdysseyRenderer(WaveRenderer renderer, AssetManager assets) throws Exception {
        strips = renderer.program(assets, "odysseyStrip.vert", "odysseyStrip.frag");
    }

    @Override public void draw(WaveScene scene, float background, float light, int displayShortSide,
                               WaveRenderer.Target target) {
        target.bind();
        glBindVertexArray(0);
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_CULL_FACE);
        glDisable(GL_SCISSOR_TEST);
        glClearColor(.038f * background, .020f * background, .022f * background, 1);
        glClear(GL_COLOR_BUFFER_BIT);
        OdysseyMotion motion = scene.odysseyMotion;
        if (light <= 0 || motion == null) return;
        strips.use();
        strips.f2("uSize", target.width, target.height);
        strips.f("uHaloScale", Math.min(target.width, target.height) / 720f);
        strips.i("uTick", motion.tick);
        strips.f("uFraction", (float) motion.fraction);
        strips.f("uLight", light);
        glUniform3fv(strips.location("uHistory[0]"), OdysseyMotion.SAMPLES, motion.history, 0);
        glEnable(GL_BLEND);
        glBlendEquation(GL_FUNC_ADD);
        glBlendFuncSeparate(GL_ONE, GL_ONE, GL_ZERO, GL_ONE);
        strips.i("uKind", 0);
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, 13 * 18);
        strips.i("uKind", 1);
        // Each bank has four emitters with 16, 5, 3 and 3 pulse lanes.
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, 6 * 14 * 27);
        strips.i("uKind", 2);
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 2 * 65, 40);
        glDisable(GL_BLEND);
    }
}
