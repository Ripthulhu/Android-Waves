// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.util.Calendar;

/** Stable sRGB seeds for Android. Never sample animated frames or the phone's own accent. */
final class MonthlyPalette {
    // Mean of each 64 x 32 noon backdrop. Blend with January's actual grey.
    private static final int[] NOON = {
            0xff858585, 0xff8d7f2b, 0xff5a7829, 0xff95606e,
            0xff1e581d, 0xff6b5085, 0xff1d8882, 0xff1f4d74,
            0xff7b4082, 0xff977823, 0xff594324, 0xff964236
    };

    // Dec 23 to Jan 10 falls below Android's chroma threshold. Ease into and out of
    // silver over four days each way to avoid a sudden switch to the default blue.
    private static final int SILVER = 0xff7d8690;
    private static final int[] SILVER_BLEND = {
            0xff8d7c80, 0xff8b7f89, 0xff88828d, 0xff84848f, SILVER,
            0xff7d878a, 0xff7c8785, 0xff7d867f, 0xff818678
    };

    static boolean supports(int mode) {
        return mode >= 0 && mode <= NOON.length;
    }

    static int seed(int mode, Calendar today) {
        if (!supports(mode)) return 0;
        if (mode != 0) return mode == 1 ? SILVER : NOON[mode - 1];

        float position = BackgroundClock.seasonalMonth(today);
        int month = (int) position;
        int day = today.get(Calendar.DAY_OF_MONTH);
        if (month == Calendar.DECEMBER && day >= 23) return SILVER_BLEND[Math.min(4, day - 23)];
        if (month == Calendar.JANUARY && day <= 10) return SILVER_BLEND[Math.max(4, day - 2)];

        // Average monthlyBackground.frag's transition over the 32 texture rows.
        // This runs on calendar changes, independent of brightness and time of day.
        double d = (position - month) * 30 - 15;
        double slope = .1 + 2 * d * d / 45;
        double weight = 0;
        for (int row = 0; row < 32; row++)
            weight += .5 + .5 * Math.tanh(slope * (.1 * d + .5 - (row + .5) / 32));
        weight /= 32;
        int a = NOON[month], b = NOON[(month + 1) % NOON.length];
        // The shader also reduces saturation mid-blend. The noon means already
        // include its first-day factor (d = -15), so apply only the relative change.
        double saturation = (1 - .25 * Math.exp(-.01 * d * d)) / (1 - .25 * Math.exp(-2.25));
        double value = peak(a) + (peak(b) - peak(a)) * weight;
        int rgb = 0xff000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            int from = (a >> shift) & 255, to = (b >> shift) & 255;
            double channel = from + (to - from) * weight;
            rgb |= (int) Math.round(value + (channel - value) * saturation) << shift;
        }
        return rgb;
    }

    private static int peak(int rgb) {
        return Math.max((rgb >> 16) & 255, Math.max((rgb >> 8) & 255, rgb & 255));
    }
}
