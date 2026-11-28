package org.lgxmb.wallpaper;

import static org.lgxmb.wallpaper.WaveScene.Host.DREAM;
import static org.lgxmb.wallpaper.WaveScene.Host.FULLSCREEN;
import static org.lgxmb.wallpaper.WaveScene.Host.WALLPAPER;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import org.json.JSONObject;

/** Real CPU models exercise dream/wallpaper ownership without an Android surface. */
public final class WaveSceneCheck {
    private static final long FRAME = 16_666_667L;

    public static void main(String[] args) throws Exception {
        JSONObject reference = new JSONObject(Files.readString(Path.of(args[0])));
        continuity(reference);
        viewportAndMotion(reference);
        exitPresentation(reference);
        sparkleToggle(reference);
        shakeSpeed(reference);
        compareFrameRates(reference);
        longGaiaOrbit(reference);
        gaiaCuts();
        gaiaDeck();
        musicModes(reference);
        for (int mode : WallpaperSettings.MUSIC_MODES) {
            if (mode >= WallpaperSettings.MUSIC_FILAMENTS) musicEffectHandoff(reference, mode);
        }
        canyonTaps();
        canyonTilt(reference);
        System.out.println("Shared scene handoff checks passed");
    }

    private static void continuity(JSONObject reference) throws Exception {
        Map<String, Object> values = new HashMap<>();
        values.put(WallpaperSettings.PHONE_MOTION, false);
        values.put(WallpaperSettings.NAVIGATION_PARTICLES, false);
        values.put(WallpaperSettings.SCROLL_STRENGTH, 0);
        WaveScene scene = new WaveScene();
        scene.initialize(reference);
        scene.configure(settings(values));
        WaveSimulation expectedWave = new WaveSimulation(reference);
        ParticleSimulation expectedParticles = new ParticleSimulation(reference, expectedWave);
        Object wallpaper = new Object(), secondary = new Object(), dream = new Object();
        scene.activate(wallpaper, WALLPAPER);
        scene.activate(secondary, WALLPAPER);
        check(scene.isOwner(wallpaper), "A second wallpaper must not steal ownership");
        long time = 1_000_000_000L;
        scene.advance(wallpaper, time);
        for (int i = 0; i < 120; i++) {
            time += FRAME;
            scene.advance(secondary, time + FRAME);
            scene.advance(wallpaper, time);
            scene.advance(wallpaper, time);
            scene.advance(wallpaper, time - FRAME);
            advanceExpected(expectedWave, expectedParticles);
        }
        compare(scene, expectedWave, expectedParticles);
        WaveSimulation originalWave = scene.wave;
        ParticleSimulation originalParticles = scene.particles;
        scene.activate(dream, DREAM);
        check(scene.isOwner(dream), "The dream must own the scene during overlap");
        scene.deactivate(secondary);
        scene.activate(wallpaper, WALLPAPER);
        check(scene.isOwner(dream), "Wallpaper callbacks must not steal the dream's scene");
        scene.advance(wallpaper, time + FRAME);
        scene.advance(dream, time += FRAME);
        compare(scene, expectedWave, expectedParticles);
        for (int i = 0; i < 180; i++) {
            scene.advance(dream, time += FRAME);
            advanceExpected(expectedWave, expectedParticles);
        }
        scene.deactivate(dream);
        check(scene.isOwner(wallpaper), "Wallpaper must take over when the dream stops");
        scene.advance(wallpaper, time += FRAME);
        compare(scene, expectedWave, expectedParticles);
        scene.advance(wallpaper, time += FRAME);
        advanceExpected(expectedWave, expectedParticles);
        compare(scene, expectedWave, expectedParticles);
        scene.deactivate(wallpaper);
        time += 8L * 60 * 60 * 1_000_000_000L;
        scene.initialize(reference);
        check(scene.wave == originalWave && scene.particles == originalParticles,
                "Surface recreation must retain all simulation history");
        scene.advance(wallpaper, time);
        compare(scene, expectedWave, expectedParticles);
        scene.activate(wallpaper, WALLPAPER);
        scene.advance(wallpaper, time);
        compare(scene, expectedWave, expectedParticles);
        scene.advance(wallpaper, time + FRAME);
        advanceExpected(expectedWave, expectedParticles);
        compare(scene, expectedWave, expectedParticles);
    }

