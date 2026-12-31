// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import static org.junit.Assert.*;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.ListView;
import androidx.appcompat.app.AlertDialog;
import androidx.test.platform.app.InstrumentationRegistry;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Map;
import org.junit.Test;

public final class SettingsPickerTest {
    @Test public void resumedPickerAppliesSelectionAndRefreshesOtherSettings() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        SharedPreferences prefs = WallpaperSettings.preferences(context);
        Map<String, ?> original = prefs.getAll();
        String month = WallpaperSettings.COLOUR_MONTH, last = WallpaperSettings.LAST_MONTH, time = WallpaperSettings.TIME_MODE;
        Field selector = MainActivity.class.getDeclaredField("selectorDialog");
        selector.setAccessible(true);
        try {
            assertTrue(prefs.edit().putInt(month, 1).putInt(last, 1).putInt(time, 1).commit());
            Intent open = new Intent().setClassName(context, context.getPackageName() + ".WallpaperOptions")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            MainActivity activity = (MainActivity) instrumentation.startActivitySync(open);
            try {
                instrumentation.runOnMainSync(() -> row(activity, R.string.appearance).performClick());
                instrumentation.runOnMainSync(() -> row(activity, R.string.month).performClick());
                AlertDialog dialog = (AlertDialog) selector.get(activity);
                instrumentation.runOnMainSync(() -> {
                    instrumentation.callActivityOnPause(activity);
                    prefs.edit().putInt(time, 2).apply();
                    instrumentation.callActivityOnResume(activity);
                    ListView choices = dialog.getListView();
                    assertTrue(choices.performItemClick(choices.getAdapter().getView(3, null, choices), 3, 3));
                });
                instrumentation.waitForIdleSync();
                assertEquals(4, prefs.getInt(month, -1));
                instrumentation.runOnMainSync(() -> {
                    String april = activity.getResources().getStringArray(R.array.months)[3];
                    String night = activity.getResources().getStringArray(R.array.time_modes)[2];
                    assertTrue(row(activity, R.string.month).getContentDescription().toString().contains(april));
                    assertTrue(row(activity, R.string.time_of_day).getContentDescription().toString().contains(night));
                });
            } finally {
                instrumentation.runOnMainSync(activity::finish);
            }
        } finally {
            SharedPreferences.Editor restore = prefs.edit();
            for (String key : new String[]{month, last, time}) {
                if (original.containsKey(key)) restore.putInt(key, (int) original.get(key));
                else restore.remove(key);
            }
            assertTrue(restore.commit());
        }
    }

    private static View row(MainActivity activity, int title) {
        String prefix = activity.getString(title) + ", ";
        ArrayList<View> matches = new ArrayList<>();
        activity.findViewById(R.id.settings_scroll).findViewsWithText(matches, prefix, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        for (View match : matches) if (match.getContentDescription().toString().startsWith(prefix)) return match;
        throw new AssertionError("Missing row " + activity.getString(title));
    }
}
