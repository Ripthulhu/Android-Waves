// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** The ribbon and both sparkle passes share one visible-time clock. */
final class WaveIntro {
    private static final int HOME = 240; // nominal 60 Hz updates
    // First uninhibited clock refresh in the capture. It retargets the
    // original 7.5 s Home blend from its current value over one second.
    private static final int REFRESH = 355;
    private static final int END = REFRESH + 60;
    private double tick = END;
    float ribbon = 1, sparkles = 1;
    float launch = .19f;

    boolean active() { return tick < END; }

    void start() { sample(0, 1); }

    void advance(double ticks, float homeWeight) {
        sample(tick + ticks, homeWeight);
    }

    private void sample(double time, float homeWeight) {
        if (time >= END || homeWeight == 0) {
            tick = END;
            ribbon = sparkles = 1;
            launch = .19f;
            return;
        }
        tick = time;
        double base = smooth((Math.min(tick, REFRESH) - HOME) / 450.);
        double remaining = (1 - base) * (1 - smooth((tick - REFRESH) / 60.)) * homeWeight;
        sparkles = (float) (1 - remaining);
        launch = (float) (.19 + (3.7496 - .19) * remaining);
        // Before Home, the controller closes 1% of the remaining gap per update.
        ribbon = (float) (1 - Math.pow(.99, Math.min(tick, HOME)) * remaining);
    }

    private static double smooth(double t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }
}