    private static int ticks(WaveScene scene) throws Exception {
        java.lang.reflect.Field ticks = WaveSimulation.class.getDeclaredField("ticks");
        ticks.setAccessible(true);
        return ticks.getInt(scene.wave);
    }

    private static void compareFrameRates(JSONObject reference) throws Exception {
        WaveScene fast = new WaveScene(), slow = new WaveScene(), highRefresh = new WaveScene();
        Object host = new Object();
        PadSamples fastPad = new PadSamples(), slowPad = new PadSamples(), highPad = new PadSamples();
        long start = 1_000_000_000L;
        fastPad.start(0, start);
        slowPad.start(0, start);
        highPad.start(0, start);
        for (WaveScene scene : new WaveScene[]{fast, slow, highRefresh}) {
            scene.initialize(reference);
            scene.configure(settings(Map.of(WallpaperSettings.PARTICLES, 2000)));
            scene.activate(host, WALLPAPER);
            scene.advance(host, start);
        }
        for (int tick = 1; tick <= 120; tick++) {
            long time = start + tick * FRAME;
            long half = time - FRAME / 2;
            highRefresh.advance(host, half, highPad, half);
            check(!Arrays.equals(fast.wave.controls, highRefresh.wave.controls), "The 120 Hz wave must move between 60 Hz ticks");
            float ax = tick % 16 < 8 ? -18 : 18;
            fastPad.acceleration(ax, 0, 9.8f, time - 1_000_000L);
            slowPad.acceleration(ax, 0, 9.8f, time - 1_000_000L);
            highPad.acceleration(ax, 0, 9.8f, time - 1_000_000L);
            // The optional phone wave effect is off, regardless of incoming tilt.
            fast.setPhoneMotion(host, 1, -1, 1);
            fast.advance(host, time, fastPad, time);
            highRefresh.advance(host, time, highPad, time);
            if (tick % 2 == 0) slow.advance(host, time, slowPad, time);
        }
        check(Arrays.equals(fast.wave.controls, slow.wave.controls), "Rendering at 30 fps changed the wave");
        int count = fast.particles.instanceCount;
        check(count == slow.particles.instanceCount
                        && Arrays.equals(fast.particles.instances, 0, count * 8, slow.particles.instances, 0, count * 8)
                        && Arrays.equals(fast.particles.birthHeights, 0, count, slow.particles.birthHeights, 0, count),
                "Rendering at 30 fps changed the emitter or particle motion");
        check(Arrays.equals(fast.wave.controls, highRefresh.wave.controls), "Rendering at 120 fps changed the wave");
        check(count == highRefresh.particles.instanceCount
                        && Arrays.equals(fast.particles.instances, 0, count * 8, highRefresh.particles.instances, 0, count * 8)
                        && Arrays.equals(fast.particles.birthHeights, 0, count, highRefresh.particles.birthHeights, 0, count),
                "Rendering at 120 fps changed the emitter or particle motion");
    }

    private static void longGaiaOrbit(JSONObject reference) throws Exception {
        for (int hz : new int[]{60, 120}) {
            WaveScene scene = new WaveScene();
            scene.initialize(reference);
            scene.configure(settings(Map.of(WallpaperSettings.PARTICLES, 0)));
            Object host = new Object();
            scene.activate(host, WALLPAPER);
            scene.setVisualizer(host, WallpaperSettings.MUSIC_GAIA);
            long start = 1_000_000_000L;
            scene.advance(host, start);
            scene.gaiaTime = 8192;
            for (int frame = 1; frame <= 60 * hz; frame++) {
                scene.advance(host, start + Math.round(frame * 1_000_000_000d / hz));
            }
            check(Math.abs(scene.gaiaTime - 8252) < .001, "Gaia's orbit drifted during a long session at " + hz + " fps");
        }
    }

    private static void gaiaCuts() {
        GaiaFlight flight = new GaiaFlight();
        GaiaFlight.Shot first = flight.shot();
        check(flight.visibility() == 1, "First Gaia shot should be visible during the music crossfade");
        flight.advance((first.duration() - 1.2) / first.rate());
        check(Math.abs(flight.visibility() - .5f) < .001f, "Fade should follow the shot clock");
        flight.advance(1 / first.rate());
        check(flight.shot() == first && flight.visibility() == 0, "Outgoing lens should fade before the cut");
        flight.advance(.25 / first.rate());
        check(flight.shot() != first && flight.visibility() == 0, "The replacement lens should cut in while dark");
        flight.advance(2.1 / flight.shot().rate());
        check(flight.visibility() == 1, "Incoming shot should finish its fade");
    }

