// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.SharedPreferences;

enum UpgradeNotice {
    NONE, RECORD_ONLY, SHOW;

    // Independent of the APK version. Advance only when the notice changes.
    static final int REVISION = 46;
    private static final String SEEN = "lastSeenUpgradeNotice";

    static boolean onLaunch(SharedPreferences preferences, boolean freshInstall,
                            boolean launcherEntry, boolean onboardingPending) {
        UpgradeNotice notice = decide(preferences.getInt(SEEN, 0), freshInstall, launcherEntry, onboardingPending);
        if (notice != NONE) preferences.edit().putInt(SEEN, REVISION).apply();
        return notice == SHOW;
    }

    static UpgradeNotice decide(int seen, boolean freshInstall, boolean launcherEntry, boolean onboardingPending) {
        if (seen >= REVISION) return NONE;
        if (freshInstall) return RECORD_ONLY;
        if (!launcherEntry || onboardingPending) return NONE;
        return SHOW;
    }
}
