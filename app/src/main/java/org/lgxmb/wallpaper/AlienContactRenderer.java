// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetManager;
import static android.opengl.GLES30.*;

final class AlienContactRenderer implements MusicEffect {
    private final WaveRenderer.Program cells;

    AlienContactRenderer(WaveRenderer renderer, AssetManager assets) throws Exception {
        cells = renderer.program(assets, "alienCells.vert", "alienCells.frag");
    }

    @Override public void draw(WaveScene scene, float background, float light, int displayShortSide,
                               WaveRenderer.Target target) {
        target.bind();
        glBindVertexArray(0);
        glDisable(GL_BLEND);
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_CULL_FACE);
        cells.use();
        cells.f2("uSize", target.width, target.height);
        cells.f2("uLight", background, light);
        cells.f("uTime", (float) scene.musicTime);
        cells.f3("uAudio", scene.musicBands.bass, scene.musicBands.mids, scene.musicBands.highs);
        // A moving triangular lattice has shared Voronoi corners. Six triangles tile each cell.
        glDrawArraysInstanced(GL_TRIANGLES, 0, 18, 24 * 17);
    }
}
