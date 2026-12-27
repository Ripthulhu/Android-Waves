// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** Moving XMB icons overwrite individual cells in the worker's signed 32x16 force field. */
final class IconWind {
    // Per captured object update: tick, occupied cells (bitmask), signed Y force.
    // Left/right move along row 11 from column 6. Up/down move along column 9.
    private static final int[] LEFT = {
        0, 0x0001, 61,  0, 0x0010, -61,
        1, 0x0002, 47,  1, 0x0010, -47,
        2, 0x0002, 36,  2, 0x0020, -36,
        3, 0x0004, 27,  3, 0x0020, -27,
        4, 0x0004, 20,  4, 0x0040, -20,
        5, 0x0004, 15,  5, 0x0040, -15,
        6, 0x0004, 11,  6, 0x0040, -11,
        7, 0x0008, 8,  7, 0x0040, -8,
        8, 0x0008, 6,  8, 0x0040, -6,
        9, 0x0008, 4,  9, 0x0040, -4
    };
    private static final int[] RIGHT = {
        0, 0x0004, -61,  0, 0x0040, 61,
        1, 0x0002, -47,  1, 0x0020, 47,
        2, 0x0002, -36,  2, 0x0010, 36,
        3, 0x0002, -27,  3, 0x0010, 27,
        4, 0x0001, -20,  4, 0x0010, 20,
        5, 0x0001, -15,  5, 0x0010, 15,
        6, 0x0001, -11,  6, 0x0008, 11,
        7, 0x0001, -8,  7, 0x0008, 8,
        8, 0x0001, -6,  8, 0x0008, 6,
        9, 0x0001, -4,  9, 0x0008, 4,
        13, 0x0040, 0
    };
    private static final int[] UP = {
        0, 0x90bd, -124,
        1, 0xc8bb, -124,
        2, 0xc8b7, -124,
        3, 0xc46f, -124,
        4, 0xc26f, -124,
        5, 0xc25f, -124,
        6, 0xc01f, -97,  6, 0x0240, -124,
        7, 0xc01f, -74,  7, 0x0240, -124,
        8, 0xc01f, -55,  8, 0x0040, -123,  8, 0x0200, -124,
        9, 0xc01f, -43,  9, 0x0040, -94,  9, 0x0100, -124,
        10, 0xc01f, -32,  10, 0x0040, -71,  10, 0x0100, -124,
        11, 0xc01f, -24,  11, 0x0040, -54,  11, 0x0100, -120,
        12, 0xc01f, -18,  12, 0x0040, -41,  12, 0x0100, -91,
        13, 0xc01f, -13,  13, 0x0020, -31,  13, 0x0100, -69,
        14, 0xc01f, -10,  14, 0x0020, -23,  14, 0x0100, -52,
        15, 0xc01f, -7,  15, 0x0020, -17,  15, 0x0100, -40,
        16, 0xc01f, -5,  16, 0x0020, -13,  16, 0x0100, -30,
        17, 0x0020, -9,  17, 0x0100, -23,
        18, 0xc01f, -2,  18, 0x0020, -7,  18, 0x0100, -17,
        19, 0x0020, -5,  19, 0x0100, -13,
        20, 0xc01f, -1,  20, 0x0020, -3,  20, 0x0100, -9,
        21, 0x0100, -7,
        22, 0x0100, -5,
        23, 0x0020, -1,  23, 0x0100, -3,
        26, 0x0100, -1
    };
    private static final int[] DOWN = {
        0, 0x0001, -124,  0, 0xc26e, 124,
        1, 0xc4b7, 124,
        2, 0xc8bb, 124,
        3, 0x90bb, 124,
        4, 0x90bd, 124,
        5, 0xa13d, 124,
        6, 0x803f, 97,  6, 0x2100, 124,
        7, 0x803f, 74,  7, 0x2100, 124,
        8, 0x803f, 55,  8, 0x0100, 123,  8, 0x2000, 124,
        9, 0x803f, 43,  9, 0x0100, 94,  9, 0x2000, 124,
        10, 0x803f, 32,  10, 0x0100, 71,  10, 0x2000, 124,
        11, 0x803f, 24,  11, 0x0100, 54,  11, 0x4000, 120,
        12, 0x803f, 18,  12, 0x0100, 41,  12, 0x4000, 91,
        13, 0x803f, 13,  13, 0x0100, 31,  13, 0x4000, 69,
        14, 0x803f, 10,  14, 0x0100, 23,  14, 0x4000, 52,
        15, 0x803f, 7,  15, 0x0100, 17,  15, 0x4000, 40,
        16, 0x803f, 5,  16, 0x0100, 13,  16, 0x4000, 30,
        17, 0x0100, 9,  17, 0x4000, 23,
        18, 0x803f, 2,  18, 0x0100, 7,  18, 0x4000, 17,
        19, 0x0100, 5,  19, 0x4000, 13,
        20, 0x803f, 1,  20, 0x0100, 3,  20, 0x4000, 9,
        21, 0x4000, 7,
        22, 0x4000, 5,
        23, 0x0100, 1,  23, 0x4000, 3,
        26, 0x4000, 1
    };
    private static final int[][] WRITES = {LEFT, RIGHT, UP, DOWN};
    private static final int ROW_START = (11 * 32 + 6) * 3 + 1;
    private static final int COLUMN_START = 9 * 3 + 1;
    private final byte[] idleField;
    final byte[] field;
    private int[] writes;
    private int cursor, tick;
    private boolean horizontal;
    private int nextShift, shift, activeColumns;

