// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;

public final class GaiaTracksTest {
    private final GaiaTracks tracks = new GaiaTracks(() -> {});

    @Test public void delayedStopUsesTheSameApplicationAfterOwnerDestruction() {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext().getApplicationContext();
        int[] calls = new int[2];
        Context registration = new ContextWrapper(app) {
            @Override public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter,
                                                     String permission, Handler scheduler, int flags) {
                calls[0]++;
                return null;
            }
            @Override public void unregisterReceiver(BroadcastReceiver receiver) { calls[1]++; }
        };
        ContextWrapper owner = new ContextWrapper(app) {
            @Override public Context getApplicationContext() { return registration; }
        };
        Handler handler = new Handler(Looper.getMainLooper());
        tracks.listen(owner, handler, true);
        tracks.listen(owner, handler, true);
        // The owner may already have released its own receivers when the queue drains.
        tracks.listen(app, handler, false);
        tracks.listen(app, handler, false);
        org.junit.Assert.assertArrayEquals(new int[]{1, 1}, calls);
    }

    @Test public void initialRepeatAndPausedItemsDoNotCut() {
        Intent song = new Intent("com.android.music.metachanged").putExtra("playing", true);
        assertFalse(tracks.changed(song.putExtra("id", 1L), false, 0));
        assertFalse(tracks.changed(song.putExtra("id", 2L), true, 0));
        assertFalse(tracks.changed(song.putExtra("position", 0), false, 0));
        assertFalse(tracks.changed(song.putExtra("id", -1L), false, 0));
        assertTrue(tracks.changed(song.putExtra("id", 3L), false, 0));
        assertFalse(tracks.changed(song.putExtra("id", 4L).putExtra("playing", false), false, 0));
        assertFalse(tracks.changed(song.putExtra("playing", true), false, 0));
    }

    @Test public void playlistRowsAndOldEventsDoNotCountAsNewSongs() {
        Intent event = new Intent("com.maxmpz.audioplayer.TRACK_CHANGED");
        Bundle track = new Bundle();
        track.putLong("realId", 42);
        assertFalse(tracks.changed(event.putExtra("track", track).putExtra("ts", 10L), true, 5000));
        event.removeExtra("track");
        event.putExtra("realId", 42L).putExtra("id", 64L).putExtra("ts", 5100L);
        assertFalse(tracks.changed(event, false, 5100));
        assertTrue(tracks.changed(event.putExtra("realId", 43L).putExtra("ts", 5200L), false, 5210));
        assertFalse(tracks.changed(event.putExtra("realId", 42L).putExtra("ts", 5150L), false, 5220));
        assertFalse(tracks.changed(event.putExtra("ts", 5350L), false, 9000));
    }

    @Test public void hidingGaiaDropsThePreviousItem() {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Handler handler = new Handler(Looper.getMainLooper());
        Intent song = new Intent("com.android.music.metachanged").putExtra("playing", true);
        tracks.listen(app, handler, true);
        try {
            tracks.listen(app, handler, true);
            tracks.changed(song.putExtra("id", 1L), true, 0);
        } finally {
            tracks.listen(app, handler, false);
        }
        tracks.listen(app, handler, false);
        assertFalse(tracks.changed(song.putExtra("id", 2L), false, 1));
    }
}
