// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.view.Display;

/** Only an explicitly opened room session can use the phone microphone. */
public final class RoomVisualizerActivity extends VisualizerActivity {
    static final String FROM_CANYON_BROWSER = "fromCanyonBrowser";
    private boolean resumed;

    @Override WaveRenderHost createHost(Display display) {
        return WaveRenderHost.forRoomMicrophone(this, display,
                () -> finishWithMessage(R.string.room_microphone_unavailable));
    }

    @Override boolean canShowScene() { return resumed && hasWindowFocus(); }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        updatePowerState();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        updatePowerState();
    }

    @Override protected void onPause() {
        resumed = false;
        updatePowerState();
        super.onPause();
    }
}