    private static void gaiaDeck() {
        GaiaFlight flight = new GaiaFlight();
        HashSet<GaiaFlight.Shot> shots = new HashSet<>();
        float[] pose = new float[11];
        double time = 0;
        for (int i = 0; i < 30; i++) {
            GaiaFlight.Shot shot = flight.shot();
            check(shots.add(shot), "Gaia repeated a shot before finishing the deck");
            double length = (double) shot.duration() / shot.rate();
            time += length;
            for (int sample = 0; sample < 16; sample++) {
                flight.pose(pose);
                check(pose[9] > 1 && pose[10] > 0 && pose[10] < 90, "Invalid Gaia distance or lens");
                flight.advance(length / 16);
            }
            // Float input rates can put the last sample a few ulps before the cut.
            flight.advance(1e-6);
            check(flight.shot() != shot, "Consecutive Gaia shots should be distinct");
        }
        check(Math.abs(time - 4166.67) < .05, "Gaia's deck should take about 69 minutes 27 seconds");
    }

    private static void shakeSpeed(JSONObject reference) throws Exception {
        for (int hz : new int[]{30, 60, 120}) {
            WaveScene plain = new WaveScene(), moving = new WaveScene();
            plain.initialize(reference); moving.initialize(reference);
            plain.configure(settings(new HashMap<>())); moving.configure(settings(Map.of(WallpaperSettings.EXTRA_WAVE_MOTION, true)));
            Object host = new Object();
            plain.activate(host, WALLPAPER); moving.activate(host, WALLPAPER);
            long time = 1_000_000_000L;
            plain.advance(host, time); moving.advance(host, time);
            for (int frame = 1; frame <= hz; frame++) {
                time = 1_000_000_000L + Math.round(frame * 1_000_000_000d / hz);
                moving.setPhoneMotion(host, 0, 0, 1);
                plain.advance(host, time); moving.advance(host, time);
            }
            check(ticks(moving) > ticks(plain) + 20, "A shake must accelerate the actual simulation");
            moving.setPhoneMotion(host, 0, 0, 0);
            for (int frame = 1; frame <= 7 * hz; frame++) {
                time = 2_000_000_000L + Math.round(frame * 1_000_000_000d / hz);
                plain.advance(host, time); moving.advance(host, time);
            }
            int plainTicks = ticks(plain), movingTicks = ticks(moving);
            for (int frame = 1; frame <= hz; frame++) {
                time = 9_000_000_000L + Math.round(frame * 1_000_000_000d / hz);
                plain.advance(host, time); moving.advance(host, time);
            }
            check(Math.abs((ticks(moving) - movingTicks) - (ticks(plain) - plainTicks)) <= 1,
                    "Both scenes must return to the same base speed after movement stops");
        }
    }

    private static void viewportAndMotion(JSONObject reference) throws Exception {
        WaveScene scene = new WaveScene();
        scene.initialize(reference);
        scene.configure(settings(Map.of(WallpaperSettings.EXTRA_WAVE_MOTION, true)));
        Object wallpaper = new Object(), dream = new Object(), secondary = new Object();
        scene.activate(wallpaper, WALLPAPER);
        scene.setOffsets(wallpaper, 0, 0, .5f, 0);
        long time = 1_000_000_000L;
        scene.advance(wallpaper, time);
        scene.setOffsets(wallpaper, .6f, 0, .5f, 0);
        scene.setPhoneMotion(wallpaper, .8f, -.4f, .6f);
        scene.advance(wallpaper, time += FRAME);
        float pan = scene.scroll.pan(4, true, .3f);
        float motion = scene.phoneMotion.waveX;
        check(motion > 0, "Phone input should reach the shared scene");
        check(pan < 3 && pan > 1.2f, "Viewport must be between pages before handoff");
        scene.activate(dream, DREAM);
        scene.setOffsets(dream, .5f, 0, 0, 0);
        scene.setOffsets(wallpaper, .5f, 0, 0, 0);
        scene.setPhoneMotion(wallpaper, -1, -1, 1);
        scene.advance(dream, time += FRAME);
        check(scene.scroll.pan(4, true, .3f) == pan && scene.phoneMotion.waveX == motion,
                "Ownership change must not snap the viewport or filtered motion");
        float energy = scene.phoneMotion.waveShake;
        scene.advance(dream, time += FRAME);
        check(scene.phoneMotion.waveX == 0 && scene.phoneMotion.waveY == 0,
                "Recentring on handoff must not create an opposite tilt impulse");
        check(scene.phoneMotion.waveShake <= energy,
                "Existing shake energy must settle across a handoff");
        scene.activate(secondary, WALLPAPER);
        scene.deactivate(secondary);
        check(scene.isOwner(dream), "Secondary host cleanup must not interrupt the dream");
        scene.deactivate(dream);
        pan = scene.scroll.pan(4, true, .3f);
        scene.setOffsets(wallpaper, 1, 0, .5f, 0);
        scene.advance(wallpaper, time += FRAME);
        check(scene.scroll.pan(4, true, .3f) == pan, "Exit must retain the dream's last viewport");
    }

