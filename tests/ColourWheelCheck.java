package org.lgxmb.wallpaper;

/** Wheel directions and clamping must agree with the spectrum drawn on screen. */
public final class ColourWheelCheck {
    private static void near(float actual, float expected) {
        assert Float.isFinite(actual) && Math.abs(actual - expected) < .001f : actual + " != " + expected;
    }
    public static void main(String[] args) {
        near(ColourWheel.hueAt(1, 0), 0);
        near(ColourWheel.hueAt(0, 1), 90);
        near(ColourWheel.hueAt(-1, 0), 180);
        near(ColourWheel.hueAt(0, -1), 270);
        near(ColourWheel.hueAt(1, -1), 315);
        near(ColourWheel.saturationAt(0, 0, 100), 0);
        near(ColourWheel.saturationAt(30, 40, 100), .5f);
        near(ColourWheel.saturationAt(100, 0, 100), 1);
        near(ColourWheel.saturationAt(200, 200, 100), 1);
        near(ColourWheel.saturationAt(1, 1, 0), 0);
        System.out.println("Colour wheel geometry checks passed");
    }
}
