// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** Tracks two overlapping contacts until the last finger lifts. */
final class TwoFingerTap {
    private final float slopSquared;
    private int firstId;
    private float firstX, firstY, secondX, secondY;
    private boolean tracking, multiple;

    TwoFingerTap(float touchSlop) { slopSquared = touchSlop * touchSlop; }

    void start(int id, float x, float y) {
        firstId = id;
        firstX = x;
        firstY = y;
        tracking = true;
        multiple = false;
    }

    void addFinger(float x, float y) {
        if (multiple) tracking = false;
        multiple = true;
        secondX = x;
        secondY = y;
    }

    void checkPosition(int id, float x, float y) {
        float dx = x - (id == firstId ? firstX : secondX);
        float dy = y - (id == firstId ? firstY : secondY);
        if (dx * dx + dy * dy > slopSquared) tracking = false;
    }

    boolean tracking() { return tracking; }
    boolean multiple() { return multiple; }

    boolean finish(boolean shortTap) {
        boolean tapped = tracking && multiple && shortTap;
        tracking = false;
        return tapped;
    }

    void reset() { tracking = multiple = false; }
}
