// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;
import androidx.core.content.ContextCompat;

/** Optional player announcements while Gaia owns the screen. No media or notification access. */
final class GaiaTracks extends BroadcastReceiver {
    private static final String MUSIC = "com.android.music.metachanged";
    private static final String POWERAMP = "com.maxmpz.audioplayer.TRACK_CHANGED";
    private final Runnable change;
    private boolean listening;
    private Context registered;
    private long musicId, powerampId, lastTimestamp;

    GaiaTracks(Runnable change) { this.change = change; }

    void listen(Context owner, Handler handler, boolean enabled) {
        if (listening == enabled) return;
        listening = enabled;
        if (enabled) {
            IntentFilter filter = new IntentFilter(MUSIC);
            filter.addAction(POWERAMP);
            try {
                // The render queue can finish after its Activity or Service is destroyed.
                Context context = owner.getApplicationContext();
                ContextCompat.registerReceiver(context, this, filter, null, handler, ContextCompat.RECEIVER_EXPORTED);
                registered = context;
            } catch (RuntimeException unavailable) {
                Log.w("XMBWallpaper", "Player announcements unavailable", unavailable);
            }
        } else {
            musicId = powerampId = lastTimestamp = 0;
            if (registered != null) registered.unregisterReceiver(this);
            registered = null;
        }
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (!listening || !changed(intent, isInitialStickyBroadcast(), System.currentTimeMillis())) return;
        AudioManager audio = context.getSystemService(AudioManager.class);
        if (audio != null && audio.isMusicActive()) change.run();
    }

    // Treat player broadcasts as untrusted hints. Keep only the last positive
    // library ID per format, never titles, paths, queue indices or audio sessions.
    boolean changed(Intent intent, boolean initial, long now) {
        try {
            if (MUSIC.equals(intent.getAction())) {
                long id = intent.getLongExtra("id", 0);
                if (id <= 0) return false;
                long previous = musicId;
                musicId = id;
                return !initial && previous > 0 && previous != id && intent.getBooleanExtra("playing", false);
            }
            if (POWERAMP.equals(intent.getAction())) {
                long time = intent.getLongExtra("ts", 0);
                if (time <= lastTimestamp || time > now) return false;
                // Older Poweramp versions only include realId in the nested track bundle.
                Bundle track = intent.getBundleExtra("track");
                long id = track == null ? intent.getLongExtra("realId", 0) : track.getLong("realId");
                if (id <= 0) return false;
                long previous = powerampId;
                powerampId = id;
                lastTimestamp = time;
                return !initial && previous > 0 && previous != id && now - time <= 2000;
            }
        } catch (RuntimeException malformed) {
            // A malformed or incompatible broadcast must not interrupt rendering.
        }
        return false;
    }
}
