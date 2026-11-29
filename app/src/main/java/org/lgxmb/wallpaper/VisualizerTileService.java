// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

public final class VisualizerTileService extends TileService {
    private BatterySaver batterySaver;

    @Override public void onCreate() {
        super.onCreate();
        batterySaver = new BatterySaver(this, this::updateTile);
    }

    @Override public void onStartListening() {
        super.onStartListening();
        batterySaver.start();
        updateTile();
    }

    @Override public void onStopListening() {
        batterySaver.stop();
        super.onStopListening();
    }

    private void updateTile() {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean saving = batterySaver.isOn();
        tile.setState(saving ? Tile.STATE_UNAVAILABLE : Tile.STATE_INACTIVE);
        if (Build.VERSION.SDK_INT >= 29) tile.setSubtitle(saving ? getText(R.string.battery_saver_on) : null);
        tile.updateTile();
    }

    // The PendingIntent overload is only available on Android 14 and later.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    @SuppressWarnings("deprecation")
    @Override
    public void onClick() {
        if (batterySaver.isOn()) {
            updateTile();
            return;
        }
        Intent intent = new Intent(this, VisualizerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE));
        } else if (isLocked()) {
            unlockAndRun(() -> {
                if (!batterySaver.isOn()) startActivityAndCollapse(intent);
            });
        } else {
            startActivityAndCollapse(intent);
        }
    }
}
