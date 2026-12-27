// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.util.concurrent.ThreadLocalRandom;

/** Preset order from the 3.01 music player's live selector table. */
final class CanyonPresets {
    static final int VOYAGE = 3, VOLVIC = 5;
    // Keep the 46 stock controls intact and append the derived values.
    private static final int CONTROLS = 46;
    static final int YAW = CONTROLS, PITCH = YAW + 1, GRAZING_RGB = PITCH + 1, SIZE = GRAZING_RGB + 3;
    static final String[] GROUP_NAMES = {"Bir A", "Bir B", "Bir C", "Voyage", "Volcano", "Volvic", "Blue"};
    private static final int[] OFFSETS = {0, 4, 8, 12, 22, 26, 31, 35};

    static int count(int group) { return OFFSETS[group + 1] - OFFSETS[group]; }

    static int row(int group, int index) { return OFFSETS[group] + index; }

    static float[][] read(String data) {
        String[] lines = data.trim().split("\n");
        if (lines[0].split(",").length != CONTROLS + 1) throw new IllegalStateException("Invalid Canyon preset header");
        float[][] presets = new float[lines.length - 1][SIZE];
        for (int i = 0; i < presets.length; i++) {
            String[] values = lines[i + 1].split(",");
            if (values.length != CONTROLS + 1) throw new IllegalStateException("Incomplete Canyon preset " + i);
            for (int j = 0; j < CONTROLS; j++) presets[i][j] = Float.parseFloat(values[j + 1]);
            prepare(presets[i]);
        }
        return presets;
    }

    static void prepare(float[] preset) {
        aim(preset);
        for (int c = 0; c < 3; c++) preset[GRAZING_RGB + c] = preset[8 + c] == 0 ? 1 : 0;
    }

    static void aim(float[] preset) {
        float x = preset[3] - preset[0], y = preset[4] - preset[1], z = preset[5] - preset[2];
        preset[YAW] = (float) Math.atan2(x, z);
        preset[PITCH] = (float) Math.atan2(y, Math.hypot(x, z));
    }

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
