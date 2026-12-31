// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageManager;
import androidx.test.platform.app.InstrumentationRegistry;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.Test;

public final class CanyonAudioStartupTest {
    @Test public void delayedStartupSurvivesAHandoffAndStopsWithTheLastHost() throws Exception {
        CountDownLatch checked = new CountDownLatch(1);
        Context context = new ContextWrapper(InstrumentationRegistry.getInstrumentation().getTargetContext()) {
            @Override public Context getApplicationContext() { return this; }
            @Override public int checkSelfPermission(String permission) {
                checked.countDown();
                return PackageManager.PERMISSION_DENIED; // Never attach to real playback.
            }
        };
        CanyonAudio home = new CanyonAudio(context), fullscreen = new CanyonAudio(context);
        Field shared = CanyonAudio.class.getDeclaredField("shared");
        shared.setAccessible(true);
        Thread reader;
        // A preceding test may have just queued its final close.
        synchronized (CanyonAudio.class) { reader = (Thread) shared.get(null); }
        if (reader != null) reader.join(2000);
        try {
            synchronized (CanyonAudio.class) {
                assumeTrue("Requires idle wallpaper audio", shared.get(null) == null);
                // Hold publication until both hosts have finished their first frame.
                home.listenFor(WallpaperSettings.MUSIC_CANYON, false, 0);
                reader = (Thread) shared.get(null);
                assertTrue(home.isListening());
                assertNull(home.history());
                float[] bands = new float[MusicBands.SNAPSHOT_SIZE];
                Arrays.fill(bands, 1);
                assertFalse(home.snapshot(0, 1, bands));
                assertArrayEquals(new float[bands.length], bands, 0f);
                home.stop(true);
                fullscreen.listenFor(WallpaperSettings.MUSIC_CANYON, false, 0);
                assertFalse(home.isListening());
                assertTrue(fullscreen.isListening());
                assertSame(reader, shared.get(null));
            }
            assertTrue(checked.await(3, TimeUnit.SECONDS));
            assertNotNull(fullscreen.history());
            assertNull(home.history());
        } finally {
            home.stop();
            fullscreen.stop();
        }
        reader.join(3000);
        assertFalse(reader.isAlive());
    }
}
