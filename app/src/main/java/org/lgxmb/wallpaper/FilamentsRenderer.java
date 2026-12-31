// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetManager;

import static android.opengl.GLES30.*;

/** Four bundles of light drawn directly into the music scene's color target. */
final class FilamentsRenderer implements MusicEffect {
    private final WaveRenderer.Program backdrop, strands;

    FilamentsRenderer(WaveRenderer renderer, AssetManager assets) throws Exception {
        backdrop = renderer.program(assets, "fullscreenVertex.vert", "filamentsBackdrop.frag");
        strands = renderer.program(assets, "filamentsStrand.vert", "filamentsStrand.frag");
    }

    // At 16:9 each half has 64 intervals before subdivision, or 36 per unit of aspect.
    static int extraSegments(int width, int height) {
        return Math.max(0, (int) Math.ceil(36.0 * Math.max(width, height) / Math.min(width, height)) - 64);
    }

    // Chord error at the tightest bends grows with display height and falls with
    // the square of the subdivision count. Keep the same curve at reduced render scales.
    static int subdivisions(int displayShortSide) {
        return (int) Math.ceil(Math.sqrt(displayShortSide / 256.0));
    }

    @Override public void draw(WaveScene scene, float backgroundLight, float strandLight,
                               int displayShortSide, WaveRenderer.Target destination) {
        destination.bind();
        glBindVertexArray(0);
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_CULL_FACE);
        glDisable(GL_BLEND);
        backdrop.use();
        backdrop.f2("uSize", destination.width, destination.height);
        backdrop.f("uLight", backgroundLight);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        if (strandLight <= 0) return;

        strands.use();
        strands.f2("uSize", destination.width, destination.height);
        int extra = extraSegments(destination.width, destination.height);
        int steps = subdivisions(displayShortSide);
        strands.i("uExtraSegments", extra);
        strands.i("uSubdivisions", steps);
        // Keep the apparent strand width when the scene is rendered below display resolution.
        float displayScale = Math.max(.72f, Math.min(1.8f, displayShortSide / 900f));
        strands.f("uStrandScale", displayScale * Math.min(destination.width, destination.height) / displayShortSide);
        strands.f("uPhase", (float) ((scene.musicTime % 120) / 120));
        strands.f3("uAudio", scene.musicBands.bass, scene.musicBands.mids, scene.musicBands.highs);
        strands.f2("uLight", strandLight, MusicEffect.foregroundOpacity(backgroundLight, strandLight));
        // Overlapping cores keep their hue when several strands cross the same pixel.
        glEnable(GL_BLEND);
        glBlendEquation(GL_FUNC_ADD);
        glBlendFuncSeparate(GL_ONE, GL_ONE_MINUS_SRC_ALPHA, GL_ZERO, GL_ONE);
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 2 + 4 * (64 + extra) * steps, 48);
        glDisable(GL_BLEND);
    }
}
