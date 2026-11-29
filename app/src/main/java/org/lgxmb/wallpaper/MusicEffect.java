// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** Per-surface graphics for a music scene. Animation state belongs to the shared WaveScene. */
interface MusicEffect {
    // Equal foreground and background dimming scales RGB once and preserves coverage.
    static float foregroundOpacity(float background, float light) {
        return light < background ? light / background : 1;
    }

    void draw(WaveScene scene, float background, float light, int displayShortSide, WaveRenderer.Target target);
    default void discardHistory() {}
    default void release() {}
}