    private static void advanceExpected(WaveSimulation wave, ParticleSimulation particles) {
        float seconds = FRAME / 1_000_000_000f;
        wave.advance(seconds);
        particles.advance(seconds);
    }

    private static void canyonTilt(JSONObject reference) throws Exception {
        WaveScene scene = new WaveScene();
        Object home = new Object(), dream = new Object();
        scene.initialize(reference);
        scene.configure(settings(Map.of(WallpaperSettings.PARTICLES, 0, WallpaperSettings.MOTION_STRENGTH, 50)));
        scene.activate(home, WALLPAPER);
        scene.setVisualizer(home, WallpaperSettings.MUSIC_CANYON);
        long time = 1_000_000_000L;
        scene.setCanyonGravity(home, 0, 0, 0, 9.8f, time, false);
        scene.advance(home, time, null, time);
        for (int i = 0; i < 36; i++) {
            time += FRAME;
            scene.setCanyonGravity(home, 0, 6, 0, 7.8f, time, false);
            scene.advance(home, time, null, time);
        }
        check(Math.abs(scene.canyonTiltX + .5f) < .001f && scene.canyonTiltY == 0,
                "Canyon must steer at the selected strength with sparkles and extra wave motion off");
        scene.activate(dream, DREAM);
        for (int i = 0; i < 6; i++) {
            time += FRAME;
            scene.setCanyonGravity(dream, 0, 6, 0, 7.8f, time, false);
            scene.setCanyonGravity(home, 0, -6, 0, 7.8f, time + 1, false);
            scene.advance(dream, time, null, time);
        }
        check(Math.abs(scene.canyonTiltX + .5f) < .001f, "The dream must keep the wallpaper's neutral pose");
        scene.deactivate(home);
        scene.deactivate(dream);
        time += 20_000_000_000L;
        scene.activate(dream, DREAM);
        float beforeResume = scene.canyonTiltX;
        scene.setCanyonGravity(dream, 0, 0, 0, 9.8f, time, false);
        scene.advance(dream, time, null, time);
        check(scene.canyonTiltX == beforeResume, "The first visible frame must not replay time spent hidden");
        time += FRAME;
        scene.setCanyonGravity(dream, 1, 0, 0, 9.8f, time, true);
        scene.advance(dream, time, null, time);
        check(scene.canyonTiltX < -.4f, "A display rotation must recenter the view smoothly");
        for (int i = 0; i < 90; i++) {
            time += FRAME;
            scene.setCanyonGravity(dream, 1, 0, -6, 7.8f, time, true);
            scene.advance(dream, time, null, time);
        }
        check(scene.canyonTiltX > .49f && scene.canyonTiltY == 0, "Landscape must also work with accelerometer input");
        scene.configure(settings(Map.of(WallpaperSettings.PHONE_MOTION, false)));
        for (int i = 0; i < 60; i++) {
            time += FRAME;
            scene.setCanyonGravity(dream, 1, 0, -6, 7.8f, time, true);
            scene.advance(dream, time, null, time);
        }
        check(Math.abs(scene.canyonTiltX) < .001f, "Disabling phone motion must return the camera to center");

        scene.configure(settings(Map.of(WallpaperSettings.MOTION_STRENGTH, 50)));
        float upright = (float) Math.sqrt(.5);
        time += FRAME;
        scene.setCanyonRotationVector(dream, 0, upright, 0, 0, upright, time);
        scene.advance(dream, time, null, time);
        float side = (float) (-upright * Math.sin(Math.toRadians(10)));
        float center = (float) (upright * Math.cos(Math.toRadians(10)));
        for (int i = 0; i < 24; i++) {
            time += FRAME;
            scene.setCanyonRotationVector(dream, 0, center, side, side, center, time);
            scene.advance(dream, time, null, time);
        }
        check(scene.canyonTiltX < -.32f && scene.canyonTiltX > -.35f && Math.abs(scene.canyonTiltY) < .001f,
                "An upright turn must steer horizontally at half strength while the screen saver owns the scene");

        float pitch = (float) Math.sin(Math.toRadians(10));
        float uprightW = (float) Math.cos(Math.toRadians(10));
        for (int rotation : new int[]{0, 1, 2, 3}) {
            time += 600_000_000L;
            scene.setCanyonRotationVector(dream, rotation, 0, 0, 0, 1, time);
            scene.advance(dream, time, null, time);
            float x = rotation == 0 ? pitch : rotation == 2 ? -pitch : 0;
            float y = rotation == 1 ? pitch : rotation == 3 ? -pitch : 0;
            for (int i = 0; i < 36; i++) {
                time += FRAME;
                scene.setCanyonRotationVector(dream, rotation, x, y, 0, uprightW, time);
                scene.advance(dream, time, null, time);
            }
            check(scene.canyonTiltY < -.32f && scene.canyonTiltY > -.35f && Math.abs(scene.canyonTiltX) < .001f,
                    "Pitch must steer the camera in the opposite direction at display rotation " + rotation);

            time += 600_000_000L;
            scene.setCanyonRotationVector(dream, rotation, 0, 0, 0, 1, time);
            scene.advance(dream, time, null, time);
            for (int i = 0; i < 36; i++) {
                time += FRAME;
                scene.setCanyonRotationVector(dream, rotation, y, -x, 0, uprightW, time);
                scene.advance(dream, time, null, time);
            }
            check(scene.canyonTiltX < -.32f && scene.canyonTiltX > -.35f && Math.abs(scene.canyonTiltY) < .001f,
                    "Yaw must steer the camera in the opposite direction at display rotation " + rotation);
        }
    }

