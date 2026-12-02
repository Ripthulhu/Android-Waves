// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import static android.app.WallpaperManager.FLAG_LOCK;
import static android.app.WallpaperManager.FLAG_SYSTEM;

import java.util.function.IntConsumer;

/** Reconciles launcher commands with raw wallpaper gestures on the main thread. */
final class WallpaperTaps {
    static final long GRACE_MS = 300;
    private final IntConsumer dispatch;
    private boolean commands, touching, commanded, pending;
    private long multiFinished = -1, fallbackSent = -1;

    WallpaperTaps(IntConsumer dispatch) { this.dispatch = dispatch; }

    static boolean lockScreenOnly(int flags) {
        return (flags & (FLAG_SYSTEM | FLAG_LOCK)) == FLAG_LOCK;
    }

    void reset(boolean preferCommands) {
        commands = preferCommands;
        pending = false;
        touching = commanded = false;
        multiFinished = fallbackSent = -1;
    }

    void down() {
        touching = true;
        commanded = false;
        // While discovering the launcher's input, a late multi-touch command can overlap the next down.
        if (commands) multiFinished = -1;
        fallbackSent = -1;
    }

    boolean finish(int fingers, boolean multiple, long now) {
        touching = false;
        if (multiple) multiFinished = now;
        if (fingers == 0 || (fingers == 1 && commands)) return false;
        // A later completed gesture must not overtake an earlier delayed tap.
        deliverPending();
        if (fingers > 1) {
            dispatch.accept(fingers);
            return false;
        }
        pending = true;
        return true;
    }

    boolean command(boolean multiple, long now) {
        // A primary command can arrive when the final finger of a multi-touch gesture lifts.
        if ((touching && multiple) || recent(multiFinished, now)) return false;
        commands = true;
        pending = false;
        if (!(touching && commanded) && !recent(fallbackSent, now)) dispatch.accept(1);
        commanded = touching;
        return true;
    }

    void flush(long now) {
        if (pending && !touching) fallbackSent = now;
        deliverPending();
    }

    private void deliverPending() {
        if (!pending) return;
        pending = false;
        dispatch.accept(1);
    }

    private static boolean recent(long timestamp, long now) {
        return timestamp >= 0 && now - timestamp < GRACE_MS;
    }
}