    // Portrait crop may hide the XMB icon column altogether. On a new swipe,
    // translate the recorded writes in whole cells, never moving existing wind.
    void setViewport(float scaleX, float pan) {
        nextShift = 0;
        if (scaleX <= 1) return;
        // On the recorded z=-7 plane, column 9's centre is at x=-0.40625.
        float x = pan + scaleX * (2 * 9.5f / 32 - 1);
        float target = Math.max(-.5f, Math.min(.5f, x));
        nextShift = Math.max(-6, Math.min(19, Math.round((target - x) * 16 / scaleX)));
    }
    boolean active;

    IconWind(byte[] idleField) {
        this.idleField = idleField;
        field = idleField.clone();
    }

    void reset() {
        System.arraycopy(idleField, 0, field, 0, field.length);
        writes = null;
        activeColumns = 0;
        active = false;
    }

    void step(int direction) {
        if (direction >= 0 && direction < WRITES.length) {
            if (!active && writes == null) System.arraycopy(idleField, 0, field, 0, field.length);
            writes = WRITES[direction];
            horizontal = direction < 2;
            shift = nextShift;
            activeColumns |= horizontal ? 127 << (6 + shift) : 1 << (9 + shift);
            cursor = tick = 0;
        }
        if (writes == null && !active) return;
        // A subsequent swipe can use a different column. Keep all old trails.
        active = false;
        for (int mask = activeColumns; mask != 0; mask &= mask - 1) {
            int start = Integer.numberOfTrailingZeros(mask) * 3 + 1;
            for (int y = 0; y < 16; y++) decay(start + 96 * y);
        }
        if (!active && writes == null) activeColumns = 0;
        if (writes == null) return;
        while (cursor < writes.length && writes[cursor] == tick) {
            int mask = writes[cursor + 1];
            byte value = (byte) writes[cursor + 2];
            for (; mask != 0; mask &= mask - 1) {
                int slot = Integer.numberOfTrailingZeros(mask);
                field[shift * 3 + (horizontal ? ROW_START + 3 * slot : COLUMN_START + 96 * slot)] = value;
            }
            if (value != 0) active = true;
            cursor += 3;
        }
        tick++;
        if (cursor == writes.length) writes = null;
    }

    private void decay(int cell) {
        field[cell] = (byte) (field[cell] * .98f);
        if (field[cell] != 0) active = true;
    }
}
