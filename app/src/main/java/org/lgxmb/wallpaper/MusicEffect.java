// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** Per-surface graphics for a music scene. Animation state belongs to the shared WaveScene. */
interface MusicEffect {
    void draw(WaveScene scene, float background, float light, int displayShortSide, WaveRenderer.Target target);
    default void release() {}
}