    private static void musicModes(JSONObject reference) throws Exception {
        WaveScene scene = new WaveScene();
        scene.initialize(reference);
        Object home = new Object(), dream = new Object();
        scene.activate(home, WALLPAPER);
        scene.configure(settings(Map.of(WallpaperSettings.PARTICLES, 0)));
        long time = 1_000_000_000L;
        scene.advance(home, time);
        check(!scene.hasMusicVisualizer(), "Idle waves must use the wallpaper output mode");
        scene.setVisualizer(home, WallpaperSettings.MUSIC_WAVE);
        check(scene.hasMusicVisualizer(), "The first music frame must use the visualizer output mode");
        for (int n = 0; n < 15; n++) scene.advance(home, time += FRAME);
        float halfway = scene.wave.musicBlend;
        check(halfway > .45f && halfway < .55f, "Music must blend with the active wave");
        scene.activate(dream, DREAM);
        scene.setVisualizer(home, WallpaperSettings.MUSIC_OFF);
        scene.advance(dream, time += FRAME);
        check(scene.wave.musicBlend == halfway, "Music blend must survive a surface handoff");
        for (int n = 0; n < 30; n++) scene.advance(dream, time += FRAME);
        check(scene.wave.musicBlend == 1, "Music Wave must reach the captured preset");
        scene.setVisualizer(dream, WallpaperSettings.MUSIC_CANYON);
        for (int n = 0; n < 15; n++) scene.advance(dream, time += FRAME);
        float[] midway = scene.musicWeights.clone();
        check(midway[WallpaperSettings.MUSIC_CANYON] > .49f && midway[WallpaperSettings.MUSIC_CANYON] < .51f,
                "Canyon must dissolve into the moving wave");
        scene.setVisualizer(dream, WallpaperSettings.MUSIC_GAIA);
        check(Arrays.equals(midway, scene.musicWeights), "An interrupted fade must start from the displayed mix");
        for (int n = 0; n < 5; n++) scene.advance(dream, time += FRAME);
        float sum = 0;
        for (float weight : scene.musicWeights) sum += weight;
        check(Math.abs(sum - 1) < .00001f && scene.gaiaTime > 0 && scene.waveWeight() > 0,
                "All visible scenes must continue moving without a brightness dip");
        midway = scene.musicWeights.clone();
        scene.deactivate(dream);
        scene.advance(home, time += FRAME);
        check(Arrays.equals(midway, scene.musicWeights), "Screen saver exit must preserve all scene weights");
        for (int n = 0; n < 31; n++) scene.advance(home, time += FRAME);
        float[] frozen = scene.wave.controls.clone();
        scene.advance(home, time += FRAME);
        check(scene.waveWeight() == 0 && scene.musicWeights[WallpaperSettings.MUSIC_GAIA] == 1
                        && Arrays.equals(frozen, scene.wave.controls), "An opaque Gaia should suspend the wave");
        scene.setVisualizer(home, WallpaperSettings.MUSIC_OFF);
        double orbit = scene.gaiaTime;
        scene.advance(home, time += FRAME);
        check(scene.hasMusicVisualizer(), "The output mode must follow the visible fade after playback stops");
        check(scene.gaiaTime > orbit && scene.waveWeight() > 0 && scene.waveWeight() < .01f,
                "Music stop must fade out the moving orbit");
        for (int n = 0; n < 35; n++) scene.advance(home, time += FRAME);
        check(!scene.hasMusicVisualizer(), "The completed fade must return to the wallpaper output mode");
        check(scene.wave.musicBlend == 0 && !Arrays.equals(frozen, scene.wave.controls),
                "Stopping music must restore the moving home wave");
    }

