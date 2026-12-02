// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;

public final class UpgradeNoticeTest {
    @Test public void existingInstallFinishesSetupBeforeSeeingTheNewNoticeOnce() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String file = "upgrade-notice-test", key = "lastSeenUpgradeNotice";
        SharedPreferences prefs = context.getSharedPreferences(file, Context.MODE_PRIVATE);
        try {
            assertTrue(prefs.edit().putInt(key, 45).commit());
            assertFalse(UpgradeNotice.onLaunch(prefs, false, true, true));
            assertEquals(45, prefs.getInt(key, 0));
            assertFalse(UpgradeNotice.onLaunch(prefs, false, false, false));
            assertTrue(UpgradeNotice.onLaunch(prefs, false, true, false));
            assertEquals(UpgradeNotice.REVISION, prefs.getInt(key, 0));
            assertFalse(UpgradeNotice.onLaunch(prefs, false, true, false));
        } finally {
            assertTrue(prefs.edit().clear().commit());
            context.deleteSharedPreferences(file);
        }
    }
}
