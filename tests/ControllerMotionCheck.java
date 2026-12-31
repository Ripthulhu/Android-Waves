// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import static org.lgxmb.wallpaper.WallpaperSettings.MUSIC_CANYON;
import static org.lgxmb.wallpaper.WallpaperSettings.MUSIC_GAIA;

public final class ControllerMotionCheck {
    public static void main(String[] args) {
        for (int hz : new int[]{30, 60, 90, 120, 144}) {
            checkTravel(hz, false);
            checkTravel(hz, true);
        }
        checkTiltAndReset();
    }

    private static WaveScene canyon(int hz, boolean portrait) {
        WaveScene scene = new WaveScene();
        scene.setDisplaySize(portrait ? 1080 : 2400, portrait ? 2400 : 1080);
        scene.visualizer = MUSIC_CANYON;
        scene.musicWeights[MUSIC_CANYON] = 1;
        scene.visualizerDelta = 1f / hz;
        return scene;
    }

    private static void checkTravel(int hz, boolean portrait) {
        WaveScene scene = canyon(hz, portrait);
        ControllerMotion pad = new ControllerMotion();
        pad.stick(.16f, 0);
        pad.applyCanyon(scene, 0, 0);
        assert scene.canyonTiltX == 0;
        pad.stick(.12f, .12f);
        pad.applyCanyon(scene, 0, 0);
        assert scene.canyonTiltX > 0 && scene.canyonPitch() == scene.canyonTiltX : "Square dead zone";
        pad.reset();
        pad.stick(.6f, .8f);
        for (int i = 1; i <= 3 * hz; i++) {
            // One input event must hold its target until release, even at 144 Hz.
            if (i == 2 * hz + 1) pad.stick(0, 0);
            scene.setCanyonView(0, 0);
            pad.applyCanyon(scene, 0, 0);
            double distance = i <= 2 * hz ? 1 - Math.exp(-i / (.08 * hz))
                    : Math.exp(-(i - 2 * hz) / (.08 * hz));
            near(scene.canyonTiltX, distance * .6);
            near(scene.canyonPitch(), distance * .8);
        }
        assert scene.canyonTiltX == 0 && scene.canyonPitch() == 0 : "Residual steering";
        pad.stick(1, -1);
        for (int i = 0; i < hz; i++) {
            scene.setCanyonView(0, 0);
            pad.applyCanyon(scene, 0, 0);
        }
        near(scene.canyonTiltX, Math.sqrt(.5));
        near(scene.canyonPitch(), -Math.sqrt(.5));
    }

    private static void checkTiltAndReset() {
        WaveScene scene = canyon(60, true);
        ControllerMotion pad = new ControllerMotion();
        // Half travel after the dead zone gives .4125, leaving .5875 for tilt.
        pad.stick(.58f, 0);
        for (int i = 0; i < 90; i++) {
            scene.setCanyonView(.25f, -.25f);
            pad.applyCanyon(scene, -.5f, -.5f);
        }
        double x = .4125 + .5875 * .5;
        near(scene.canyonTiltX, x + .25 * (1 - x));
        near(scene.canyonPitch(), .5 - .25 * .5);
        pad.stick(-1, 0);
        for (int i = 0; i < 90; i++) {
            scene.setCanyonView(1, 0);
            pad.applyCanyon(scene, -1, 0);
        }
        near(scene.canyonTiltX, -1);
        scene.visualizer = MUSIC_GAIA;
        scene.setCanyonView(0, 0);
        pad.applyCanyon(scene, 1, 1);
        assert scene.canyonTiltX > -1 && scene.canyonTiltX < 0 && scene.canyonPitch() == 0 : "Fade-out";
        pad.reset();
        scene.visualizer = MUSIC_CANYON;
        scene.setCanyonView(.25f, -.5f);
        pad.applyCanyon(scene, 0, 0);
        assert scene.canyonTiltX == .25f && scene.canyonPitch() == -.5f : "Reset disturbed phone motion";
    }

    private static void near(float actual, double expected) {
        assert Math.abs(actual - expected) < .000011 : actual + " vs " + expected;
    }
}
