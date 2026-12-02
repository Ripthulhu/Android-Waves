// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.content.Context;
import android.os.Build;
import androidx.test.platform.app.InstrumentationRegistry;
import java.lang.reflect.Field;
import org.junit.Test;

public final class CanyonAudioTest {
    @Test public void visibleHostRestoresShizukuSettingWhenAnotherHostLeaves() throws Exception {
        assumeTrue(Build.VERSION.SDK_INT >= 29);
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        CanyonAudio visible = new CanyonAudio(context);
        CanyonAudio stale = new CanyonAudio(context);
        // Keep the worker blocked while testing the two render hosts' settings handoff.
        synchronized (CanyonAudio.class) {
            try {
                visible.listenFor(WallpaperSettings.MUSIC_CANYON, true, 0);
                visible.listenFor(WallpaperSettings.MUSIC_CANYON, false, 0);
                stale.listenFor(WallpaperSettings.MUSIC_CANYON, true, 0);
                stale.stop();

                Field captureField = CanyonAudio.class.getDeclaredField("capture");
                captureField.setAccessible(true);
                Object capture = captureField.get(visible);
                Field allowShizuku = capture.getClass().getDeclaredField("allowShizuku");
                allowShizuku.setAccessible(true);
                assertTrue(allowShizuku.getBoolean(capture));

                visible.listenFor(WallpaperSettings.MUSIC_CANYON, false, 0);
                assertFalse(allowShizuku.getBoolean(capture));
            } finally {
                stale.stop();
                visible.stop();
            }
        }
    }
}
