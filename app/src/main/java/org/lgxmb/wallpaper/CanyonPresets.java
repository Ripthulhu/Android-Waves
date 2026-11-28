// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.util.concurrent.ThreadLocalRandom;

/** Preset order from the 3.01 music player's live selector table. */
final class CanyonPresets {
    static final int VOYAGE = 3;
    static final String[] GROUP_NAMES = {"Bir A", "Bir B", "Bir C", "Voyage", "Volcano", "Volvic", "Blue"};
    private static final int[] OFFSETS = {0, 4, 8, 12, 22, 26, 31, 35};

    static int count(int group) { return OFFSETS[group + 1] - OFFSETS[group]; }

    static int row(int group, int index) { return OFFSETS[group] + index; }

    static int otherGroup(int current) {
        int next = ThreadLocalRandom.current().nextInt(GROUP_NAMES.length - 1);
        return next >= current ? next + 1 : next;
    }

    static int randomIndex(int group) { return ThreadLocalRandom.current().nextInt(count(group)); }

    static String name(int group, int index) {
        return GROUP_NAMES[group] + (index < 9 ? " 0" : " ") + (index + 1);
    }

    private CanyonPresets() {}
}
