// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.PowerManager;
import androidx.core.content.ContextCompat;

/** Observes the system setting while its caller is active. */
final class BatterySaver extends BroadcastReceiver {
    private final Context context;
    private final PowerManager power;
    private final Runnable changed;
    private boolean listening;

    BatterySaver(Context context, Runnable changed) {
        this.context = context;
        this.power = context.getSystemService(PowerManager.class);
        this.changed = changed;
    }

    boolean isOn() { return power.isPowerSaveMode(); }

    void start() {
        if (listening) return;
        ContextCompat.registerReceiver(context, this, new IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED);
        listening = true;
    }

    void stop() {
        if (!listening) return;
        context.unregisterReceiver(this);
        listening = false;
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (listening) changed.run();
    }
}
