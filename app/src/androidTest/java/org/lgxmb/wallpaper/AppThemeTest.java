// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import static org.junit.Assert.assertEquals;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.view.WindowCompat;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;

public final class AppThemeTest {
    @Test public void wallpaperColourSharingDoesNotRequireAppThemeSupport() {
        assertEquals(0, MainActivity.wallpaperColourHelp(30, "samsung"));
        assertEquals(R.string.match_android_help_samsung, MainActivity.wallpaperColourHelp(31, "samsung"));
        assertEquals(R.string.match_android_help_samsung, MainActivity.wallpaperColourHelp(36, "Samsung"));
        assertEquals(R.string.match_android_help, MainActivity.wallpaperColourHelp(37, "Google"));
        assertEquals(R.string.match_android_help_other, MainActivity.wallpaperColourHelp(31, "Other"));
    }

    @Test public void settingsEntriesUseSavedThemeAndFollowSystemByDefault() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        SharedPreferences app = context.getSharedPreferences("app", Context.MODE_PRIVATE);
        String key = "appTheme";
        boolean hadTheme = app.contains(key);
        int original = app.getInt(key, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
        int system = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        try {
            app.edit().remove(key).commit();
            check(instrumentation, context, system);
            app.edit().putInt(key, AppCompatDelegate.MODE_NIGHT_YES).commit();
            check(instrumentation, context, Configuration.UI_MODE_NIGHT_YES);
            app.edit().putInt(key, AppCompatDelegate.MODE_NIGHT_NO).commit();
            check(instrumentation, context, Configuration.UI_MODE_NIGHT_NO);
            app.edit().putInt(key, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM).commit();
            check(instrumentation, context, system);
        } finally {
            if (hadTheme) app.edit().putInt(key, original).commit();
            else app.edit().remove(key).commit();
            instrumentation.runOnMainSync(() -> AppCompatDelegate.setDefaultNightMode(original));
        }
    }

    private static void check(Instrumentation instrumentation, Context context, int expected) {
        Intent settings = new Intent(context, ScreenSaverOptions.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        MainActivity activity = (MainActivity) instrumentation.startActivitySync(settings);
        try {
            int actual = activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            boolean[] barsAreLight = new boolean[2];
            instrumentation.runOnMainSync(() -> {
                var bars = WindowCompat.getInsetsController(activity.getWindow(), activity.getWindow().getDecorView());
                barsAreLight[0] = bars.isAppearanceLightStatusBars();
                barsAreLight[1] = bars.isAppearanceLightNavigationBars();
            });
            assertEquals(expected, actual);
            assertEquals(expected != Configuration.UI_MODE_NIGHT_YES, barsAreLight[0]);
            assertEquals(expected != Configuration.UI_MODE_NIGHT_YES, barsAreLight[1]);
        } finally {
            instrumentation.runOnMainSync(activity::finish);
            instrumentation.waitForIdleSync();
        }
    }
}