    private static void musicEffectHandoff(JSONObject reference, int mode) throws Exception {
        WaveScene scene = new WaveScene();
        scene.initialize(reference);
        scene.configure(settings(Map.of(WallpaperSettings.PARTICLES, 0)));
        Object home = new Object(), dream = new Object();
        scene.activate(home, WALLPAPER);
        long time = 1_000_000_000L;
        float[] spectrum = new float[128];
        spectrum[67] = 1f;
        scene.setVisualizer(home, mode);
        for (int frame = 0; frame < 36; frame++) {
            scene.advance(home, time += FRAME, null, 0, spectrum);
        }
        check(scene.musicWeights[mode] == 1 && scene.musicBands.bass > 0.4f && scene.musicBands.highs == 0,
                "The selected scene must reach full opacity and respond to bass: " + mode);

        double phase = scene.musicTime;
        float bass = scene.musicBands.bass;
        scene.activate(dream, DREAM);
        scene.advance(home, time += FRAME);
        scene.advance(dream, time += FRAME);
        check(scene.musicTime == phase && scene.musicBands.bass == bass,
                "The first screensaver frame must keep the current phase and audio response");

        scene.setVisualizer(dream, WallpaperSettings.MUSIC_OFF);
        scene.advance(dream, time += FRAME);
        check(scene.hasMusicVisualizer() && scene.musicBands.bass < bass && scene.musicTime > phase,
                "Music stop must release the audio levels and keep HDR through the fade");
        for (int frame = 0; frame < 36; frame++) scene.advance(dream, time += FRAME);
        check(!scene.hasMusicVisualizer() && !scene.hasBandEffect() && scene.waveWeight() == 1,
                "The music scene must fade back to the regular waves");
    }

