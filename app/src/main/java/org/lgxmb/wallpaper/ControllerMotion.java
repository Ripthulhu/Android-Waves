// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import static org.lgxmb.wallpaper.WallpaperSettings.MUSIC_CANYON;

/** Render-thread Canyon steering. Both axes stay in controller coordinates through rotation. */
final class ControllerMotion {
    static final float DEAD_ZONE = .16f;
    private float stickX, stickY, viewX, viewY;

    void reset() {
        stickX = stickY = viewX = viewY = 0;
    }

    // The full vector shares one dead zone and travel curve, including diagonals.
    void stick(float right, float up) {
        float radius = (float) Math.sqrt(right * right + up * up);
        if (!Float.isFinite(radius) || radius <= DEAD_ZONE) {
            stickX = stickY = 0;
            return;
        }
        float travel = (Math.min(1, radius) - DEAD_ZONE) / (1 - DEAD_ZONE);
        float gain = travel * (.65f + .35f * travel) / radius;
        stickX = right * gain;
        stickY = up * gain;
    }

    // Called after scene.advance has supplied this frame's phone-only steering.
    void applyCanyon(WaveScene scene, float tiltX, float tiltY) {
        if (scene.musicWeights[MUSIC_CANYON] == 0) {
            viewX = viewY = 0;
            return;
        }
        if (!(scene.visualizerDelta > 0)) return;
        boolean active = scene.visualizer == MUSIC_CANYON;
        float x = active ? combine(stickX, -tiltX) : 0;
        float y = active ? combine(stickY, -tiltY) : 0;
        if (x == 0 && y == 0 && viewX == 0 && viewY == 0) return;
        float ease = 1 - (float) Math.exp(-scene.visualizerDelta / .08f);
        viewX = approach(viewX, x, ease);
        viewY = approach(viewY, y, ease);
        // Phone tilt is already smoothed. Preserve its response in the remaining travel.
        scene.setCanyonView(combine(viewX, scene.canyonTiltX), combine(viewY, scene.canyonPitch()));
    }

    private static float combine(float primary, float secondary) {
        return primary + secondary * (1 - Math.abs(primary));
    }

    private static float approach(float value, float target, float ease) {
        value += (target - value) * ease;
        return target == 0 && Math.abs(value) < .00001f ? 0 : value;
    }
}
