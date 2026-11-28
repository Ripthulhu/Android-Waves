package org.lgxmb.wallpaper;

public final class PadShakeCheck {
    // Outputs of the 3.01 particle host (custom_render_plugin, 0x6b9f0 and
    // 0x6a838), with its captured X/G selectors, parameters and upright camera.
    private static final double[][] SAMPLES = {
        {19, 0, 0},
        {20, -.00010540948278503492, 1.3075146675109863},
        {24, -.00010540948278503492, .1694539338350296},
        {45, -.000008523409633198753, .0000037173062992224004},
        {64, .00010540948278503492, 1.8371989727020264},
        {83, .00004644385990104638, .00011195159459020942},
        {208, -.00010540948278503492, .6537573337554932},
        {229, -.000010391857358627021, .000014341456335387193}
    };

    public static void main(String[] args) {
        PadShake shake = new PadShake();
        shake.reset(1/512f, 1/512f);
        int sample = 0;
        for (int tick = 0; tick <= 229; tick++) {
            int x = 512, g = 512;
            if ((tick >= 18 && tick < 22) || (tick >= 206 && tick < 210)) {
                x = 912; g = 812;
            } else if (tick >= 22 && tick < 26) {
                x = 112; g = 92;
            } else if (tick >= 62 && tick < 66) {
                x = 912; g = 92;
            }
            shake.step((x - 511)/512f, (g - 511)/512f);
            double[] expected = SAMPLES[sample];
            if (tick == expected[0]) {
                check(shake.rotationY, expected[1], tick);
                check(shake.brownianImpulse, expected[2], tick);
                sample++;
            }
        }
        shake.reset(-.8f, .6f);
        for (int i = 0; i < 24; i++) {
            shake.step(-.8f, .6f);
            check(shake.rotationY, 0, i);
            check(shake.brownianImpulse, 0, i);
        }
        System.out.println("Directional shake matches the firmware trace");
    }

    private static void check(float actual, double expected, int tick) {
        if (!(Math.abs(actual - expected) <= Math.abs(expected)*2e-5 + 1e-11))
            throw new AssertionError("Tick " + tick + " expected " + expected + ", got " + actual);
    }
}
