// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** Physical parameters and rule timing for Odyssey's 44 emitters. The picker uses statuses 0, 2, 4, 5, 7. */
final class OdysseyData {
    static final int RAY = 0, PULSE = 1, RIBBON = 2;
    static final int ALPHA = 0, PERIOD = 1, LENGTH = 2, WIDTH = 3, ROT_SPEED = 4, SPREAD = 5, CHANCE = 6, ANGLE_SPREAD = 7, EXIT_ALPHA = 8, SCROLL = 9;
    static final int COLUMNS = 10, GAP = 11, TAPER = 12;
    static final int FADE = 13, BLEND_X = 14, BLEND_Y = 15, RATE = 16, AMPLITUDE = 17, FREQ_X = 18, FREQ_Z = 19;
    record Material(int birth, int exit, float distance) {}
    record Pose(float x, float y, float pitch, float roll, float scaleX, float scaleZ) {}
    record Grid(int columns, int mini, int rows, float gapZ, float gapMini) {}
    record Rule(int source, int target, float value, float low, float high, float attack, float release,
                int interpolation, float triggerHold, float valueMin) {
        Rule(int source, int target, float value, float low, float high, float attack, float release,
             int interpolation, float triggerHold) {
            this(source, target, value, low, high, attack, release, interpolation, triggerHold, 0);
        }
    }
    record Emitter(int kind, int defaults, int grid, int palette, int views, int rules,
                   int shader, int clones, int cloneIndex, float depth,
                   float fov, float centerX, boolean spins) {}
    static final Material[] MATERIALS = {
            new Material(0xf69700, 0xff2121, 0.02f),
            new Material(0x189463, 0x189463, 0.02f),
            new Material(0x3b3b34, 0x424239, 0.02f),
            new Material(0xd4d4d4, 0xd4d4d4, 0.02f),
            new Material(0xfce1d1, 0x5892a9, 0.013889f),
            new Material(0xeeea45, 0x380b1c, 0.130556f),
            new Material(0xea5452, 0xf40c65, 0.013889f),
            new Material(0x380b1c, 0xeeea45, 0.35f),
            new Material(0x189463, 0x1a57bc, 0.025f),
            new Material(0x189463, 0x117061, 0.025f),
            new Material(0x3b3b34, 0x424239, 0.025f),
            new Material(0xd4d4d4, 0xd4d4d4, 0.025f),
            new Material(0x189463, 0x189463, 0.025f),
            new Material(0x9e5395, 0x466e80, 0.03f),
            new Material(0x189463, 0x189463, 0.03f),
            new Material(0x3b3b34, 0x424239, 0.03f),
            new Material(0xd4d4d4, 0xd4d4d4, 0.03f),
            new Material(0xc869bc, 0x466e80, 0.03f),
            new Material(0x691f17, 0xb3b11c, 0.02f),
            new Material(0xfce1d1, 0x5892a9, 0.052778f),
            new Material(0xf69000, 0xff2121, 0.02f),
            new Material(0xea5452, 0xf40c65, 0.05f),
            new Material(0xfce1d1, 0x5892a9, 0.2f),
            new Material(0xffffff, 0xffffff, 0.236111f),
            new Material(0x189463, 0x189463, 0.236111f),
            new Material(0x3b3b34, 0x424239, 0.236111f),
            new Material(0xd4d4d4, 0xd4d4d4, 0.236111f),
            new Material(0xf40c65, 0xea5452, 0.061111f),
            new Material(0xf69700, 0xf69700, 0.02f),
    };
    static final Pose[] POSES = {
            new Pose(-0.1f, 0.01f, 0.04f, 0, 1, 1),
            new Pose(0.02f, 0.1f, 0.08f, 1.5708f, 1, 1),
            new Pose(0.2f, -0.015f, -0.035f, 0, 1, 1),
            new Pose(-0.02f, -0.2f, -0.04f, 1.5508f, 1, 1),
            new Pose(-0.2f, -0.018f, -0.035f, 0, 1, 1),
            new Pose(-0.02f, 0.2f, -0.04f, 1.5508f, 1, 1),
            new Pose(0.018f, 0.01f, 0.04f, 0, 1, 1),
            new Pose(0.02f, -0.018f, 0.08f, 1.5708f, 1, 1),
            new Pose(0, -0.015f, -0.04f, 0, 1, 1),
            new Pose(-0.02f, 0, -0.08f, 1.5708f, 1, 1),
            new Pose(0.1f, -0.015f, -0.04f, 0, 1, 1),
            new Pose(-0.02f, -0.1f, -0.08f, 1.5708f, 1, 1),
            new Pose(-0.07f, 0.01f, 0.04f, 0, 1, 1),
            new Pose(0.02f, 0.07f, 0.08f, 1.5708f, 1, 1),
            new Pose(0.07f, 0.01f, 0.04f, 0, -1, 1),
            new Pose(0.02f, -0.07f, 0.08f, 1.5708f, -1, 1),
            new Pose(-0.2f, 0.01f, 0.018f, 0, 1, 1),
            new Pose(0.02f, 0.2f, 0.05236f, 1.5708f, 1, 1),
            new Pose(0.2f, 0.01f, 0.018f, 0, 1, 1),
            new Pose(0.02f, -0.2f, 0.05236f, 1.5708f, 1, 1),
            new Pose(0, 0.01f, 0.04f, 0, 1, 1),
            new Pose(0.02f, 0, 0.08f, 1.5708f, 1, 1),
            new Pose(0, 0.01f, 0.04f, 0, 1, 1.3f),
            new Pose(0.02f, 0, 0.08f, 1.5708f, 1, 1.3f),
            new Pose(-0.006f, -0.015f, -0.04f, 0, 1, 1),
            new Pose(-0.02f, 0.006f, -0.08f, 1.5708f, 1, 1),
            new Pose(-0.025f, -0.015f, -0.04f, 0, 1, 1),
            new Pose(-0.02f, 0.025f, -0.08f, 1.5708f, 1, 1),
            new Pose(0.031f, -0.015f, -0.04f, 0, 1, 1),
            new Pose(-0.02f, -0.031f, -0.08f, 1.5708f, 1, 1),
            new Pose(0.0125f, 0.0125f, 0.04f, 0, 0.25f, 1),
            new Pose(0.02f, 0.0125f, 0.08f, 1.5708f, 0.25f, 1),
            new Pose(-0.093f, -0.015f, -0.04f, 0.05f, 1, 1),
            new Pose(-0.0125f, 0.093f, -0.034907f, 1.5708f, 1, 1),
            new Pose(0, -0.015f, -0.04f, 0, 3.125f, 1),
            new Pose(-0.02f, 0, -0.08f, 1.5708f, 3.125f, 1),
            new Pose(0.0875f, -0.015f, -0.04f, 0.05f, 1, 1),
            new Pose(-0.02f, -0.0875f, -0.08f, 1.5708f, 1, 1),
            new Pose(0.0062f, 0.01f, 0.04f, 0, 1, 1),
            new Pose(0.02f, 0.0062f, 0.08f, 1.5708f, 1, 1),
            new Pose(0.0062f, 0.01f, 0.04f, -3.141593f, 1, 1),
            new Pose(0, -0.01f, -0.04f, -3.141593f, 1, 1),
            new Pose(0, -0.00625f, 0, 0, 1, 1),
            new Pose(0, 0.01f, 0.04f, -3.141593f, 1, 1),
            new Pose(-0.025f, 0.01f, 0.04f, 0, 1, 1),
            new Pose(0.02f, 0.025f, 0.08f, 1.5708f, 1, 1),
            new Pose(-0.00625f, -0.015f, -0.04f, 0, 1, 1),
            new Pose(-0.02f, 0.00625f, -0.08f, 1.5708f, 1, 1),
            new Pose(-0.04f, -0.015f, -0.04f, 0, 1, 1),
            new Pose(-0.02f, 0.04f, -0.08f, 1.5708f, 1, 1),
            new Pose(-0.02f, 0.035f, -0.08f, 1.5708f, 1, 1),
            new Pose(0.0125f, 0.01f, -0.017453f, 0, 1, 5),
            new Pose(0.02f, 0, 0.08f, 1.5708f, 1, 5),
            new Pose(-0.032f, 0.01f, 0.04f, 0, 1, 1),
            new Pose(0.02f, 0.032f, 0.08f, 1.5708f, 1, 1),
            new Pose(-0.032f, 0.01f, 0.04f, -3.141593f, 1, 1),
            new Pose(-0.028f, 0.01f, 0.04f, 0, 1, 1),
            new Pose(0.02f, 0.028f, 0.08f, 1.5708f, 1, 1),
            new Pose(-0.028f, 0.01f, 0.04f, -3.141593f, 1, 1),
            new Pose(0, 0.015f, 0.04f, 0, 1, 1),
            new Pose(0, -0.018f, -0.04f, 0, 1, 1),
            new Pose(-0.0375f, 0.015f, 0.04f, 0, 1, 1),
            new Pose(-0.02f, -0.2f, -0.08f, 1.5708f, 1, 1),
            new Pose(-0.02f, -0.015f, -0.04f, 0, 1, 1),
            new Pose(-0.02f, 0.262f, -0.08f, 1.5708f, 1, 1),
            new Pose(0, 0.05f, 0.04f, 0, 1, 1),
            new Pose(-0.02f, 0.2f, 0.04f, 1.5708f, 1, 1),
            new Pose(0, 0.05f, 0.04f, -3.141593f, 1, 1),
            new Pose(-0.05f, 0.01f, 0.04f, 0, 1, 1),
            new Pose(0.02f, 0.05f, 0.08f, 1.5708f, 1, 1),
    };
    static final Grid[] GRIDS = {
            new Grid(5, 1, 1, 0, 0.001f),
            new Grid(1, 1, 1, 0.003056f, 0.001f),
            new Grid(10, 2, 1, 0, 0.001f),
            new Grid(2, 1, 1, 0.007222f, 0),
            new Grid(15, 1, 6, 0, 0),
            new Grid(20, 10, 1, 0, 0.000414f),
            new Grid(8, 1, 1, 0, 0),
            new Grid(9, 1, 1, 0, 0),
            new Grid(10, 1, 1, 0, 0.001f),
            new Grid(6, 1, 1, 0, 0),
            new Grid(5, 1, 1, 0, 0),
            new Grid(12, 4, 1, 0, 0.000475f),
            new Grid(20, 1, 1, 0, 0.000281f),
            new Grid(10, 10, 1, 0, 0.0004f),
            new Grid(1, 1, 1, 0, 0),
            new Grid(3, 1, 1, 0, 0),
            new Grid(4, 1, 1, 0, 0),
            new Grid(7, 1, 1, 0, 0),
    };
    static final int[][] PALETTES = {
            {0, 1, 2, 3, 4},
            {0, 1, 2, 3, 5},
            {0, 1, 2, 3, 6},
            {0, 1, 2, 3, 7},
            {8, 9, 10, 11, 4},
            {8, 12, 10, 11, 6},
            {8, 12, 10, 11, 7},
            {13, 14, 15, 16, 6},
            {17, 14, 15, 16, 6},
            {18, 1, 2, 3, 6},
            {18, 1, 2, 3, 19},
            {20, 1, 2, 3, 21},
            {0, 1, 2, 3, 21},
            {8, 12, 10, 11, 21},
            {13, 14, 15, 16, 7},
            {18, 1, 2, 3, 22},
            {18, 1, 2, 3, 21},
            {23, 24, 25, 26, 21},
            {8, 12, 10, 11, 27},
            {13, 14, 15, 16, 21},
            {28, 1, 2, 3, 21},
    };
    static final int[][] VIEWS = {
            {0, 1, 0, 0, 0},
            {2, 3, 2, 2, 2},
            {4, 5, 4, 4, 4},
            {6, 7, 6, 6, 6},
            {8, 9, 8, 8, 8},
            {10, 11, 10, 10, 10},
            {12, 13, 12, 12, 12},
            {14, 15, 14, 14, 14},
            {16, 17, 16, 16, 16},
            {18, 19, 18, 18, 18},
            {20, 21, 20, 20, 20},
            {22, 23, 22, 22, 22},
            {24, 25, 24, 24, 24},
            {26, 27, 26, 26, 26},
            {28, 29, 28, 28, 28},
            {30, 31, 30, 30, 30},
            {32, 33, 32, 32, 32},
            {34, 35, 34, 34, 34},
            {36, 37, 36, 36, 36},
            {38, 39, 38, 38, 40},
            {8, 9, 8, 8, 41},
            {42, 21, 42, 42, 41},
            {20, 21, 20, 20, 43},
            {44, 45, 44, 44, 44},
            {46, 47, 46, 46, 46},
            {48, 49, 48, 48, 48},
            {48, 50, 48, 48, 48},
            {51, 52, 51, 51, 51},
            {53, 54, 53, 53, 55},
            {56, 57, 56, 56, 58},
            {59, 49, 59, 59, 59},
            {8, 50, 8, 8, 8},
            {60, 9, 60, 60, 60},
            {61, 62, 61, 61, 61},
            {63, 64, 63, 63, 63},
            {65, 66, 65, 65, 67},
            {68, 69, 68, 68, 68},
    };
    static final float[][] DEFAULTS = {
            {0, 0.2f, 0.025f, 0.12f, 0.5f, 0, 0.075f, 0, 0, 0.06625f, 5, 0, 0.1f, 5, 0, 0, 0, 0, 0, 0},
            {0, 0.08f, 0.01f, 0.1f, 0.5f, 0.252778f, 1, 0, 0, 0.06625f, 1, 0.002222f, 0.5f, 5, 0, 0, 0, 0, 0, 0},
            {0, 0.107778f, 0.01f, 0.1f, 0.5f, 0.252778f, 1, 0, 0, 0.06625f, 1, 0.002222f, 0.5f, 5, 0, 0, 0, 0, 0, 0},
            {0, 2, 0.01f, 0.06f, 0.5f, 0.1f, 0.8f, 0, 0, 0.06625f, 10, 0, 0.05f, 2, 0, 0, 0, 0, 0, 0},
            {0, 1.638889f, 0.01f, 0.06f, 0.5f, 0, 0.8f, 0, 0, 0.06625f, 10, 0, 0.05f, 2, 0, 0, 0, 0, 0, 0},
            {0, 0.8f, 0.108333f, 0.047778f, 0.5f, 0.077778f, 0.5f, 0, 0, 0.06625f, 2, 0.008556f, 0.3f, 5, 0, 0, 0, 0, 0, 0},
            {0, 0.3f, 0.05f, 0.05f, 0.5f, 0.01f, 0.5f, 0, 0, 0.06625f, 15, 0.0043f, 0.2f, 2, 0, 0, 10, 0, 50, 50},
            {0, 0.64f, 0.005f, 0.091667f, 0.5f, 0.01f, 0.708333f, 0, 0, 0.06625f, 20, 0, 0.130556f, 5, 0, 0, 0, 0, 0, 0},
            {0, 0.08f, 0.01f, 0.1f, 0.5f, 0.25f, 1, 0, 0, 0.06625f, 1, 0.002222f, 0.5f, 5, 0, 0, 0, 0, 0, 0},
            {0, 0.024444f, 0.01f, 0.1f, 0.5f, 0.25f, 1, 0, 0, 0.06625f, 1, 0.002222f, 0.5f, 5, 0, 0, 0, 0, 0, 0},
            {0, 0.1f, 0.002f, 0, 0.5f, 0, 1, 0, 0, 0.06f, 8, 0, 0, 2, 0, 0, 4, 0, 50, 60},
            {0, 0.1f, 0.002f, 0, 0.5f, 0, 1, 0, 0, 0.06f, 9, 0, 0, 2, 0, 0, 4, 0, 50, 60},
            {0, 0.4f, 0.019444f, 0.023889f, 0.5f, 0.138889f, 0.5f, 0, 0, 0.06625f, 10, 0.001139f, 0.041667f, 5, 0, 0, 0, 0, 0, 0},
            {0, 1.8f, 0.01f, 0.05f, 0.5f, 0, 0.5f, 0, 0, 0.06625f, 6, 0, 0.2f, 5, 0, 0, 0, 0, 0, 0},
            {0, 2.1f, 0.02f, 0.05f, 0.5f, 0.111111f, 0.5f, 0, 0, 0.06625f, 6, 0, 0.4f, 5, 0, 0, 0, 0, 0, 0},
            {0, 2.4f, 0.03f, 0.05f, 0.5f, 0.222222f, 0.5f, 0, 0, 0.06625f, 6, 0, 0.6f, 5, 0, 0, 0, 0, 0, 0},
            {0, 0.32f, 0.019444f, 0.07f, 0.5f, 0, 0.5f, 0, 0, 0.06625f, 5, 0, 0.461111f, 5, 0, 0, 0, 0, 0, 0},
            {0, 1.6f, 0.016667f, 0.055f, 0.5f, 0.1f, 0.5f, 0, 0, 0.06625f, 12, 0, 0.2f, 2, 0, 0, 10, 0, 40, 60},
            {0, 0.72f, 0.019444f, 0.086667f, 0.5f, 0, 0.5f, 0, 0, 0.06625f, 5, 0, 0.025f, 5, 0, 0, 0, 0, 0, 0},
            {0, 1.2f, 0, 0.04f, 0.5f, 0.1f, 0.1f, 0, 0, 0.0275f, 20, 0.006167f, 0.05f, 5, 0, 0, 0, 0, 0, 0},
            {0, 1.394445f, 0, 0.04f, 0.5f, 0.1f, 0.1f, 0, 0, 0.0275f, 20, 0.006167f, 0.077778f, 5, 0, 0, 0, 0, 0, 0},
            {0, 0.32f, 0.005f, 0.1f, 0.5f, 0.01f, 0.7f, 0, 0, 0.06625f, 10, 0.004917f, 0.05f, 4.694445f, 0.625f, 2.708333f, 1.944446f, 0, 50, 0},
            {0, 1.6f, 0.005f, 0.091667f, 0.5f, 0.01f, 0.708333f, 0, 0, 0.06625f, 20, 0, 0.130556f, 5, 0, 0, 0, 0, 0, 0},
            {0, 0.28f, 0.061111f, 0.001f, -60.000004f, 0.2f, 1, 0, 0, 0.06625f, 1, 0, 0.025f, 5, 0, 0, 0, 0.0001f, 0, 0},
            {0, 0.418889f, 0.061111f, 0.001f, -60.000004f, 0.2f, 1, 0, 0, 0.06625f, 1, 0, 0.025f, 5, 0, 0, 0, 0.0001f, 0, 0},
            {0, 0.1f, 0.003f, 0.002f, 10, 0.02f, 1, 0, 0, 0.06625f, 1, 0, 0.5f, 5, 0, 0, 0, 0, 0, 0},
            {0, 0.11f, 0.003f, 0.002f, 10, 0.02f, 1, 0, 0, 0.06625f, 1, 0, 0.5f, 5, 0, 0, 0, 0, 0, 0},
            {0, 0.05f, 0.002f, 0.003f, -60.000004f, 0.1f, 1, 0, 0, 0.06625f, 1, 0, 0, 5, 0, 0, 0, 0, 0, 0},
            {0, 2, 1.2f, 0.002f, 5, 0.1f, 1, 0, 0, 0.06625f, 3, 0, 0.5f, 5, 0, 0, 0, 0, 0, 0},
            {0, 0.88f, 0.01f, 0.002f, 0, 0.04f, 1, 0, 0, 0.06625f, 1, 0, 0.05f, 5, 0, 0, 0, 0, 0, 0},
            {0, 0.935556f, 0.01f, 0.002f, 0, 0.04f, 1, 0, 0, 0.06625f, 1, 0, 0.05f, 5, 0, 0, 0, 0, 0, 0},
            {0, 0.991112f, 0.01f, 0.002f, 0, 0.04f, 1, 0, 0, 0.06625f, 1, 0, 0.05f, 5, 0, 0, 0, 0, 0, 0},
            {0, 0.2f, 0.002f, 0.006f, -60.000004f, 0.2f, 1, 0, 0, 0.06625f, 1, 0, 0, 5, 0, 0, 0, 0, 0, 0},
            {0, 0.533334f, 0.002f, 0.006f, -60.000004f, 0.2f, 1, 0, 0, 0.06625f, 1, 0, 0, 5, 0, 0, 0, 0, 0, 0},
            {0, 0.4f, 0.022222f, 0.0001f, 10, 0.133333f, 1, 0, 0.119444f, 0.05f, 1, 0, 0.502778f, 5, 0, 0, 0, 0, 0, 0},
            {0, 0.41f, 0.022222f, 0.0001f, 10, 0.133333f, 1, 0, 0.119444f, 0.05f, 1, 0, 0.502778f, 5, 0, 0, 0, 0, 0, 0},
            {0, 0, 0.4f, 0.002f, 2, 0.25f, 1, 0.4f, 0, 0.1f, 8, 0, 0.5f, 2, 0.194444f, 0.458333f, 0, 0.0001f, 0.094444f, 0.294444f},
            {0, 0, 0.4f, 0.002f, 0.3f, 0.055556f, 1, 2.511111f, 0, 0.1f, 8, 0, 0.5f, 2, 0.194444f, 0.458333f, 0, 0.0001f, 0.094444f, 0.294444f},
            {0, 0, 0.4f, 0.005f, 0.277778f, 0.2f, 1, 0.019444f, 0, 0.06f, 3, 0, 0.5f, 2, 0, 0, 0, 0, 0, 0},
            {0, 0, 0.4f, 0.005f, 1.361112f, 0.2f, 1, 0.047222f, 0, 0.06f, 3, 0, 0.5f, 2, 0, 0, 0, 0, 0, 0},
            {0, 0, 0.4f, 0, 2.999999f, 0.2f, 1, 1, 0, 0.1f, 4, 0, 0.5f, 2, 0, 0, 0, 0, 0, 0},
            {0, 0, 0.4f, 0.002f, 0.888889f, 0.15f, 1, 0.4f, 0, 0.1f, 7, 0, 0.5f, 2, 0, 0, 0.277776f, 0, 50, 36.666668f},
    };
    static final Rule[][] RULES = {
            {
                    new Rule(9, ALPHA, 1, 0, 0.6f, 30, 30, 0, -1),
                    new Rule(9, EXIT_ALPHA, 1, 0, 0.6f, 30, 30, 0, -1),
                    new Rule(-1, PERIOD, 0.04f, 0, 1, 1, 0, 0, -1)
            },
            {
                    new Rule(9, LENGTH, 0.02f, 0, 0.6f, 1, 0, 0, -1),
                    new Rule(10, ALPHA, 1, 0, 1, 1, 0, 0, -1),
                    new Rule(10, EXIT_ALPHA, 1, 0, 1, 1, 0, 0, -1)
            },
            {
                    new Rule(11, ALPHA, 1, 0, 0.6f, 30, 0, 0, -1),
                    new Rule(11, EXIT_ALPHA, 1, 0, 0.6f, 30, 0, 0, -1),
                    new Rule(3, PERIOD, 0.2f, 0, 1, 10, 30, 0, -1),
                    new Rule(19, GAP, 0.002f, 0, 1, 10, 30, 0, -1)
            },
            {
                    new Rule(11, ALPHA, 1, 0, 0.6f, 30, 0, 0, -1),
                    new Rule(11, EXIT_ALPHA, 1, 0, 0.6f, 30, 0, 0, -1),
                    new Rule(3, PERIOD, -0.161111f, 0, 1, 10, 30, 0, -1),
                    new Rule(19, GAP, 0.002f, 0, 1, 10, 30, 0, -1)
            },
            {
                    new Rule(14, EXIT_ALPHA, 1, 0, 0.6f, 1, 0, 0, -1),
                    new Rule(-1, PERIOD, 0.16f, 0, 1, 1, 0, 0, -1)
            },
            {
                    new Rule(17, ALPHA, 1, 0, 0.6f, 1, 60, 0, -1),
                    new Rule(17, EXIT_ALPHA, 1, 0, 0.6f, 1, 60, 0, -1)
            },
            {
                    new Rule(19, ALPHA, 1, 0, 0.6f, 1, 60, 0, -1),
                    new Rule(19, EXIT_ALPHA, 1, 0, 0.6f, 1, 60, 0, -1),
                    new Rule(19, CHANCE, 0.1f, 0, 0.6f, 1, 60, 0, -1),
                    new Rule(27, PERIOD, 0.32f, 0, 1, 1, 0, 0, -1),
                    new Rule(3, LENGTH, 0.02f, 0, 1, 1, 0, 0, -1),
                    new Rule(3, WIDTH, 0.083333f, 0, 1, 1, 0, 0, -1),
                    new Rule(11, GAP, 0.005306f, 0, 1, 1, 0, 0, -1)
            },
            {
                    new Rule(19, LENGTH, 0.02f, 0, 1, 1, 0, 0, -1),
                    new Rule(19, ALPHA, 1, 0, 0.6f, 1, 0, 0, -1),
                    new Rule(19, EXIT_ALPHA, 1, 0, 0.6f, 1, 0, 0, -1)
            },
            {
                    new Rule(19, ALPHA, 0.5f, 0.3f, 0.6f, 30, 30, 0, 30),
                    new Rule(19, EXIT_ALPHA, 0.5f, 0.3f, 0.6f, 30, 30, 0, 30),
                    // pulse_h4a_t maps the full H3 input to 0.178571..1 for its spawner.
                    new Rule(19, WIDTH, 0.07f, 0, 1, 30, 60, 0, 10, .178571f),
                    new Rule(19, GAP, 0.003f, 0, 1, 30, 60, 0, 10, .178571f),
                    new Rule(19, TAPER, 0.25f, 0, 1, 30, 60, 0, 10, .178571f)
            },
            {
                    new Rule(22, ALPHA, 1, 0, 0.6f, 20, 20, 0, -1),
                    new Rule(22, EXIT_ALPHA, 1, 0, 0.6f, 20, 20, 0, -1),
                    new Rule(6, LENGTH, 0.102778f, 0, 1, 1, 0, 0, -1),
                    new Rule(6, WIDTH, 0.045556f, 0, 1, 1, 0, 0, -1),
                    new Rule(6, SPREAD, 0.283333f, 0, 1, 1, 0, 0, -1),
                    new Rule(6, COLUMNS, 4, 0, 1, 1, 0, 0, -1),
                    new Rule(6, GAP, 0, 0, 1, 1, 0, 0, -1)
            },
            {
                    new Rule(1, ALPHA, 1, 0, 0.6f, 1, 30, 3, -1),
                    new Rule(1, EXIT_ALPHA, 1, 0, 0.6f, 1, 30, 3, -1),
                    new Rule(0, ALPHA, 1, 0, 1, 1, 30, 3, -1),
                    new Rule(0, EXIT_ALPHA, 1, 0, 1, 1, 30, 3, -1),
                    new Rule(17, LENGTH, 0.02f, 0, 1, 1, 30, 0, -1),
                    new Rule(17, COLUMNS, 6, 0, 1, 1, 30, 0, -1),
                    new Rule(16, LENGTH, 0.033333f, 0, 1, 1, 30, 0, -1),
                    new Rule(16, COLUMNS, 10, 0, 1, 1, 30, 0, -1),
                    new Rule(-1, PERIOD, 0.2f, 0, 1, 1, 30, 0, -1)
            },
            {
                    new Rule(1, ALPHA, 1, 0, 0.6f, 1, 30, 3, -1),
                    new Rule(1, EXIT_ALPHA, 1, 0, 0.6f, 1, 30, 3, -1),
                    new Rule(0, ALPHA, 1, 0, 1, 1, 30, 3, -1),
                    new Rule(0, EXIT_ALPHA, 1, 0, 1, 1, 30, 3, -1),
                    new Rule(17, LENGTH, 0.03f, 0, 1, 1, 30, 0, -1),
                    new Rule(17, COLUMNS, 6, 0, 1, 1, 30, 0, -1),
                    new Rule(16, LENGTH, 0.043333f, 0, 1, 1, 30, 0, -1),
                    new Rule(16, COLUMNS, 10, 0, 1, 1, 30, 0, -1),
                    new Rule(-1, PERIOD, 0.5f, 0, 1, 1, 30, 0, -1)
            },
            {
                    new Rule(1, ALPHA, 1, 0, 0.6f, 1, 30, 3, -1),
                    new Rule(1, EXIT_ALPHA, 1, 0, 0.6f, 1, 30, 3, -1),
                    new Rule(0, ALPHA, 1, 0, 1, 1, 30, 3, -1),
                    new Rule(0, EXIT_ALPHA, 1, 0, 1, 1, 30, 3, -1),
                    new Rule(17, LENGTH, 0.04f, 0, 1, 1, 30, 0, -1),
                    new Rule(17, COLUMNS, 6, 0, 1, 1, 30, 0, -1),
                    new Rule(16, LENGTH, 0.053333f, 0, 1, 1, 30, 0, -1),
                    new Rule(16, COLUMNS, 10, 0, 1, 1, 30, 0, -1),
                    new Rule(-1, PERIOD, 0.8f, 0, 1, 1, 30, 0, -1)
            },
            {
                    new Rule(2, ALPHA, 1, 0, 0.6f, 1, 30, 0, -1),
                    new Rule(2, EXIT_ALPHA, 1, 0, 0.6f, 1, 30, 0, -1),
                    new Rule(10, GAP, 0.005222f, 0, 1, 1, 30, 0, -1),
                    new Rule(10, WIDTH, 0.08f, 0, 1, 1, 30, 0, -1),
                    new Rule(10, LENGTH, 0.05f, 0, 1, 1, 30, 0, -1),
                    new Rule(18, PERIOD, 0.6f, 0, 1, 1, 0, 0, -1)
            },
            {
                    new Rule(4, ALPHA, 1, 0, 0.6f, 1, 30, 0, -1),
                    new Rule(4, EXIT_ALPHA, 1, 0, 0.6f, 1, 30, 0, -1),
                    new Rule(28, PERIOD, 0.08f, 0, 1, 1, 30, 0, -1),
                    new Rule(11, AMPLITUDE, 0.00375f, 0, 1, 30, 30, 0, 30)
            },
            {
                    new Rule(7, ALPHA, 1, 0, 0.6f, 1, 30, 0, -1),
                    new Rule(7, EXIT_ALPHA, 1, 0, 0.6f, 1, 30, 0, -1),
                    new Rule(23, GAP, 0.01f, 0, 1, 1, 30, 0, -1),
                    new Rule(-1, PERIOD, 0.104f, 0, 1, 1, 0, 0, -1)
            },
            {
                    new Rule(25, ALPHA, 1, 0, 0.6f, 1, 0, 1, -1),
                    new Rule(25, EXIT_ALPHA, 0.5f, 0, 0.6f, 1, 0, 1, -1),
                    new Rule(24, PERIOD, 0.04f, 0, 1, 1, 0, 0, -1),
                    new Rule(24, LENGTH, 0.05f, 0, 1, 1, 0, 0, -1),
                    new Rule(25, SCROLL, 0.06625f, 0, 1, 1, 0, 0, -1),
                    new Rule(25, PERIOD, 0.04f, 0, 1, 1, 0, 0, -1),
                    new Rule(25, LENGTH, 0.04f, 0, 1, 1, 0, 0, -1)
            },
            {
                    new Rule(25, ALPHA, 1, 0, 0.6f, 1, 0, 1, -1),
                    new Rule(25, EXIT_ALPHA, 0.5f, 0, 0.6f, 1, 0, 1, -1),
                    new Rule(24, PERIOD, 0.234445f, 0, 1, 1, 0, 0, -1),
                    new Rule(24, LENGTH, 0.05f, 0, 1, 1, 0, 0, -1),
                    new Rule(25, SCROLL, 0.06625f, 0, 1, 1, 0, 0, -1),
                    new Rule(25, PERIOD, 0.234445f, 0, 1, 1, 0, 0, -1),
                    new Rule(25, LENGTH, 0.04f, 0, 1, 1, 0, 0, -1)
            },
            {
                    new Rule(27, ALPHA, 0.8f, 0, 0.6f, 1, 0, 0, -1),
                    new Rule(27, EXIT_ALPHA, 0, 0, 0.6f, 1, 0, 0, -1),
                    new Rule(27, PERIOD, 0.8f, 0, 1, 1, 0, 0, -1),
                    new Rule(27, LENGTH, 0.05f, 0, 1, 1, 0, 0, -1),
                    new Rule(19, PERIOD, 0.8f, 0, 1, 1, 0, 0, -1),
                    new Rule(11, CHANCE, 0.2f, 0, 1, 1, 0, 0, -1),
                    new Rule(29, RATE, 26.944447f, 0, 1, 20.407602f, 0, 1, -1),
                    new Rule(29, AMPLITUDE, 0.0035f, 0, 1, 20.407602f, 0, 1, -1)
            },
            {
                    new Rule(29, ALPHA, 0.8f, 0, 0.6f, 1, 0, 0, -1),
                    new Rule(29, EXIT_ALPHA, 0, 0, 0.6f, 1, 0, 0, -1),
                    new Rule(29, CHANCE, 0.1f, 0, 0.6f, 1, 0, 0, -1),
                    new Rule(21, PERIOD, 0.01f, 0, 1, 1, 0, 0, -1)
            },
            {
                    new Rule(10, ALPHA, 1, 0, 0.6f, 1, 0, 0, -1)
            },
            {
                    new Rule(10, ALPHA, 1, 0, 0.6f, 1, 0, 0, -1),
                    new Rule(2, PERIOD, 0.01f, 0, 1, 1, 0, 0, -1)
            },
            {
                    new Rule(10, ALPHA, 1, 0, 0.6f, 1, 0, 0, -1),
                    new Rule(2, PERIOD, 0.02f, 0, 1, 1, 0, 0, -1)
            },
            {
                    new Rule(23, ALPHA, 1, 0, 0.6f, 1, 0, 0, -1),
                    new Rule(23, EXIT_ALPHA, 0.5f, 0, 0.6f, 1, 0, 0, -1),
                    new Rule(31, LENGTH, 0.01f, 0, 1, 1, 0, 0, -1),
                    new Rule(31, WIDTH, 0.0005f, 0, 1, 1, 0, 0, -1),
                    new Rule(7, PERIOD, 0.01f, 0, 1, 1, 0, 0, -1)
            },
            {
                    new Rule(3, ALPHA, 0.5f, 0, 0.6f, 20, 60, 2, -1),
                    new Rule(3, EXIT_ALPHA, 0.5f, 0, 0.6f, 20, 60, 2, -1)
            },
            {
                    new Rule(28, ALPHA, 1, 0, 0.6f, 1, 0, 0, -1),
                    new Rule(28, EXIT_ALPHA, 1, 0, 0.6f, 1, 0, 0, -1),
                    new Rule(4, LENGTH, 0.04f, 0, 1, 1, 0, 0, -1),
                    new Rule(4, WIDTH, 0.002f, 0, 1, 1, 0, 0, -1)
            },
            {
                    new Rule(30, ALPHA, 1, 0, 0.6f, 1, 0, 0, -1),
                    new Rule(30, EXIT_ALPHA, 1, 0, 0.6f, 1, 0, 0, -1),
                    new Rule(31, ALPHA, 1, 0, 1, 1, 0, 0, -1),
                    new Rule(31, EXIT_ALPHA, 1, 0, 1, 1, 0, 0, -1),
                    new Rule(6, LENGTH, 0.004f, 0, 1, 1, 0, 0, -1),
                    new Rule(7, LENGTH, 0.004f, 0, 1, 1, 0, 0, -1)
            },
            {
                    new Rule(0, FADE, 0, 0, 0.01f, 96.840004f, 600, 0, -1),
                    new Rule(8, FADE, 0, 0, 0.01f, 96.840004f, 600, 0, -1),
                    new Rule(16, FADE, 0, 0, 0.01f, 96.840004f, 600, 0, -1),
                    new Rule(24, FADE, 0, 0, 0.01f, 96.840004f, 600, 0, -1)
            },
            {
                    new Rule(16, ALPHA, 1, 0, 0.6f, 10, 30, 0, -1),
                    new Rule(16, EXIT_ALPHA, 0, 0, 0.6f, 10, 30, 0, -1),
                    new Rule(8, ALPHA, 1, 0, 1, 10, 30, 0, -1),
                    new Rule(8, EXIT_ALPHA, 0, 0, 1, 10, 30, 0, -1),
                    new Rule(0, ROT_SPEED, 0.722222f, 0, 1, 10, 30, 0, -1),
                    new Rule(0, WIDTH, 0.002f, 0, 1, 10, 30, 0, -1),
                    new Rule(0, ANGLE_SPREAD, 0.4f, 0, 1, 10, 30, 0, -1),
                    new Rule(22, BLEND_Y, 5, 0.1f, 0.6f, 120, 240, 1, 60),
                    new Rule(22, AMPLITUDE, 0.015467f, 0.1f, 0.6f, 120, 240, 1, 60)
            },
            {
                    new Rule(16, ALPHA, 1, 0, 0.6f, 10, 30, 0, -1),
                    new Rule(16, EXIT_ALPHA, 0, 0, 0.6f, 10, 30, 0, -1),
                    new Rule(8, ALPHA, 1, 0, 1, 10, 30, 0, -1),
                    new Rule(8, EXIT_ALPHA, 0, 0, 1, 10, 30, 0, -1),
                    new Rule(0, ROT_SPEED, -0.977778f, 0, 1, 10, 30, 0, -1),
                    new Rule(0, WIDTH, 0.002f, 0, 1, 10, 30, 0, -1),
                    new Rule(0, ANGLE_SPREAD, 2.511111f, 0, 1, 10, 30, 0, -1),
                    new Rule(22, BLEND_Y, 5, 0.1f, 0.6f, 120, 240, 1, 60),
                    new Rule(22, AMPLITUDE, 0.015467f, 0.1f, 0.6f, 120, 240, 1, 60)
            },
            {
                    new Rule(5, ALPHA, 1, 0, 0.6f, 30, 30, 0, -1),
                    new Rule(5, EXIT_ALPHA, 1, 0, 0.6f, 30, 30, 0, -1),
                    new Rule(5, ROT_SPEED, 1.666666f, 0, 1, 20, 20, 0, -1),
                    new Rule(29, SPREAD, 0.2f, 0, 1, 20, 20, 0, -1),
                    new Rule(30, SPREAD, 0.2f, 0, 1, 20, 20, 0, -1)
            },
            {
                    new Rule(5, ALPHA, 1, 0, 0.6f, 30, 30, 0, -1),
                    new Rule(5, EXIT_ALPHA, 1, 0, 0.6f, 30, 30, 0, -1),
                    new Rule(5, ROT_SPEED, 2.75f, 0, 1, 20, 20, 0, -1),
                    new Rule(29, SPREAD, 0.2f, 0, 1, 20, 20, 0, -1),
                    new Rule(30, SPREAD, 0.2f, 0, 1, 20, 20, 0, -1)
            },
            {
                    new Rule(26, ALPHA, 0.8f, 0, 0.6f, 30, 30, 0, -1),
                    new Rule(26, EXIT_ALPHA, 0, 0, 0.6f, 30, 30, 0, -1),
                    new Rule(26, SCROLL, 0.14f, 0, 1, 10, 30, 0, -1),
                    new Rule(26, WIDTH, 0.005f, 0, 1, 10, 30, 0, -1),
                    new Rule(2, SPREAD, 0.3f, 0, 1, 20, 20, 0, -1),
                    new Rule(18, ROT_SPEED, 7, 0, 1, 20, 20, 0, -1)
            },
            {
                    new Rule(11, ALPHA, 1, 0, 1, 10, 60, 1, 40),
                    new Rule(11, EXIT_ALPHA, 0, 0, 1, 10, 60, 1, 40),
                    new Rule(12, ROT_SPEED, 6, 0.05f, 1, 120, 60, 1, -1),
                    new Rule(12, FADE, 5, 0.05f, 1, 120, 60, 1, -1),
                    new Rule(12, RATE, 0.1f, 0.05f, 1, 120, 60, 1, -1),
                    new Rule(12, AMPLITUDE, 0.026417f, 0.05f, 1, 120, 60, 1, -1),
                    new Rule(12, FREQ_X, 100, 0.05f, 1, 120, 60, 1, -1),
                    new Rule(12, FREQ_Z, 60, 0.05f, 1, 120, 60, 1, -1)
            }
    };
    static final Emitter[] EMITTERS = {
            new Emitter(PULSE, 0, 0, 0, 0, 0, 0, 1, 0, 0.2f, 2.297801f, 0, false), // pulse_b1__t 1
            new Emitter(PULSE, 1, 1, 1, 1, 1, 0, 2, 0, 0.4f, 2.297801f, 0, false), // pulse_b33_b 1
            new Emitter(PULSE, 2, 1, 1, 2, 1, 0, 2, 1, 0.4f, 2.297801f, 0, false), // pulse_b33_b 2
            new Emitter(PULSE, 3, 2, 2, 3, 2, 0, 2, 0, 0.2f, 2.297801f, 0, false), // pulse_b3__t 1
            new Emitter(PULSE, 4, 2, 2, 4, 3, 0, 2, 1, 0.2f, 2.297801f, 0, false), // pulse_b3__t 2
            new Emitter(PULSE, 5, 3, 3, 5, 4, 0, 1, 0, 0.2f, 2.297801f, 0, false), // pulse_b6__b 1
            new Emitter(PULSE, 6, 4, 4, 6, 5, 1, 2, 0, 0.2f, 2.297801f, 0, false), // pulse_h1a_t 1
            new Emitter(PULSE, 6, 4, 4, 7, 5, 1, 2, 1, 0.2f, 2.297801f, 0, false), // pulse_h1a_t 2
            new Emitter(PULSE, 7, 5, 5, 4, 6, 0, 1, 0, 0.2f, 2.297801f, 0, false), // pulse_h2__b 1
            new Emitter(PULSE, 8, 1, 6, 8, 7, 0, 2, 0, 0.4f, 2.297801f, 0, false), // pulse_h33_t 1
            new Emitter(PULSE, 9, 1, 6, 9, 7, 0, 2, 1, 0.4f, 2.297801f, 0, false), // pulse_h33_t 2
            new Emitter(PULSE, 10, 6, 5, 10, 8, 1, 2, 0, 0.2f, 2.297801f, 0, false), // pulse_h4a_t 1
            new Emitter(PULSE, 11, 7, 5, 11, 8, 1, 2, 1, 0.2f, 2.297801f, 0, false), // pulse_h4a_t 2
            new Emitter(PULSE, 12, 8, 5, 12, 9, 0, 1, 0, 0.2f, 2.297801f, 0, false), // pulse_h6__b 1
            new Emitter(PULSE, 13, 9, 7, 13, 10, 0, 3, 0, 0.2f, 2.297801f, 0, false), // pulse_k0_and_1 1
            new Emitter(PULSE, 14, 9, 7, 14, 11, 0, 3, 1, 0.2f, 2.297801f, 0, false), // pulse_k0_and_1 2
            new Emitter(PULSE, 15, 9, 7, 15, 12, 0, 3, 2, 0.2f, 2.297801f, 0, false), // pulse_k0_and_1 3
            new Emitter(PULSE, 16, 10, 7, 16, 13, 0, 1, 0, 0.2f, 2.297801f, 0, false), // pulse_k2__b 1
            new Emitter(PULSE, 17, 11, 8, 17, 14, 1, 1, 0, 0.2f, 2.297801f, 0, false), // pulse_k4__b 1
            new Emitter(PULSE, 18, 10, 7, 18, 15, 0, 1, 0, 0.2f, 2.297801f, 0, false), // pulse_k7__b 1
            new Emitter(PULSE, 19, 12, 9, 19, 16, 0, 2, 0, 0.2f, 2.297801f, 0, false), // pulse_s0_and_1 1
            new Emitter(PULSE, 20, 12, 9, 20, 17, 0, 2, 1, 0.2f, 2.297801f, 0, false), // pulse_s0_and_1 2
            new Emitter(PULSE, 21, 13, 10, 21, 18, 1, 1, 0, 0.2f, 2.297801f, 0, false), // pulse_s3__b 1
            new Emitter(PULSE, 22, 5, 9, 22, 19, 0, 1, 0, 0.2f, 2.297801f, 0, false), // pulse_s5__t 1
            new Emitter(RAY, 23, 14, 11, 23, 20, 2, 2, 0, 0.2f, 2, 0, false), // rays__b0__t 1
            new Emitter(RAY, 24, 14, 11, 24, 20, 2, 2, 1, 0.2f, 2, 0, false), // rays__b0__t 2
            new Emitter(RAY, 25, 14, 12, 25, 21, 0, 2, 0, 0.2f, 2, 0, true), // rays__b2a_b 1
            new Emitter(RAY, 26, 14, 12, 26, 22, 0, 2, 1, 0.2f, 2, 0, true), // rays__b2a_b 2
            new Emitter(RAY, 27, 14, 13, 10, 23, 0, 1, 0, 0.2f, 2, 0, false), // rays__h7__t 1
            new Emitter(RAY, 28, 15, 14, 27, 24, 0, 1, 0, 0, 2.306499f, 0, true), // rays__k3__t 1
            new Emitter(RAY, 29, 14, 15, 28, 25, 0, 3, 0, 0.2f, 2, 0, true), // rays__s4a_t 1
            new Emitter(RAY, 30, 14, 15, 29, 25, 0, 3, 1, 0.2f, 2, 0, true), // rays__s4a_t 2
            new Emitter(RAY, 31, 14, 15, 29, 25, 0, 3, 2, 0.2f, 2, 0, true), // rays__s4a_t 3
            new Emitter(RAY, 32, 14, 16, 22, 26, 0, 2, 0, 0.2f, 2, 0, false), // rays__s6_and_7 1
            new Emitter(RAY, 33, 14, 16, 20, 26, 0, 2, 1, 0.2f, 2, 0, false), // rays__s6_and_7 2
            new Emitter(RAY, 34, 14, 17, 30, 27, 0, 2, 0, 0.2f, 2, -0.008333f, true), // rays_start 1
            new Emitter(RAY, 35, 14, 17, 31, 27, 0, 2, 1, 0.2f, 2, -0.008333f, true), // rays_start 2
            new Emitter(RIBBON, 36, 6, 18, 32, 28, 2, 2, 0, 0.2f, 2.924119f, 0, false), // rbns__h0a_and_b 1
            new Emitter(RIBBON, 37, 6, 18, 32, 29, 2, 2, 1, 0.2f, 2.924119f, 0, false), // rbns__h0a_and_b 2
            new Emitter(RIBBON, 38, 15, 19, 33, 30, 0, 2, 0, 0.2f, 2.924119f, 0, false), // rbns__k5_and_6 1
            new Emitter(RIBBON, 39, 15, 19, 34, 31, 0, 2, 1, 0.2f, 2.924119f, 0, false), // rbns__k5_and_6 2
            new Emitter(RIBBON, 40, 16, 16, 35, 32, 0, 1, 0, 0.2f, 2.924119f, 0, false), // rbns__s2__t 1
            new Emitter(RIBBON, 41, 17, 20, 10, 33, 1, 2, 0, 0.2f, 2.924119f, 0, false), // rbns_shot1_b 1
            new Emitter(RIBBON, 41, 17, 20, 36, 33, 1, 2, 1, 0.2f, 2.924119f, 0, false), // rbns_shot1_b 2
    };
    static final int[] BACKGROUNDS = {0x0a0505, 0x0a0505, 0x474747, 0x0e0e0e, 0x380b1c};
    // Native layer priority. The radial shade is drawn immediately before the two start rays.
    static final int SHADE = -1;
    static final int[] DRAW_ORDER = {20,21,41,22,30,31,32,23,33,34,14,15,16,17,29,18,39,40,19,
            24,25,0,26,27,3,4,1,2,5,42,43,37,38,6,7,8,9,10,11,12,13,28,SHADE,35,36};
    static final float[] SHADE_RADIUS = {276.388885f, 352.777771f, 416.666656f, 276.388885f, 291.666656f};
}
