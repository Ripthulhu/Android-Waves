// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetManager;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import static android.opengl.GLES30.*;

final class ConsciousThoughtRenderer implements MusicEffect {
    private final WaveRenderer.Program brush;
    private final int[] texture = new int[1];
    private final FloatBuffer positions = ByteBuffer.allocateDirect(
            ConsciousFlock.VISIBLE * (ConsciousFlock.HISTORY + 1) * 2 * Float.BYTES)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();

    ConsciousThoughtRenderer(WaveRenderer renderer, AssetManager assets) throws Exception {
        brush = renderer.program(assets, "consciousTrail.vert", "consciousTrail.frag");
        glGenTextures(1, texture, 0);
        glBindTexture(GL_TEXTURE_2D, texture[0]);
        glTexStorage2D(GL_TEXTURE_2D, 1, GL_RG32F, ConsciousFlock.VISIBLE, ConsciousFlock.HISTORY + 1);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
    }

    @Override public void draw(WaveScene scene, float background, float light, int displayShortSide,
                               WaveRenderer.Target target) {
        target.bind();
        glBindVertexArray(0);
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_CULL_FACE);
        glClearColor(.035f * background,.140f * background,.191f * background,1);
        glClear(GL_COLOR_BUFFER_BIT);
        ConsciousFlock flock = scene.consciousFlock;
        flock.writeTracks(positions);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, texture[0]);
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, ConsciousFlock.VISIBLE, ConsciousFlock.HISTORY + 1,
                GL_RG, GL_FLOAT, positions);
        brush.use();
        brush.i("uTracks", 0);
        brush.f2("uSize", target.width, target.height);
        brush.i("uNewest", flock.newest);
        brush.f("uFraction", flock.sampleFraction());
        brush.f("uLight", light);
        brush.f3("uAudio", scene.musicBands.bass, scene.musicBands.mids, scene.musicBands.highs);
        glEnable(GL_BLEND);
        glBlendEquation(GL_FUNC_ADD);
        glBlendFuncSeparate(GL_ONE, GL_ONE_MINUS_SRC_ALPHA, GL_ZERO, GL_ONE);
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 2 * (ConsciousFlock.HISTORY + 9), ConsciousFlock.VISIBLE);
        glDisable(GL_BLEND);
    }

    @Override public void release() { glDeleteTextures(1, texture, 0); }
}
