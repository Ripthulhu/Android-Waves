// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.TimeZone;

public final class MonthlyPaletteCheck {
    private static void assertNear(int actual, int expected) {
        for (int shift = 0; shift <= 16; shift += 8)
            assert Math.abs(((actual >> shift) & 255) - ((expected >> shift) & 255)) <= 1;
    }

    public static void main(String[] args) {
        Calendar local = new GregorianCalendar(TimeZone.getTimeZone("UTC"));
        local.set(2024, Calendar.JANUARY, 1, 0, 0, 0);
        assert MonthlyPalette.seed(WallpaperSettings.COLOUR_SYSTEM, local) == 0;
        assert MonthlyPalette.seed(WallpaperSettings.COLOUR_CUSTOM, local) == 0;
        assert MonthlyPalette.seed(-1, local) == 0;
        assert MonthlyPalette.seed(0, local) == 0xff7d8690;
        for (int month = 1; month <= 12; month++) {
            local.set(2024, month - 1, 1, 0, 0, 0);
            int start = MonthlyPalette.seed(month, local);
            int next = MonthlyPalette.seed(month % 12 + 1, local);
            assert (start >>> 24) == 255 && start != next;
            assert MonthlyPalette.seed(0, local) == start;
            local.set(Calendar.DAY_OF_MONTH, 16);
            int blend = MonthlyPalette.seed(0, local);
            assert blend != start && blend != next;
            local.set(Calendar.HOUR_OF_DAY, 23);
            assert MonthlyPalette.seed(0, local) == blend;
            local.set(Calendar.DAY_OF_MONTH, local.getActualMaximum(Calendar.DAY_OF_MONTH));
            assertNear(MonthlyPalette.seed(0, local), next);
            assert MonthlyPalette.seed(month, local) == start;
        }
        // Measured mean noon colours, including both sides of the silver interval.
        local.set(2024, Calendar.DECEMBER, 22);
        assertNear(MonthlyPalette.seed(0, local), 0xff887977);
        local.set(2024, Calendar.DECEMBER, 31);
        assert MonthlyPalette.seed(0, local) == MonthlyPalette.seed(1, local);
        local.set(2025, Calendar.JANUARY, 11);
        assertNear(MonthlyPalette.seed(0, local), 0xff868475);
        local.set(2024, Calendar.JULY, 15, 23, 30, 0);
        assert MonthlyPalette.seed(7, local) == 0xff1d8882;
        int previous = MonthlyPalette.seed(0, local);
        local.setTimeZone(TimeZone.getTimeZone("Europe/Amsterdam"));
        assert MonthlyPalette.seed(0, local) != previous;
        assertNear(MonthlyPalette.seed(0, local), 0xff346f7b);
        assert MonthlyPalette.seed(7, local) == 0xff1d8882;
    }
}
