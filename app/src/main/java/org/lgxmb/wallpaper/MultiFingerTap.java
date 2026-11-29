// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.view.MotionEvent;
import android.view.ViewConfiguration;

/** Counts a short tap's contacts when the last finger lifts. */
final class MultiFingerTap {
    private final float slopSquared;
    private final int[] ids = new int[3];
    private final float[] originX = new float[ids.length];
    private final float[] originY = new float[ids.length];
    private int contacts;
    private boolean tracking;

    MultiFingerTap(float touchSlop) { slopSquared = touchSlop * touchSlop; }

    int onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            int i = event.getActionIndex();
            fingerDown(event.getPointerCount(), event.getPointerId(i), event.getX(i), event.getY(i));
        }
        if (action == MotionEvent.ACTION_CANCEL || (event.getFlags() & MotionEvent.FLAG_CANCELED) != 0)
            return finish(false);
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

    void fingerDown(int count, int id, float x, float y) {
        if (count == 1) {
            tracking = true;
            contacts = 0;
        }
        // Once a finger lifts, a new contact no longer increases the previous peak.
        if (count != contacts + 1 || count > ids.length) tracking = false;
        contacts = Math.max(contacts, count);
        if (!tracking) return;
        ids[count - 1] = id;
        originX[count - 1] = x;
        originY[count - 1] = y;
    }

    void checkPosition(int id, float x, float y) {
        for (int i = 0; i < contacts; i++) {
            if (id != ids[i]) continue;
            float dx = x - originX[i];
            float dy = y - originY[i];
            if (dx * dx + dy * dy > slopSquared) tracking = false;
            return;
        }
        tracking = false;
    }

    boolean multiple() { return contacts > 1; }

    int finish(boolean shortTap) {
        int result = tracking && shortTap ? contacts : 0;
        tracking = false;
        return result;
    }

    void reset() {
        contacts = 0;
        tracking = false;
    }
}