    private static void canyonTaps() {
        WaveScene scene = new WaveScene();
        Object home = new Object(), other = new Object(), dream = new Object();
        scene.activate(home, WALLPAPER);
        scene.activate(other, WALLPAPER);
        scene.setVisualizer(home, WallpaperSettings.MUSIC_CANYON);
        check(!scene.tapCanyon(home, true), "Canyon hasn't drawn its first frame yet");
        scene.canyonTerrain = new CanyonTerrain();
        scene.canyonTerrain.flight.sample(new float[][]{{0}, {1}, {2}, {3}}, 0, 0, 0);
        check(!scene.tapCanyon(other, true), "Only the visible scene owner handles the tap");
        check(scene.tapCanyon(home, false), "A home-screen tap should advance the live Canyon preset");
        check(scene.tapCanyon(home, true), "A two-finger tap should change the live group");
        Object player = new Object();
        scene.setOffsets(home, 0f, 0f, .5f, 0f);
        float pan = scene.scroll.pan(4, true, .3f);
        scene.activate(player, FULLSCREEN);
        scene.activate(home, WALLPAPER);
        scene.setVisualizer(home, WallpaperSettings.MUSIC_OFF);
        check(scene.tapCanyon(player, false) && !scene.tapCanyon(home, false),
                "The full-screen player must control the current flight while Home is still visible");
        scene.setOffsets(player, .5f, 0f, 0f, 0f);
        scene.scroll.advance(.1f);
        check(scene.scroll.pan(4, true, .3f) == pan, "Full screen must retain the home page offset");
        scene.activate(dream, DREAM);
        check(!scene.tapCanyon(player, true) && !scene.tapCanyon(dream, false),
                "Exiting the screen saver should keep its preset");
        scene.deactivate(dream);
        check(scene.isOwner(player), "Waking must return control to the visible full-screen player");
        scene.deactivate(player);
        check(scene.isOwner(home), "Closing full screen must return control to the wallpaper");
        scene.setVisualizer(home, WallpaperSettings.MUSIC_OFF);
        check(!scene.tapCanyon(home, true), "A tap after music stops must leave Canyon alone");
    }

    private static void sparkleToggle(JSONObject reference) throws Exception {
        Map<String, Object> values = new HashMap<>();
        values.put(WallpaperSettings.PHONE_MOTION, false);
        values.put(WallpaperSettings.NAVIGATION_PARTICLES, false);
        WaveScene scene = new WaveScene();
        scene.initialize(reference);
        scene.configure(settings(values));
        Object wallpaper = new Object();
        scene.activate(wallpaper, WALLPAPER);
        long time = 1_000_000_000L;
        scene.advance(wallpaper, time);
        for (int frame = 0; frame < 120; frame++) scene.advance(wallpaper, time += FRAME);
        values.put(WallpaperSettings.PARTICLES, 0);
        scene.configure(settings(values));
        float[] pausedParticles = scene.particles.instances.clone();
        float[] previousWave = scene.wave.controls.clone();
        for (int frame = 0; frame < 600; frame++) scene.advance(wallpaper, time += FRAME);
        check(Arrays.equals(pausedParticles, scene.particles.instances), "Disabled sparkles must stay paused");
        check(!Arrays.equals(previousWave, scene.wave.controls), "Waves must keep moving with sparkles disabled");

        values.put(WallpaperSettings.PARTICLES, 2000);
        scene.configure(settings(values));
        scene.advance(wallpaper, time += FRAME);
        check(!hasFreshBirth(scene.particles), "Resume must sample the current wave before creating new sparkles");
        boolean resumedBirths = false;
        for (int frame = 0; frame < 30; frame++) {
            scene.advance(wallpaper, time += FRAME);
            resumedBirths |= hasFreshBirth(scene.particles);
        }
        check(resumedBirths, "Sparkles must resume normal emission after their samples are refreshed");
    }

    private static boolean hasFreshBirth(ParticleSimulation particles) {
        for (int i = 0; i < particles.instanceCount; i++)
            if (particles.instances[i * 8 + 3] == 0) return true;
        return false;
    }

