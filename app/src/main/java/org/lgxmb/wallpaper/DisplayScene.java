// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.view.Display;
import java.util.HashMap;

/** Keeps a display's animation shared across its wallpaper, dream, and fullscreen hosts. */
final class DisplayScene {
    private static final HashMap<Integer, DisplayScene> displays = new HashMap<>();
    final WaveScene scene = new WaveScene();
    final int displayId;
    private int hosts;

    private DisplayScene(int displayId) { this.displayId = displayId; }

    static DisplayScene acquire(int displayId) {
        synchronized (displays) {
            DisplayScene display = displays.computeIfAbsent(displayId, DisplayScene::new);
            display.hosts++;
            return display;
        }
    }

    void release() {
        synchronized (displays) {
            if (--hosts == 0 && displayId != Display.DEFAULT_DISPLAY) displays.remove(displayId, this);
        }
    }

    void disconnected() {
        synchronized (displays) {
            // A late callback for an old display must leave a replacement with the same ID alone.
            if (displayId != Display.DEFAULT_DISPLAY) displays.remove(displayId, this);
        }
    }
}
