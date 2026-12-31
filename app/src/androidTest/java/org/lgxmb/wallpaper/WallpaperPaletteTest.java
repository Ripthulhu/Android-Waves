// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import android.app.Instrumentation;
import android.app.WallpaperColors;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.Test;

public final class WallpaperPaletteTest {
    private static final String FILE = "wallpaper-palette-test";

    private static final class TestService extends WaveWallpaperService {
        final Calendar date = new GregorianCalendar(2026, Calendar.APRIL, 15);
        BroadcastReceiver calendar;

        TestService(Context context) { attachBaseContext(context); }
        @Override Calendar paletteDate() { return date; }
        @Override public SharedPreferences getSharedPreferences(String name, int mode) {
            return super.getSharedPreferences(FILE, MODE_PRIVATE);
        }
        // ContextCompat uses a permission instead of flags on Android 12.
        @Override public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter,
                                                 String permission, Handler scheduler) {
            return registerReceiver(receiver, filter, permission, scheduler,
                    androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
        }
        @Override public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter,
                                                 String permission, Handler scheduler, int flags) {
            if (!filter.hasAction(Intent.ACTION_DATE_CHANGED))
                return super.registerReceiver(receiver, filter, permission, scheduler, flags);
            assertNull(calendar);
            assertTrue(filter.hasAction(Intent.ACTION_TIME_CHANGED));
            assertTrue(filter.hasAction(Intent.ACTION_TIMEZONE_CHANGED));
            calendar = receiver;
            return null;
        }
        @Override public void unregisterReceiver(BroadcastReceiver receiver) {
            if (calendar == receiver) calendar = null;
            else super.unregisterReceiver(receiver);
        }
    }

    @Test public void dateAndPickerChangesPublishOnlyTheLatestWallpaperColour() throws Exception {
        assumeTrue(Build.VERSION.SDK_INT >= 31);
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context app = instrumentation.getTargetContext();
        TestService service = new TestService(app);
        SharedPreferences prefs = WallpaperSettings.preferences(service);
        prefs.edit().clear().putBoolean(WallpaperSettings.MATCH_ANDROID_COLOURS, true)
                .putInt(WallpaperSettings.COLOUR_MONTH, 0).commit();
        ArrayList<WallpaperColors> sent = new ArrayList<>();
        try {
            publish(instrumentation, () -> {
                service.onCreate();
                WaveWallpaperService.WaveEngine engine = service.new WaveEngine() {
                    @Override public void notifyColorsChanged() { sent.add(onComputeColors()); }
                };
                service.engines.add(engine);
                int previous = engine.onComputeColors().getPrimaryColor().toArgb();
                service.date.add(Calendar.DAY_OF_MONTH, 1);
                service.calendar.onReceive(service, new Intent(Intent.ACTION_DATE_CHANGED));
                int today = engine.onComputeColors().getPrimaryColor().toArgb();
                assertNotEquals(previous, today);
                assertEquals(MonthlyPalette.seed(0, service.date), today);

                prefs.edit().putInt(WallpaperSettings.COLOUR_MONTH, 2).apply();
                assertNull(service.calendar);
                assertEquals(MonthlyPalette.seed(2, service.date), engine.onComputeColors().getPrimaryColor().toArgb());
                prefs.edit().putInt(WallpaperSettings.COLOUR_MONTH, WallpaperSettings.COLOUR_CUSTOM).apply();
                assertNull(engine.onComputeColors());
                prefs.edit().putInt(WallpaperSettings.COLOUR_MONTH, 7).apply();
                assertTrue(sent.isEmpty());
            });
            assertEquals(1, sent.size());
            assertEquals(MonthlyPalette.seed(7, service.date), sent.get(0).getPrimaryColor().toArgb());
            publish(instrumentation, () -> prefs.edit().putBoolean(WallpaperSettings.MATCH_ANDROID_COLOURS, false).apply());
            assertEquals(2, sent.size());
            assertNull(sent.get(1));
        } finally {
            instrumentation.runOnMainSync(service::onDestroy);
            app.deleteSharedPreferences(FILE);
        }
    }

    private static void publish(Instrumentation instrumentation, Runnable edits) throws Exception {
        CountDownLatch flushed = new CountDownLatch(1);
        FutureTask<Void> changes = new FutureTask<>(() -> {
            edits.run();
            new Handler(Looper.getMainLooper()).postDelayed(flushed::countDown, 1100);
            return null;
        });
        instrumentation.runOnMainSync(changes);
        changes.get();
        assertTrue(flushed.await(5, TimeUnit.SECONDS));
    }
}
