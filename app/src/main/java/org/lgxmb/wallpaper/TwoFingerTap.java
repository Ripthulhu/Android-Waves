// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.view.MotionEvent;
import android.view.ViewConfiguration;

/** Counts a short tap's contacts when the last finger lifts. */
final class TwoFingerTap {
    private final float slopSquared;
    private int firstId;
    private float firstX, firstY, secondX, secondY;
    private boolean tracking, multiple;

    TwoFingerTap(float touchSlop) { slopSquared = touchSlop * touchSlop; }

    int onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL || (event.getFlags() & MotionEvent.FLAG_CANCELED) != 0)
            return finish(false);
        if (action == MotionEvent.ACTION_DOWN) {
            start(event.getPointerId(0), event.getX(), event.getY());
        } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
            int i = event.getActionIndex();
            addFinger(event.getX(i), event.getY(i));
        }
        if (!tracking) return 0;
        for (int i = 0; i < event.getPointerCount(); i++) {
            int id = event.getPointerId(i);
            for (int h = 0; h < event.getHistorySize(); h++)
                checkPosition(id, event.getHistoricalX(i, h), event.getHistoricalY(i, h));
            checkPosition(id, event.getX(i), event.getY(i));
        }
        if (action != MotionEvent.ACTION_UP) return 0;
        return finish(event.getEventTime() - event.getDownTime() < ViewConfiguration.getLongPressTimeout());
    }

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

    int finish(boolean shortTap) {
        if (!tracking) return 0;
        tracking = false;
        if (!shortTap) return 0;
        return multiple ? 2 : 1;
    }

    void reset() { tracking = multiple = false; }
}
