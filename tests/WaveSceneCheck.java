package org.lgxmb.wallpaper;

import static org.lgxmb.wallpaper.WaveScene.Host.DREAM;
import static org.lgxmb.wallpaper.WaveScene.Host.FULLSCREEN;
import static org.lgxmb.wallpaper.WaveScene.Host.PREVIEW;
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
        displayLifetime();
        coldWallpaper(reference);
        brightnessTransitions(reference);
        continuity(reference);
        lightingDuringHandoff(reference);
        viewportAndMotion(reference);
        swipeWhileWavesAreHidden(reference);
        exitPresentation(reference);
        wallpaperHandoffTargets(reference);
        sparkleToggle(reference);
        shakeSpeed(reference);
        controllerShake(reference);
        compareFrameRates(reference);
        navigationBetweenFrames(reference);
        gaiaFrameRates(reference);
        gaiaCuts();
        gaiaDeck();
        gaiaTaps(reference);
        musicModes(reference);
        roomVariants(reference);
        rapidVisualizerChanges(reference);
        batterySaver(reference);
        for (int mode : WallpaperSettings.MUSIC_MODES) {
            if (mode >= WallpaperSettings.MUSIC_FILAMENTS) musicEffectHandoff(reference, mode);
        }
        audioBetweenFrames(reference);
        singleCaptureNote(reference);
        canyonTaps();
        visualizerCycle();
        canyonTilt(reference);
        System.out.println("Shared scene handoff checks passed");
    }

    private static void coldWallpaper(JSONObject reference) throws Exception {
        for (int hz : new int[]{24, 60, 120, 144}) {
            WaveIntro intro = new WaveIntro();
            intro.start();
            for (int i = 1; i <= 7 * hz; i++) {
                float last = intro.sparkles;
                intro.advance(60. / hz, 1);
                check(intro.sparkles >= last && intro.sparkles <= 1, "Sparkles reversed");
                if (i == 4 * hz) check(intro.sparkles == 0 && Math.abs(intro.ribbon - .91037) < .001,
                        "Ribbon warms up before the sparkle reveal");
                if (i == 13 * hz / 2) check(Math.abs(intro.sparkles - .684985) < .00001
                        && Math.abs(intro.launch - 1.31133) < .001, "Clock retarget must include particle launches");
            }
            check(!intro.active() && intro.ribbon == 1 && intro.sparkles == 1 && intro.launch == .19f,
                    "Startup failed to restore the normal profile");
        }
        WaveScene scene = new WaveScene();
        scene.initialize(reference);
        scene.activate(scene, WALLPAPER);
        scene.configure(settings(Map.of()));
        scene.startWallpaperIntro();
        check(scene.particles.instanceCount == 0 && scene.wave.intro.ribbon == 0, "Startup inherited a settled field");
        long now = 1_000_000_000L;
        scene.advance(scene, now);
        for (int i = 0; i < 300; i++) scene.advance(scene, now += FRAME);
        float progress = scene.wave.intro.sparkles;
        check(progress > 0 && progress < .1 && scene.particles.instanceCount > 0, "Hidden field must fill before reveal");
        scene.deactivate(scene);
        scene.activate(scene, WALLPAPER);
        scene.startWallpaperIntro();
        scene.advance(scene, now += 60_000_000_000L);
        check(scene.wave.intro.sparkles == progress, "Home return replayed or skipped the intro");
        scene.setVisualizer(scene, WallpaperSettings.MUSIC_WAVE);
        for (int i = 0; i < 32; i++) scene.advance(scene, now += FRAME);
        check(!scene.wave.intro.active() && scene.wave.musicBlend == 1, "Music must take over the reveal");
        scene.startWallpaperIntro();
        check(!scene.wave.intro.active(), "Surface replacement restarted the intro");
        WaveScene paused = new WaveScene();
        paused.initialize(reference);
        paused.pauseForBatterySaver();
        paused.startWallpaperIntro();
        check(!paused.wave.intro.active(), "Leaving Battery Saver restarted the intro");
        WaveScene playing = new WaveScene();
        playing.initialize(reference);
        playing.activate(playing, WALLPAPER);
        playing.setVisualizer(playing, WallpaperSettings.MUSIC_GAIA);
        playing.startWallpaperIntro();
        check(!playing.wave.intro.active(), "Startup must not hide an active visualizer");
    }

    private static void brightnessTransitions(JSONObject reference) throws Exception {
        Object wallpaper = new Object(), dream = new Object();
        WaveScene scene = new WaveScene();
        scene.initialize(reference);
        scene.activate(wallpaper, WALLPAPER);
        scene.configure(settings(Map.of(WallpaperSettings.BRIGHTNESS, 100)));
        long now = 1_000_000_000L;
        scene.advance(wallpaper, now);
        scene.configure(settings(Map.of(WallpaperSettings.BRIGHTNESS, 25)));
        for (int i = 1; i <= 30; i++) {
            scene.advance(wallpaper, now += FRAME);
            float t = i / 60f;
            check(Math.abs(scene.waveBrightness(.25f, 0) - (1 - .75f * t * t * (3 - 2 * t))) < 1e-6,
                    "The Home brightness curve must follow elapsed time");
        }
        scene.activate(dream, DREAM);
        scene.configure(settings(Map.of(WallpaperSettings.BRIGHTNESS, 25)));
        scene.advance(dream, now += FRAME);
        check(scene.waveBrightness(.25f, 0) == .625f, "Changing owners restarted brightness");
        check(scene.waveBrightness(.25f, .5f) == .4375f && scene.waveBrightness(.25f, 1) == .25f,
                "The Home adjustment should disappear with the Home layer");
        ScreensaverFade dim = new ScreensaverFade();
        dim.configure(0, 40, 80);
        dim.setActive(true);
        dim.finish();
        float gain = scene.waveBrightness(.25f, 0);
        check(gain * dim.background == 0 && gain * dim.wave == .25f && gain * dim.sparkles == .5f,
                "Brightness must preserve independent screen saver gains");
        scene.configure(settings(Map.of(WallpaperSettings.BRIGHTNESS, 100)));
        for (int i = 0; i < 30; i++) scene.advance(dream, now += FRAME);
        check(scene.waveBrightness(1, 0) == .8125f, "Retarget must start at the displayed gain");
        try {
            WallpaperSettings.brightnessTouchChanges = 2;
            WallpaperSettings dragged = settings(Map.of(WallpaperSettings.BRIGHTNESS, 44));
            WallpaperSettings.brightnessTouchChanges = -1;
            scene.configure(dragged);
            check(scene.waveBrightness(.44f, 0) == .44f, "Delayed slider dispatch must stay live");
        } finally {
            WallpaperSettings.brightnessTouchChanges = -1;
        }
        scene.configure(settings(Map.of(WallpaperSettings.BRIGHTNESS, 55)));
        check(scene.waveBrightness(.55f, 0) == .44f, "Discrete changes should still fade after scrubbing");
        scene.pauseForBatterySaver();
        check(scene.waveBrightness(.55f, 0) == .55f, "A still frame needs the settled brightness");
        scene.deactivate(dream);
        scene.deactivate(wallpaper);
        scene.activate(wallpaper, WALLPAPER);
        scene.configure(settings(Map.of(WallpaperSettings.BRIGHTNESS, 70)));
        check(scene.waveBrightness(.7f, 0) == .7f, "Resume must display the current preference");
    }

    private static void roomVariants(JSONObject reference) throws Exception {
        int mode = WallpaperSettings.MUSIC_FIBRE;
        int count = WallpaperSettings.variantCount(mode);
        WallpaperSettings saved = settings(Map.of(WallpaperSettings.variantKey(mode), count - 1));
        WaveScene room = new WaveScene();
        room.initialize(reference);
        room.configure(saved);
        room.nextSessionVariant(mode, count);
        check(room.musicVariant(mode) == 0 && saved.musicVariant(mode) == count - 1,
                "The microphone session should start from the saved variation and cycle it locally");
    }

    private static void displayLifetime() {
        DisplayScene primary = DisplayScene.acquire(android.view.Display.DEFAULT_DISPLAY);
        primary.release();
        DisplayScene resumed = DisplayScene.acquire(android.view.Display.DEFAULT_DISPLAY);
        check(resumed == primary, "The main display should remember its animation between hosts");
        resumed.release();

        DisplayScene wallpaper = DisplayScene.acquire(7);
        DisplayScene dream = DisplayScene.acquire(7);
        check(dream == wallpaper && dream != primary, "Overlapping hosts must share only their own display's scene");
        wallpaper.release();
        DisplayScene fullscreen = DisplayScene.acquire(7);
        check(fullscreen == dream, "An overlapping host must keep the external scene alive");
        fullscreen.release();
        dream.disconnected();
        DisplayScene replacement = DisplayScene.acquire(7);
        check(replacement != dream, "A reconnected display must get a new scene");
        dream.disconnected();
        dream.release();
        DisplayScene next = DisplayScene.acquire(7);
        check(next == replacement, "Late teardown must leave the replacement display alone");
        next.release();
        replacement.release();
        DisplayScene reopened = DisplayScene.acquire(7);
        check(reopened != replacement, "Closing the final external host must evict its scene");
        reopened.release();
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

    private static void lightingDuringHandoff(JSONObject reference) throws Exception {
        WaveScene scene = new WaveScene();
        scene.initialize(reference);
        scene.configure(settings(Map.of()));
        Object wallpaper = new Object(), dream = new Object();
        BackgroundClock live = new BackgroundClock(), redraw = new BackgroundClock();
        java.util.TimeZone utc = java.util.TimeZone.getTimeZone("UTC");
        long dawn = 3 * 3_600_000L;
        live.update(dawn, utc, 1, 0);
        int seed = scene.wave.revision;
        scene.syncHomeProfile(wallpaper, live);
        check(scene.wave.revision > seed, "A hidden startup still needs its lighting profile");

        scene.activate(wallpaper, WALLPAPER);
        scene.activate(dream, DREAM);
        scene.advance(dream, 0);
        live.update(dawn + 1000, utc, 1, 0, true);
        live.sampleProfile(500);
        scene.syncHomeProfile(dream, live);
        scene.advance(dream, FRAME / 2);
        int halfTick = scene.wave.revision;
        redraw.update(dawn + 1000, utc, 1, 0);
        scene.syncHomeProfile(wallpaper, redraw);
        check(scene.wave.revision == halfTick, "An overlapping redraw rebased the owner's emitter");
        scene.deactivate(wallpaper);
        scene.syncHomeProfile(wallpaper, redraw);
        check(scene.wave.revision == halfTick, "A hidden redraw changed the live sheet");

        scene.activate(wallpaper, WALLPAPER);
        scene.deactivate(dream);
        scene.pauseForBatterySaver();
        scene.syncHomeProfile(wallpaper, redraw);
        check(scene.wave.revision > halfTick, "A frozen owner must apply lighting without a tick");
    }

    private static int ticks(WaveScene scene) throws Exception {
        java.lang.reflect.Field ticks = WaveSimulation.class.getDeclaredField("ticks");
        ticks.setAccessible(true);
        return ticks.getInt(scene.wave);
    }

    private static void batterySaver(JSONObject reference) throws Exception {
        WaveScene scene = new WaveScene();
        Object dream = new Object(), wallpaper = new Object();
        scene.pauseForBatterySaver(); // Android may request a still before the renderer has loaded.
        scene.initialize(reference);
        scene.configure(settings(Map.of()));
        scene.activate(dream, DREAM);
        scene.setVisualizer(dream, WallpaperSettings.MUSIC_WAVE);
        long time = 1_000_000_000L;
        for (int i = 0; i < 36; i++) scene.advance(dream, time += FRAME);
        check(scene.wave.musicBlend == 1, "Start the pause test on Purple Wave");
        scene.setVisualizer(dream, WallpaperSettings.MUSIC_GAIA);
        scene.advance(dream, time += FRAME);
        Runnable ready = () -> {}, redraw = () -> {};
        scene.wallpaperAttached(wallpaper, redraw);
        scene.beginWallpaperHandoff(dream, ready);
        long before = scene.presentationRevision();
        int ticks = ticks(scene);
        scene.pauseForBatterySaver();
        long frozen = scene.presentationRevision();
        check(!scene.hasMusicVisualizer() && scene.wave.musicBlend == 0 && scene.visualizerDelta == 0,
                "Battery Saver must immediately hide both sides of a music crossfade");
        scene.pauseForBatterySaver();
        check(frozen == scene.presentationRevision() && scene.wallpaperPresented(wallpaper, before) == redraw
                        && scene.wallpaperPresented(wallpaper, frozen) == ready,
                "Only the still wave can complete the handoff");
        scene.advance(dream, time += 3_600_000_000_000L);
        check(ticks(scene) == ticks && scene.visualizerDelta == 0, "Resume without simulating the paused hour");
        scene.setVisualizer(dream, WallpaperSettings.MUSIC_GAIA);
        scene.advance(dream, time + FRAME);
        check(scene.musicWeights[WallpaperSettings.MUSIC_GAIA] > 0, "Music may start again after Battery Saver");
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
            scene.configure(settings(Map.of(WallpaperSettings.PARTICLES, 2048)));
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

    private static void navigationBetweenFrames(JSONObject reference) throws Exception {
        long start = 1_000_000_000L;
        var field = ParticleSimulation.class.getDeclaredField("navigation");
        field.setAccessible(true);
        for (int fps : new int[]{30, 60, 90, 120, 144}) {
            WaveScene scene = new WaveScene();
            scene.initialize(reference);
            scene.configure(settings(Map.of(WallpaperSettings.SCROLL_STRENGTH, 0)));
            Object home = new Object();
            scene.activate(home, WALLPAPER);
            WaveScene.LauncherOffsets offsets = new WaveScene.LauncherOffsets();
            offsets.add(start, .5f, .5f, .5f, .5f);
            offsets.apply(scene, home, start);
            scene.advance(home, start);
            // Right and Up both arrive before the first 30 Hz draw. The last
            // two changes share a worker interval and must retain their order.
            offsets.add(start + 14_000_000L, 1, .5f, .5f, .5f);
            offsets.add(start + 30_000_000L, 1, 0, .5f, .5f);
            offsets.add(start + 89_000_000L, .5f, 0, .5f, .5f);
            offsets.add(start + 90_000_000L, .5f, .5f, .5f, .5f);
            NavigationResponse actual = (NavigationResponse) field.get(scene.particles);
            NavigationResponse expected = new NavigationResponse();
            int tick = 0;
            for (int frame = 1; frame <= fps / 4; frame++) {
                long now = start + Math.round(frame * 1e9 / fps);
                offsets.apply(scene, home, now);
                // Simulate sensor timestamps on a different clock, as after suspend.
                scene.advance(home, now, null, now + 5_000_000_000L);
                while (tick < frame * 60 / fps) {
                    expected.step(switch (++tick) {
                        case 1 -> 1;
                        case 2 -> 2;
                        case 6 -> 0;
                        case 7 -> 3;
                        default -> 4;
                    });
                }
                check(actual.strength == expected.strength && actual.brownian == expected.brownian
                                && actual.rotationY == expected.rotationY,
                        "Navigation at " + fps + " fps disagreed on worker tick " + tick);
            }
            scene.setOffsets(home, 1, .5f, .5f, .5f, scene.frameStamp() + 1);
            scene.pauseForBatterySaver();
            long resumed = start + 5_000_000_000L;
            scene.advance(home, resumed);
            scene.advance(home, resumed + FRAME);
            expected.step(4);
            check(actual.strength == expected.strength, "A paused swipe must not replay on resume");
            offsets.add(resumed + 30_000_000L, .5f, 0, .5f, .5f);
            // At 90 Hz the pause preserves two thirds of a tick. This late
            // change falls before tick six but after tick five at every rate.
            offsets.add(resumed + 286_000_000L, 1, 0, .5f, .5f);
            long late = resumed + 300_000_000L;
            offsets.apply(scene, home, late);
            scene.advance(home, late);
            for (int i = 0; i < 5; i++) expected.step(4);
            expected.step(1);
            check(actual.strength == expected.strength && actual.brownian == expected.brownian,
                    "Only the last 100 ms of a stalled frame may affect the simulation");
        }
    }

    private static void gaiaFrameRates(JSONObject reference) throws Exception {
        for (int hz : new int[]{60, 120}) {
            WaveScene scene = new WaveScene();
            scene.initialize(reference);
            scene.configure(settings(Map.of(WallpaperSettings.PARTICLES, 0)));
            Object host = new Object();
            scene.activate(host, WALLPAPER);
            scene.setVisualizer(host, WallpaperSettings.MUSIC_GAIA);
            long start = 1_000_000_000L;
            scene.advance(host, start);
            GaiaFlight.Shot shot = scene.gaiaFlight.shot();
            double firstKeyframe = (double) shot.duration() / (shot.poses().length - 1) / shot.rate();
            for (int frame = 1; frame < firstKeyframe * hz; frame++) {
                scene.advance(host, start + Math.round(frame * 1_000_000_000d / hz));
            }
            scene.advance(host, start + Math.round(firstKeyframe * 1_000_000_000d));
            float[] pose = new float[11];
            scene.gaiaFlight.pose(pose);
            for (int i = 0; i < pose.length; i++)
                check(Math.abs(pose[i] - shot.poses()[1][i]) < .0001, "Gaia camera drifted at " + hz + " fps");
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
        check(GaiaPaths.clampExposure(24, .37f) == .4f && GaiaPaths.clampExposure(19, 1.16f) == .24f
                        && GaiaPaths.clampExposure(20, 1.16f) == .84f,
                "Camera cuts should use the incoming shot's exposure limits");
        HashSet<GaiaFlight.Shot> shots = new HashSet<>();
        float[] pose = new float[11];
        double time = 0;
        for (int i = 0; i < 30; i++) {
            GaiaFlight.Shot shot = flight.shot();
            float startExposure = flight.exposure(), target = GaiaPaths.LIGHTS[flight.shotIndex()].exposure();
            check(shots.add(shot), "Gaia repeated a shot before finishing the deck");
            double length = (double) shot.duration() / shot.rate();
            time += length;
            for (int sample = 0; sample < 16; sample++) {
                flight.pose(pose);
                check(pose[9] > 1 && pose[10] > 0 && pose[10] < 90, "Invalid Gaia distance or lens");
                flight.advance(length / 16);
                if (sample == 0) {
                    double expected = target + (startExposure - target) * Math.pow(.99, 60 * length / 16);
                    check(Math.abs(flight.exposure() - expected) < .00001, "Gaia exposure should settle in real time");
                }
            }
            // Float input rates can put the last sample a few ulps before the cut.
            flight.advance(1e-6);
            check(flight.shot() != shot, "Consecutive Gaia shots should be distinct");
            check(Math.abs(flight.exposure() - GaiaPaths.clampExposure(flight.shotIndex(), target)) < .00005,
                    "A Gaia cut should carry exposure over from the outgoing shot");
        }
        check(Math.abs(time - 4166.67) < .05, "Gaia's deck should take about 69 minutes 27 seconds");
    }

    private static void gaiaTaps(JSONObject reference) throws Exception {
        WaveScene scene = new WaveScene();
        scene.initialize(reference);
        Object home = new Object(), other = new Object(), dream = new Object();
        scene.activate(home, WALLPAPER);
        check(!scene.tapVisualizer(home, 1), "A tap on idle waves must leave Gaia alone");
        scene.setVisualizer(home, WallpaperSettings.MUSIC_GAIA);
        scene.activate(dream, DREAM);
        check(!scene.tapVisualizer(home, 1) && !scene.tapVisualizer(dream, 1),
                "Neither the covered wallpaper nor the screen saver can skip a Gaia shot");
        scene.deactivate(dream);
        check(!scene.tapVisualizer(other, 1) && !scene.tapVisualizer(home, 2),
                "Only a single tap from the active host can change the Gaia camera");

        long time = 1_000_000_000L;
        scene.advance(home, time);
        for (int i = 0; i < 36; i++) scene.advance(home, time += FRAME);
        GaiaFlight flight = scene.gaiaFlight;
        HashSet<GaiaFlight.Shot> seen = new HashSet<>();
        for (int i = 0; i < GaiaPaths.SHOTS.length; i++) {
            GaiaFlight.Shot outgoing = flight.shot(), last = outgoing;
            check(seen.add(outgoing), "Manual camera changes must work through the shuffled deck");
            float[] before = new float[11], after = new float[11];
            flight.pose(before);
            check(scene.tapVisualizer(home, 1), "Single tap should advance Gaia");
            flight.pose(after);
            check(flight.shot() == outgoing && Arrays.equals(before, after) && flight.visibility() == 1,
                    "A tap must begin the fade from the current camera pose");
            int cuts = 0;
            for (int frame = 1; frame <= 84; frame++) {
                float previous = flight.visibility();
                scene.advance(home, time += FRAME);
                if (frame == 18) {
                    check(flight.shot() == outgoing && flight.visibility() > 0 && flight.visibility() < 1,
                            "Outgoing camera should fade promptly");
                    scene.tapVisualizer(home, 1);
                }
                if (flight.shot() != last) {
                    cuts++;
                    last = flight.shot();
                    check(Math.max(previous, flight.visibility()) < .04f, "The angle should change in darkness");
                }
                if (frame == 30) check(flight.shot() == outgoing && flight.visibility() > 0,
                        "The outgoing camera must still be visible half a second after the tap");
                if (frame == 57) check(flight.shot() != outgoing && flight.visibility() > .25f && flight.visibility() < .75f,
                        "The incoming camera should be halfway through its fade");
            }
            check(cuts == 1 && flight.visibility() == 1, "Repeated taps during fade-out should make one cut");
        }
    }

    private static void controllerShake(JSONObject reference) throws Exception {
        float[] shaken = shakeParticles(reference, 100, true, true);
        check(!Arrays.equals(shaken, shakeParticles(reference, 100, false, false)),
                "The controller must reach the sparkle worker");
        check(Arrays.equals(shaken, shakeParticles(reference, 0, true, false)),
                "A disabled phone's saved strength must not mute the controller");
        check(Arrays.equals(shaken, shakeParticles(reference, 25, true, true)),
                "The phone strength must not attenuate a connected controller");
    }

    private static float[] shakeParticles(JSONObject reference, int strength, boolean shake, boolean withPhone)
            throws Exception {
        WaveScene scene = new WaveScene();
        scene.initialize(reference);
        scene.activate(scene, FULLSCREEN);
        scene.configure(settings(Map.of(WallpaperSettings.PHONE_MOTION, withPhone,
                WallpaperSettings.MOTION_STRENGTH, strength)));
        ControllerSensors.Stream pad = new ControllerSensors.Stream(true);
        PadSamples phone = withPhone ? new PadSamples() : null;
        long time = 1_000_000_000L;
        if (phone != null) phone.start(0, time);
        scene.advance(scene, time);
        for (int i = 0; i < 12; i++) {
            time += FRAME;
            if (phone != null) phone.acceleration(0, 0, 9.80665f, time);
            pad.packet(android.hardware.Sensor.TYPE_ACCELEROMETER, shake && i == 4 ? 20 : 0, 9.80665f, 0, time);
            scene.advance(scene, time, pad.samples(time, phone), time);
        }
        return scene.particles.instances;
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

    private static void swipeWhileWavesAreHidden(JSONObject reference) throws Exception {
        WaveScene scene = new WaveScene();
        scene.initialize(reference);
        scene.configure(settings(Map.of(WallpaperSettings.SCROLL_STRENGTH, 100)));
        Object home = new Object();
        scene.activate(home, WALLPAPER);
        scene.setOffsets(home, 0, 0, .5f, 0);
        scene.setVisualizer(home, WallpaperSettings.MUSIC_GAIA);
        long time = FRAME;
        for (int i = 0; i < 40; i++) scene.advance(home, time += FRAME);
        check(scene.waveWeight() == 0, "Gaia must cover the waves before the swipe");
        int revision = scene.wave.revision;
        scene.setOffsets(home, 1, 0, .5f, 0);
        for (int i = 0; i < 120; i++) scene.advance(home, time += FRAME);
        check(scene.wave.revision == revision, "An off-screen swipe must leave wave physics paused");
        scene.setVisualizer(home, WallpaperSettings.MUSIC_OFF);
        scene.advance(home, time + FRAME);
        check(scene.scroll.pan(4, true, 1) == -3 && scene.scroll.speed(1) == 1,
                "Returning waves must use the current page without replaying an old swipe");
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
        check(Math.abs(scene.canyonTiltX + .5f) < .001f && scene.canyonPitch() == 0,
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
        check(scene.canyonTiltX > .49f && scene.canyonPitch() == 0, "Landscape must also work with accelerometer input");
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
        check(scene.canyonTiltX < -.32f && scene.canyonTiltX > -.35f && Math.abs(scene.canyonPitch()) < .001f,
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
            scene.setDisplaySize(120, 240);
            float portraitPitch = scene.canyonPitch();
            scene.setDisplaySize(240, 120);
            float landscapePitch = scene.canyonPitch();
            check(portraitPitch > .32f && portraitPitch < .35f && landscapePitch < -.32f && landscapePitch > -.35f
                            && Math.abs(scene.canyonTiltX) < .001f,
                    "Only a portrait display reverses pitch at display rotation " + rotation);

            time += 600_000_000L;
            scene.setCanyonRotationVector(dream, rotation, 0, 0, 0, 1, time);
            scene.advance(dream, time, null, time);
            for (int i = 0; i < 36; i++) {
                time += FRAME;
                scene.setCanyonRotationVector(dream, rotation, y, -x, 0, uprightW, time);
                scene.advance(dream, time, null, time);
            }
            check(scene.canyonTiltX < -.32f && scene.canyonTiltX > -.35f && Math.abs(scene.canyonPitch()) < .001f,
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
        check(scene.visibleSpectrumMode() == WallpaperSettings.MUSIC_CANYON,
                "Keep Canyon listening while Gaia prepares and its fade is queued");
        check(Arrays.equals(midway, scene.musicWeights), "An interrupted fade must start from the displayed mix");
        for (int n = 0; n < 5; n++) scene.advance(dream, time += FRAME);
        float sum = 0;
        for (float weight : scene.musicWeights) sum += weight;
        check(Math.abs(sum - 1) < .00001f && scene.musicWeights[WallpaperSettings.MUSIC_GAIA] == 0 && scene.waveWeight() > 0,
                "Finish the current two-layer fade before starting Gaia");
        midway = scene.musicWeights.clone();
        scene.deactivate(dream);
        scene.advance(home, time += FRAME);
        check(Arrays.equals(midway, scene.musicWeights), "Screen saver exit must preserve all scene weights");
        for (int n = 0; n < 50; n++) scene.advance(home, time += FRAME);
        float[] frozen = scene.wave.controls.clone();
        scene.advance(home, time += FRAME);
        check(scene.waveWeight() == 0 && scene.musicWeights[WallpaperSettings.MUSIC_GAIA] == 1
                        && Arrays.equals(frozen, scene.wave.controls), "An opaque Gaia should suspend the wave");
        check(scene.visibleSpectrumMode() == WallpaperSettings.MUSIC_OFF, "The completed Gaia fade must release Canyon audio");
        scene.setVisualizer(home, WallpaperSettings.MUSIC_OFF);
        float[] before = new float[11], after = new float[11];
        scene.gaiaFlight.pose(before);
        scene.advance(home, time += FRAME);
        scene.gaiaFlight.pose(after);
        check(scene.hasMusicVisualizer(), "The output mode must follow the visible fade after playback stops");
        check(!Arrays.equals(before, after) && scene.waveWeight() > 0 && scene.waveWeight() < .01f,
                "Music stop must fade out the moving orbit");
        for (int n = 0; n < 35; n++) scene.advance(home, time += FRAME);
        check(!scene.hasMusicVisualizer(), "The completed fade must return to the wallpaper output mode");
        check(scene.wave.musicBlend == 0 && !Arrays.equals(frozen, scene.wave.controls),
                "Stopping music must restore the moving home wave");
    }

    private static void rapidVisualizerChanges(JSONObject reference) throws Exception {
        WaveScene scene = new WaveScene();
        scene.initialize(reference);
        scene.configure(settings(Map.of(WallpaperSettings.PARTICLES, 0)));
        Object home = new Object();
        scene.activate(home, WALLPAPER);
        long time = 1_000_000_000L;
        scene.advance(home, time);
        for (int mode = WallpaperSettings.MUSIC_CANYON; mode <= WallpaperSettings.MUSIC_FIBRE; mode++) {
            float[] before = scene.musicWeights.clone();
            scene.setVisualizer(home, mode);
            check(Arrays.equals(before, scene.musicWeights), "Selecting a scene must leave the current image intact");
            for (int frame = 0; frame < 6; frame++) {
                scene.advance(home, time += FRAME);
                int live = 0;
                float sum = 0;
                for (float weight : scene.musicWeights) {
                    if (weight > 0) live++;
                    sum += weight;
                }
                check(live <= 2 && Math.abs(sum - 1) < .00001f, "Keep two live layers and full coverage");
            }
        }
        for (int frame = 0; frame < 60; frame++) scene.advance(home, time += FRAME);
        check(scene.musicWeights[WallpaperSettings.MUSIC_FIBRE] == 1, "The latest selection wins");
    }

    private static void musicEffectHandoff(JSONObject reference, int mode) throws Exception {
        WaveScene scene = new WaveScene();
        scene.initialize(reference);
        int variation = Math.max(0, WallpaperSettings.variantCount(mode) - 1);
        scene.configure(settings(Map.of(WallpaperSettings.PARTICLES, 0, WallpaperSettings.variantKey(mode), variation)));
        Object home = new Object(), dream = new Object();
        scene.activate(home, WALLPAPER);
        long time = 1_000_000_000L;
        float[] spectrum = new float[MusicBands.SNAPSHOT_SIZE];
        spectrum[67] = 1f;
        spectrum[MusicBands.CANYON_LEVELS] = .35f;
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
        check(scene.musicVariant(mode) == variation && scene.musicBands.input(MusicBands.K, 0) == .35f,
                "The first screensaver frame must keep the variation and detector state");
        check(scene.musicTime == phase && scene.musicBands.bass == bass,
                "The first screensaver frame must keep the current phase and audio response");

        scene.setVisualizer(dream, WallpaperSettings.MUSIC_OFF);
        scene.advance(dream, time += FRAME);
        check(scene.hasMusicVisualizer() && scene.visibleSpectrumMode() == mode
                        && scene.musicBands.bass < bass && scene.musicTime > phase,
                "Music stop must release the audio levels and keep HDR through the fade");
        for (int frame = 0; frame < 36; frame++) scene.advance(dream, time += FRAME);
        check(!scene.hasMusicVisualizer() && scene.visibleSpectrumMode() == WallpaperSettings.MUSIC_OFF && scene.waveWeight() == 1,
                "The music scene must fade back to the regular waves");
    }

    private static void audioBetweenFrames(JSONObject reference) throws Exception {
        float[][] turns = new float[3][];
        for (int run = 0; run < turns.length; run++) {
            WaveScene scene = new WaveScene();
            scene.initialize(reference);
            scene.configure(settings(Map.of(WallpaperSettings.PARTICLES, 0)));
            Object home = new Object();
            scene.activate(home, WALLPAPER);
            scene.setVisualizer(home, WallpaperSettings.MUSIC_ALLSEEING);
            MusicSnapshots history = new MusicSnapshots();
            float[] spectrum = new float[MusicBands.SNAPSHOT_SIZE];
            long start = 1_000_000_000L;
            scene.advance(home, start, null, 0, spectrum, history);
            for (int tick = 1; tick <= 90; tick++) {
                long now = start + tick * 16_666_667L;
                spectrum[MusicBands.CANYON_LEVELS + 1] = run != 2 && tick % 6 == 1 ? 1 : 0;
                history.record(now - 1_000, spectrum);
                if (run == 0 || tick % 2 == 0) scene.advance(home, now, null, 0, spectrum, history);
            }
            turns[run] = scene.patternMotion.turns;
            check(history.read(start + 1_500_000_030L, 0, spectrum), "A recent silent sample is still fresh");
            check(!history.read(start + 2_000_000_000L, 0, spectrum), "Expired audio must signal missing levels");
            for (float value : spectrum) check(value == 0, "Stale playback must return silence");
            history.clear();
            check(!history.read(start + 1_500_000_030L, 0, spectrum), "A restarted reader must wait for new audio");
        }
        check(Math.abs(turns[0][0] - turns[1][0]) < 1e-5f,
                "A note between two 30 fps frames must turn the rings exactly as it does at 60 fps");
        check(Math.abs(turns[1][0] - turns[2][0]) > .01f, "The intervening notes must actually influence the rings");
    }

    private static void singleCaptureNote(JSONObject reference) throws Exception {
        long start = 1_000_000_000L;
        float[] spectrum = new float[MusicBands.SNAPSHOT_SIZE];
        int band = MusicBands.CANYON_LEVELS + 1;
        // One captured note at 384 ms, silence again at 400. The ring must see it on tick 24 only.
        float[] expected = new float[61];
        MusicBands bands = new MusicBands();
        PatternMotion nativeRate = new PatternMotion();
        for (int tick = 1; tick <= 60; tick++) {
            spectrum[band] = tick == 24 ? 1 : 0;
            bands.advance(1f/60, spectrum);
            nativeRate.advanceAllseeing(1f/60, bands);
            expected[tick] = nativeRate.turns[0];
        }
        for (int fps : new int[]{30,60,120,144}) {
            WaveScene scene = new WaveScene();
            scene.initialize(reference);
            scene.configure(settings(Map.of(WallpaperSettings.PARTICLES, 0)));
            Object home = new Object();
            scene.activate(home, WALLPAPER);
            scene.setVisualizer(home, WallpaperSettings.MUSIC_ALLSEEING);
            MusicSnapshots history = new MusicSnapshots();
            scene.advance(home, start, null, 0, spectrum, history);
            int captureMs = 0;
            for (int frame = 1; frame <= fps; frame++) {
                long elapsedNs = Math.round(frame * 1_000_000_000.0 / fps);
                while (captureMs * 1_000_000L <= elapsedNs) {
                    spectrum[band] = captureMs == 384 ? 1 : 0;
                    history.record(start + captureMs * 1_000_000L, spectrum);
                    captureMs += 16;
                }
                scene.advance(home, start + elapsedNs, null, 0, spectrum, history);
                if (frame * 60 % fps == 0) {
                    int tick = frame * 60 / fps;
                    check(Math.abs(scene.patternMotion.turns[0] - expected[tick]) < 1e-6f,
                            "Short note dropped or repeated at " + fps + " fps on tick " + tick);
                }
            }
            Object dream = new Object();
            scene.activate(dream, DREAM);
            long resumed = start + 1_100_000_000L;
            spectrum[band] = 1;
            history.record(resumed - 16_000_000L, spectrum);
            spectrum[band] = 0;
            history.record(resumed, spectrum);
            scene.advance(dream, resumed, null, 0, spectrum, history);
            scene.advance(dream, resumed + FRAME, null, 0, spectrum, history);
            check(Math.abs(scene.patternMotion.turns[0] - (expected[60] - .4f * .016f)) < 1e-6f,
                    "The screensaver replayed a note captured during the handoff");
        }
    }

    private static void canyonTaps() {
        WaveScene scene = new WaveScene();
        Object home = new Object(), other = new Object(), dream = new Object();
        scene.activate(home, WALLPAPER);
        scene.activate(other, WALLPAPER);
        scene.setVisualizer(home, WallpaperSettings.MUSIC_CANYON);
        check(!scene.tapVisualizer(home, 2), "Canyon hasn't drawn its first frame yet");
        scene.canyonTerrain = new CanyonTerrain();
        scene.canyonTerrain.flight.sample(new float[4][CanyonPresets.SIZE], 0, 0, 0);
        check(!scene.tapVisualizer(other, 2), "Only the visible scene owner handles the tap");
        check(scene.tapVisualizer(home, 1), "A home-screen tap should advance the live Canyon preset");
        check(scene.tapVisualizer(home, 2), "A two-finger tap should change the live group");
        Object player = new Object();
        scene.setOffsets(home, 0f, 0f, .5f, 0f);
        float pan = scene.scroll.pan(4, true, .3f);
        scene.activate(player, FULLSCREEN);
        scene.activate(home, WALLPAPER);
        scene.setVisualizer(home, WallpaperSettings.MUSIC_OFF);
        check(scene.tapVisualizer(player, 1) && !scene.tapVisualizer(home, 1),
                "The full-screen player must control the current flight while Home is still visible");
        scene.setOffsets(player, .5f, 0f, 0f, 0f);
        scene.scroll.advance(.1f);
        check(scene.scroll.pan(4, true, .3f) == pan, "Full screen must retain the home page offset");
        scene.activate(dream, DREAM);
        check(!scene.tapVisualizer(player, 2) && !scene.tapVisualizer(dream, 1),
                "Exiting the screen saver should keep its preset");
        scene.deactivate(dream);
        check(scene.isOwner(player), "Waking must return control to the visible full-screen player");
        scene.deactivate(player);
        check(scene.isOwner(home), "Closing full screen must return control to the wallpaper");
        scene.setVisualizer(home, WallpaperSettings.MUSIC_OFF);
        check(!scene.tapVisualizer(home, 2), "A tap after music stops must leave Canyon alone");
    }

    private static void visualizerCycle() {
        WaveScene scene = new WaveScene();
        Object home = new Object(), player = new Object(), dream = new Object(), preview = new Object();
        scene.activate(home, WALLPAPER);
        check(!scene.canCycleVisualizer(home, WALLPAPER, scene.visualizer), "An idle wallpaper must ignore the gesture");
        int playing = MusicPlayback.playbackMode(WallpaperSettings.MUSIC_CANYON, scene.visualizer, true, 1000);
        check(scene.canCycleVisualizer(home, WALLPAPER, playing),
                "Home must still cycle when music is playing but a failed renderer left only waves visible");
        scene.setVisualizer(home, WallpaperSettings.MUSIC_GAIA);
        check(scene.canCycleVisualizer(home, WALLPAPER, scene.visualizer), "A playing visualizer on Home can cycle");
        scene.activate(player, FULLSCREEN);
        check(!scene.canCycleVisualizer(home, WALLPAPER, scene.visualizer), "A covered wallpaper cannot switch the visualizer");
        scene.setVisualizer(player, WallpaperSettings.MUSIC_OFF);
        check(scene.canCycleVisualizer(player, FULLSCREEN, scene.visualizer), "Full screen can start cycling from Off");
        scene.activate(dream, DREAM);
        scene.setVisualizer(dream, WallpaperSettings.MUSIC_GAIA);
        check(!scene.canCycleVisualizer(dream, DREAM, scene.visualizer) && !scene.canCycleVisualizer(player, FULLSCREEN, scene.visualizer),
                "A screen saver taking over must block visualizer gestures on both surfaces");
        scene.deactivate(dream);
        scene.deactivate(player);
        scene.deactivate(home);
        scene.activate(preview, PREVIEW);
        scene.setVisualizer(preview, WallpaperSettings.MUSIC_GAIA);
        check(!scene.canCycleVisualizer(preview, PREVIEW, scene.visualizer), "A wallpaper preview cannot change the selection");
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
        check(scene.particles.limit == 2048, "Restoring the old sparkle maximum must use all 2,048 slots");
        scene.advance(wallpaper, time += FRAME);
        check(!hasFreshBirth(scene.particles), "Resume must sample the current wave before creating new sparkles");
        boolean resumedBirths = false;
        for (int frame = 0; frame < 30; frame++) {
            scene.advance(wallpaper, time += FRAME);
            resumedBirths |= hasFreshBirth(scene.particles);
        }
        check(resumedBirths, "Sparkles must resume normal emission after their samples are refreshed");
    }

    private static boolean hasFreshBirth(ParticleSimulation particles) throws ReflectiveOperationException {
        // Births have already integrated once, so age equals one age increment.
        var field = ParticleSimulation.class.getDeclaredField("state");
        field.setAccessible(true);
        double[] state = (double[]) field.get(particles);
        for (int i = 0; i < state.length; i += 12)
            if (state[i + 3] > 0 && state[i + 3] == state[i + 7]) return true;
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
        long stamp = scene.presentationRevision();
        Runnable redraw = scene.beginWallpaperHandoff(dream, ready);
        check(redraw != null && redraw != ready,
                "An attached wallpaper must redraw before exit");
        redraw.run();
        check(redraws[0] == 1 && completions[0] == 0,
                "A hidden wallpaper must be asked for one frame without completing early");
        scene.advance(dream, time += FRAME);
        check(scene.presentationRevision() == stamp && Arrays.equals(controls, scene.wave.controls)
                        && Arrays.equals(particles, scene.particles.instances),
                "The final dream state must stay frozen while waiting");
        check(scene.wallpaperPresented(dream, stamp) == null
                        && scene.wallpaperPresented(preview, stamp) == null
                        && scene.wallpaperPresented(new Object(), stamp) == null,
                "A dream, preview or unregistered wallpaper cannot finish the handoff");
        scene.wallpaperPresented(wallpaper, stamp - 1).run();
        check(redraws[0] == 2 && completions[0] == 0, "A stale frame should request a fresh wallpaper buffer");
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
        stamp = scene.presentationRevision();
        check(scene.beginWallpaperHandoff(dream, ready) != ready, "A later exit must support a new handoff");
        scene.deactivate(dream);
        check(scene.wallpaperPresented(wallpaper, stamp) == null,
                "Losing dream ownership must cancel its pending completion");
        scene.activate(dream, DREAM);
        scene.advance(dream, time += FRAME);
        stamp = scene.presentationRevision();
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

    private static void wallpaperHandoffTargets(JSONObject reference) throws Exception {
        WaveScene scene = new WaveScene();
        scene.initialize(reference);
        Object dream = new Object(), home = new Object(), lock = new Object();
        int[] requests = new int[2];
        Runnable ready = () -> {};
        scene.wallpaperAttached(home, () -> requests[0]++);
        scene.wallpaperAttached(lock, () -> requests[1]++);
        scene.activate(home, WALLPAPER);
        scene.activate(dream, DREAM);
        long time = 1_000_000_000L;
        scene.advance(dream, time);
        long stamp = scene.presentationRevision();
        scene.beginWallpaperHandoff(dream, ready).run();
        check(requests[0] == 1 && requests[1] == 0, "Only the visible wallpaper needs a handoff frame");
        check(scene.wallpaperPresented(lock, stamp) == null, "A hidden buffer cannot acknowledge the visible wallpaper");
        check(scene.wallpaperDetached(lock) == null, "Losing a hidden surface must not queue a second visible frame");
        scene.wallpaperAttached(lock, () -> requests[1]++);
        scene.advance(dream, time += FRAME);
        check(scene.presentationRevision() == stamp, "The visible wallpaper still needs the frozen frame");
        check(scene.wallpaperPresented(home, stamp) == ready, "The visible wallpaper should complete the handoff");

        scene.beginWallpaperHandoff(dream, ready).run();
        scene.activate(lock, WALLPAPER);
        scene.deactivate(home).run();
        check(requests[1] == 1 && scene.wallpaperPresented(home, stamp) == null,
                "A visibility change must redirect the pending handoff");
        check(scene.wallpaperPresented(lock, stamp) == ready, "The new visible wallpaper can acknowledge the frame");

        scene.beginWallpaperHandoff(dream, ready).run();
        scene.wallpaperDetached(lock).run();
        scene.deactivate(lock);
        check(requests[0] == 3 && scene.wallpaperPresented(lock, stamp) == null,
                "Losing the visible surface must request the remaining hidden wallpaper");
        check(scene.wallpaperPresented(home, stamp) == ready, "A lone hidden wallpaper may finish the handoff");

        scene.beginWallpaperHandoff(dream, ready).run();
        check(scene.wallpaperDetached(home) == ready, "Detaching the last wallpaper must release the dream immediately");
        check(scene.wallpaperPresented(home, stamp) == null, "A detached buffer cannot finish exit twice");
        scene.advance(dream, time += FRAME);
        check(scene.presentationRevision() > stamp && scene.visualizerDelta == 0,
                "Removing the last wallpaper should unfreeze the scene and rebase its clock");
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