    private static void exitPresentation(JSONObject reference) throws Exception {
        WaveScene scene = new WaveScene();
        scene.initialize(reference);
        scene.configure(settings(new HashMap<>()));
        Object wallpaper = new Object(), dream = new Object(), preview = new Object();
        int[] completions = {0};
        Runnable ready = () -> completions[0]++;
        scene.activate(dream, DREAM);
        check(scene.beginWallpaperHandoff(dream, ready) == ready,
                "A standalone dream must not wait for a nonexistent wallpaper");
        int[] redraws = {0};
        scene.wallpaperAttached(wallpaper, () -> redraws[0]++);
        check(scene.beginWallpaperHandoff(wallpaper, ready) == ready,
                "Only the active dream can begin the handoff");
        long time = 1_000_000_000L;
        scene.advance(dream, time);
        scene.advance(dream, time += FRAME);
        float[] controls = scene.wave.controls.clone();
        float[] particles = scene.particles.instances.clone();
        long stamp = scene.frameStamp();
        Runnable redraw = scene.beginWallpaperHandoff(dream, ready);
        check(redraw != null && redraw != ready,
                "An attached wallpaper must redraw before exit");
        redraw.run();
        check(redraws[0] == 1 && completions[0] == 0,
                "A hidden wallpaper must be asked for one frame without completing early");
        scene.advance(dream, time += FRAME);
        check(scene.frameStamp() == stamp && Arrays.equals(controls, scene.wave.controls)
                        && Arrays.equals(particles, scene.particles.instances),
                "The final dream state must stay frozen while waiting");
        check(scene.wallpaperPresented(dream, stamp) == null
                        && scene.wallpaperPresented(preview, stamp) == null
                        && scene.wallpaperPresented(new Object(), stamp) == null,
                "A dream, preview or unregistered wallpaper cannot finish the handoff");
        check(scene.wallpaperPresented(wallpaper, stamp - FRAME) == null,
                "A cached old wallpaper frame must not finish the handoff");
        Runnable completed = scene.wallpaperPresented(wallpaper, stamp);
        check(completed == ready, "A matching hidden wallpaper frame must finish the handoff");
        scene.activate(wallpaper, WALLPAPER);
        completed.run();
        check(scene.wallpaperPresented(wallpaper, stamp) == null && completions[0] == 1,
                "The completion must be returned only once");
        scene.advance(dream, time += FRAME);
        check(Arrays.equals(controls, scene.wave.controls),
                "Acknowledgement must rebase time without catching up frozen frames");
        scene.advance(dream, time += FRAME);
        check(!Arrays.equals(controls, scene.wave.controls),
                "The shared scene must keep moving if Android delays dream destruction");
        controls = scene.wave.controls.clone();
        scene.deactivate(dream);
        scene.advance(wallpaper, time += FRAME);
        check(Arrays.equals(controls, scene.wave.controls), "The first wallpaper frame must keep the final state");
        scene.advance(wallpaper, time += FRAME);
        check(!Arrays.equals(controls, scene.wave.controls), "Wallpaper animation must resume after exit");
        scene.activate(dream, DREAM);
        scene.advance(dream, time += FRAME);
        stamp = scene.frameStamp();
        check(scene.beginWallpaperHandoff(dream, ready) != ready, "A later exit must support a new handoff");
        scene.deactivate(dream);
        check(scene.wallpaperPresented(wallpaper, stamp) == null,
                "Losing dream ownership must cancel its pending completion");
        scene.activate(dream, DREAM);
        scene.advance(dream, time += FRAME);
        stamp = scene.frameStamp();
        check(scene.beginWallpaperHandoff(dream, ready) != ready, "A timeout needs a pending handoff");
        controls = scene.wave.controls.clone();
        time += 500_000_000L;
        scene.endWallpaperHandoff();
        check(scene.wallpaperPresented(wallpaper, stamp) == null,
                "A wallpaper frame arriving after timeout must not finish the dream again");
        scene.advance(dream, time += FRAME);
        check(Arrays.equals(controls, scene.wave.controls), "Timeout must exclude the frozen interval");
        scene.endWallpaperHandoff();
        scene.advance(dream, time += FRAME);
        check(!Arrays.equals(controls, scene.wave.controls),
                "Timeout must resume animation and repeated cleanup must not pause it again");
        scene.wallpaperDetached(wallpaper);
        scene.activate(dream, DREAM);
        check(scene.beginWallpaperHandoff(dream, ready) == ready,
                "Removing the installed wallpaper must restore the immediate exit path");
    }

    private static void compare(WaveScene actual, WaveSimulation wave, ParticleSimulation particles) {
        check(Arrays.equals(actual.wave.controls, wave.controls), "Wave history differs across handoff");
        check(actual.particles.instanceCount == particles.instanceCount,
                "Particle count differs across handoff");
        check(Arrays.equals(actual.particles.instances, particles.instances),
                "Particle history differs across handoff");
        check(Arrays.equals(actual.particles.birthHeights, particles.birthHeights),
                "Particle birth anchors differ across handoff");
    }

    private static WallpaperSettings settings(Map<String, Object> values) {
        SharedPreferences preferences = (SharedPreferences) Proxy.newProxyInstance(
                SharedPreferences.class.getClassLoader(), new Class<?>[]{SharedPreferences.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("getAll")) return new HashMap<>(values);
                    throw new AssertionError("Unexpected preference call: " + method.getName());
                });
        return WallpaperSettings.read(preferences);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
