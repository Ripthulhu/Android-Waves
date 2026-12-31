package org.lgxmb.wallpaper;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

/** Host check; Android's interface is mocked without a framework dependency. */
public final class WallpaperSettingsCheck {
    private static WallpaperSettings read(Map<String, Object> values) {
        SharedPreferences preferences = (SharedPreferences) Proxy.newProxyInstance(
                SharedPreferences.class.getClassLoader(), new Class<?>[]{SharedPreferences.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("getAll")) return new HashMap<>(values);
                    throw new AssertionError("Unexpected preference call: " + method.getName());
                });
        return WallpaperSettings.read(preferences);
    }

    public static void main(String[] args) {
        Map<String, Object> values = new HashMap<>();
        WallpaperSettings defaults = read(values);
        check(!defaults.matchAndroidColours && !read(Map.of(WallpaperSettings.MATCH_ANDROID_COLOURS, "true")).matchAndroidColours,
                "Sharing the wallpaper palette must be opt-in");
        check(read(Map.of(WallpaperSettings.MATCH_ANDROID_COLOURS, true)).matchAndroidColours,
                "The Android colour preference must survive a reload");
        check(!defaults.hdrForScene(false) && defaults.hdrForScene(true), "Only visualizers use HDR by default");
        for (Object off : new Object[]{false, WallpaperSettings.HDR_OFF}) {
            values.put(WallpaperSettings.HDR, off);
            WallpaperSettings saved = read(values);
            check(!saved.hdrForScene(false) && !saved.hdrForScene(true), "HDR off must survive an upgrade");
        }
        for (Object always : new Object[]{true, WallpaperSettings.HDR_ALWAYS}) {
            values.put(WallpaperSettings.HDR, always);
            WallpaperSettings saved = read(values);
            check(saved.hdrForScene(false) && saved.hdrForScene(true), "An explicit HDR choice applies to every scene");
        }
        for (Object mode : new Object[]{WallpaperSettings.HDR_VISUALIZERS, -1, "true"}) {
            values.put(WallpaperSettings.HDR, mode);
            check(read(values).hdrMode == WallpaperSettings.HDR_VISUALIZERS, "Invalid values use the visualizers-only default");
        }
        values.remove(WallpaperSettings.HDR);
        check(defaults.musicVisualizer == WallpaperSettings.MUSIC_CANYON
                && CanyonPresets.name(defaults.canyonGroup, defaults.canyonPreset).equals("Voyage 01"),
                "Music starts with Canyon's Voyage 01");
        check(defaults.audioResponseBoost == 0, "Audio response boost must default to 0 dB");
        check(read(Map.of(WallpaperSettings.AUDIO_RESPONSE_BOOST, 6)).audioResponseBoost == 6,
                "The saved audio response boost must survive a reload");
        check(read(Map.of(WallpaperSettings.AUDIO_RESPONSE_BOOST, -1)).audioResponseBoost == 0
                && read(Map.of(WallpaperSettings.AUDIO_RESPONSE_BOOST, 13)).audioResponseBoost == 12,
                "Audio response boost must stay in the 0–12 dB range");
        check(read(Map.of(WallpaperSettings.AUDIO_RESPONSE_BOOST, "6")).audioResponseBoost == 0,
                "An invalid boost preference must use the default");
        int current = WallpaperSettings.MUSIC_OFF;
        boolean[] unavailable = new boolean[WallpaperSettings.MUSIC_MODES.length];
        for (int mode : WallpaperSettings.MUSIC_MODES) {
            if (mode == WallpaperSettings.MUSIC_OFF) continue;
            current = WallpaperSettings.nextVisualizer(current, unavailable);
            check(current == mode, "Three-finger taps should visit each visualizer in settings order");
        }
        check(WallpaperSettings.nextVisualizer(current, unavailable) == WallpaperSettings.MUSIC_WAVE,
                "Cycling past the last visualizer should wrap to the first");
        int pad = WallpaperSettings.MUSIC_OFF;
        for (int i = WallpaperSettings.MUSIC_MODES.length - 1; i >= 0; i--) {
            int previous = WallpaperSettings.stepVisualizer(pad, unavailable, false, -1, true);
            check(previous == WallpaperSettings.MUSIC_MODES[i]
                    && WallpaperSettings.stepVisualizer(previous, unavailable, false, 1, true) == pad,
                    "Shoulder buttons should cycle both ways through regular Waves and every family");
            pad = previous;
        }
        int room = WallpaperSettings.MUSIC_FIBRE;
        for (int mode : WallpaperSettings.MUSIC_MODES) {
            if (!WallpaperSettings.usesSpectrum(mode)) continue;
            room = WallpaperSettings.nextVisualizer(room, unavailable, true);
            check(room == mode, "The room microphone should cycle through the audio-reactive scenes");
        }
        unavailable[WallpaperSettings.MUSIC_WAVE] = unavailable[WallpaperSettings.MUSIC_CANYON] = true;
        check(WallpaperSettings.stepVisualizer(WallpaperSettings.MUSIC_FILAMENTS, unavailable, true, -1, false)
                        == WallpaperSettings.MUSIC_FIBRE,
                "L1 in a room session should skip Gaia, failed Canyon and both wave scenes");
        check(WallpaperSettings.nextVisualizer(current, unavailable) == WallpaperSettings.MUSIC_GAIA,
                "Cycling should skip unavailable visualizers across the wrap");
        check(WallpaperSettings.nextVisualizer(room, unavailable, true) == WallpaperSettings.MUSIC_FILAMENTS,
                "The room microphone should skip failed scenes and nonreactive scenes across the wrap");
        java.util.Arrays.fill(unavailable, true);
        check(WallpaperSettings.nextVisualizer(current, unavailable) == current,
                "Keep the selection when every renderer is unavailable");
        Map<String, Object> visualizer = new HashMap<>();
        int variations = 0;
        for (int mode : WallpaperSettings.MUSIC_MODES) {
            int count = WallpaperSettings.variantCount(mode);
            variations += count;
            if (count > 0) {
                check(defaults.musicVariant(mode) == 0, "Each family starts on its first variation");
                visualizer.put(WallpaperSettings.variantKey(mode), count - 1);
            }
        }
        check(variations == 33 && WallpaperSettings.variantCount(WallpaperSettings.MUSIC_FILAMENTS) == 0,
                "The six add-on families and the original Filaments selection must coexist");
        WallpaperSettings selections = read(visualizer);
        for (int mode : WallpaperSettings.MUSIC_MODES) {
            int count = WallpaperSettings.variantCount(mode);
            if (count > 0) check(selections.musicVariant(mode) == count - 1, "Variation lost on reload: " + mode);
        }
        String fibre = WallpaperSettings.variantKey(WallpaperSettings.MUSIC_FIBRE);
        visualizer.put(fibre, 42);
        check(read(visualizer).musicVariant(WallpaperSettings.MUSIC_FIBRE) == 5, "Invalid variation must stay in range");
        visualizer.put(fibre, "6");
        check(read(visualizer).musicVariant(WallpaperSettings.MUSIC_FIBRE) == 0, "Invalid type must use variation one");
        check(defaults.canyonSmoothTerrain && defaults.canyonFocusSamples == 4, "Smooth the default Canyon mesh");
        visualizer.put(WallpaperSettings.CANYON_SMOOTH_TERRAIN, false);
        visualizer.put(WallpaperSettings.CANYON_FOCUS_SAMPLES, 12);
        check(!read(visualizer).canyonSmoothTerrain && read(visualizer).canyonFocusSamples == 12,
                "Focus quality can be selected independently");
        visualizer.put(WallpaperSettings.CANYON_SMOOTH_TERRAIN, true);
        visualizer.put(WallpaperSettings.CANYON_FOCUS_SAMPLES, 1);
        check(read(visualizer).canyonFocusSamples == 1, "Depth of field can be switched off");
        visualizer.put(WallpaperSettings.CANYON_FOCUS_SAMPLES, 99);
        check(read(visualizer).canyonSmoothTerrain && read(visualizer).canyonFocusSamples == 4,
                "Invalid focus settings keep the original filter");
        visualizer.put(WallpaperSettings.MUSIC_VISUALIZER, WallpaperSettings.MUSIC_GAIA);
        visualizer.put(WallpaperSettings.CANYON_GROUP, 3);
        visualizer.put(WallpaperSettings.CANYON_PRESET, 9);
        check(read(visualizer).musicVisualizer == WallpaperSettings.MUSIC_GAIA && read(visualizer).canyonPreset == 9,
                "Gaia keeps the selected Canyon scene for later");
        for (int mode : WallpaperSettings.MUSIC_MODES) {
            visualizer.put(WallpaperSettings.MUSIC_VISUALIZER, mode);
            check(read(visualizer).musicVisualizer == mode, "Visualizer lost on reload: " + mode);
            boolean reactive = mode != WallpaperSettings.MUSIC_OFF && mode != WallpaperSettings.MUSIC_WAVE
                    && mode != WallpaperSettings.MUSIC_GAIA;
            check(WallpaperSettings.usesSpectrum(mode) == reactive, "Incorrect audio subscription for " + mode);
        }
        visualizer.put(WallpaperSettings.MUSIC_VISUALIZER, 99);
        check(read(visualizer).musicVisualizer == WallpaperSettings.MUSIC_CANYON, "Unknown visualizer fallback");
        visualizer.put(WallpaperSettings.CANYON_GROUP, 6);
        check(read(visualizer).canyonPreset == 3, "Clamp the preset to the selected group size");
        check(defaults.fps == 60 && defaults.resolutionPercent == 100 && defaults.mesh == 128,
                "High resolution and 60 fps must be the defaults");
        check(defaults.particleCount == 2048 && defaults.waveSpeedPercent == 100
                && defaults.wavePositionPercent == 40 && defaults.scrollStrengthPercent == 0
                && defaults.panDistancePercent == 30 && defaults.brightnessPercent == 100,
                "Unexpected motion or brightness defaults");
        check(read(Map.of(WallpaperSettings.PARTICLES, 2000)).particleCount == 2048,
                "The old sparkle maximum must upgrade to 2,048");
        for (int count : new int[]{0, 500, 1000, 2048})
            check(read(Map.of(WallpaperSettings.PARTICLES, count)).particleCount == count,
                    "Sparkle selection changed on reload: " + count);
        check(defaults.colourMonth == WallpaperSettings.COLOUR_SYSTEM && defaults.timeMode == 0 && defaults.fxaa && defaults.panEnabled,
                "System colour, clock, FXAA and scrolling must be enabled by default");
        check(defaults.navigationParticles, "Navigation particles must be enabled by default");
        check(defaults.lastMonth == 1 && defaults.customPrimary == SystemPalette.FALLBACK_PRIMARY
                && defaults.customSecondary == SystemPalette.FALLBACK_SECONDARY
                && defaults.customTertiary == SystemPalette.FALLBACK_TERTIARY,
                "Custom colours must start with the fallback palette without changing System mode");
        check(defaults.screensaverBackgroundPercent == 0 && defaults.screensaverWavePercent == 50
                && defaults.screensaverSparklePercent == 100, "Screen saver defaults must keep sparkles bright above dim waves");
        values.put(WallpaperSettings.SCREENSAVER_BACKGROUND, 0);
        values.put(WallpaperSettings.SCREENSAVER_WAVE, 50);
        values.put(WallpaperSettings.SCREENSAVER_SPARKLE, 100);
        check(read(values).screensaverBackgroundPercent == 0 && read(values).screensaverWavePercent == 50
                && read(values).screensaverSparklePercent == 100, "Screen saver levels must remain independent");
        values.put(WallpaperSettings.SCREENSAVER_BACKGROUND, -1);
        values.put(WallpaperSettings.SCREENSAVER_WAVE, 101);
        values.put(WallpaperSettings.SCREENSAVER_SPARKLE, "100");
        check(read(values).screensaverBackgroundPercent == 0 && read(values).screensaverWavePercent == 100
                && read(values).screensaverSparklePercent == 100, "Invalid screen saver levels must be safe");
        check(defaults.phoneMotion && defaults.motionStrengthPercent == 100, "Phone motion must use the selected default strength");
        check(!defaults.extraWaveMotion, "Shaking moves particles by default");
        values.put(WallpaperSettings.EXTRA_WAVE_MOTION, true);
        check(read(values).extraWaveMotion, "Extra wave motion can be enabled");
        values.put("phoneMotion", false); values.put("motionStrengthPercent", 80);
        check(!read(values).phoneMotion && read(values).motionStrengthPercent == 80, "Phone motion settings must survive");
        values.put("phoneMotion", "true"); values.put("motionStrengthPercent", "80");
        check(read(values).phoneMotion && read(values).motionStrengthPercent == 100, "Invalid motion types use defaults");
        values.put("motionStrengthPercent", -1);
        check(read(values).motionStrengthPercent == 0, "Zero strength must be supported");
        values.put("motionStrengthPercent", 101);
        check(read(values).motionStrengthPercent == 100, "Motion strength must stay bounded");

        values.put("fps", 30); values.put("resolutionPercent", 75); values.put("mesh", 64);
        values.put("particleCount", 500); values.put("waveSpeedPercent", 175);
        values.put("wavePositionPercent", 50);
        values.put("scrollStrengthPercent", 0); values.put("panDistancePercent", 100); values.put("colourMonth", 12);
        values.put("timeMode", 2); values.put("brightnessPercent", 55);
        values.put("fxaa", false); values.put("panEnabled", false);
        values.put("navigationParticles", false);
        WallpaperSettings selected = read(values);
        check(selected.fps == 30 && selected.resolutionPercent == 75 && selected.mesh == 64
                && selected.particleCount == 500 && selected.waveSpeedPercent == 175 && selected.wavePositionPercent == 50
                && selected.scrollStrengthPercent == 0 && selected.panDistancePercent == 100 && selected.colourMonth == 12
                && selected.timeMode == 2 && selected.brightnessPercent == 55
                && !selected.fxaa && !selected.panEnabled && !selected.navigationParticles, "Valid selections must survive");
        values.put("fps", 120);
        check(selected.fps == 30 && read(values).fps == 120, "A saved change must only affect new snapshots");
        values.put("fps", 0);
        check(read(values).fps == 60, "Invalid frame rates use the default");
        values.put(WallpaperSettings.COLOUR_MONTH, WallpaperSettings.COLOUR_SYSTEM);
        check(read(values).colourMonth == WallpaperSettings.COLOUR_SYSTEM, "System colours must survive saving");
        values.put(WallpaperSettings.COLOUR_MONTH, "13");
        check(read(values).colourMonth == WallpaperSettings.COLOUR_SYSTEM, "Invalid colour types must keep the System default");

        for (int legacy = 0; legacy <= 13; legacy++) {
            values.put(WallpaperSettings.COLOUR_MONTH, legacy);
            WallpaperSettings migrated = read(values);
            check(migrated.colourMonth == legacy, "Existing colour selections must keep their meaning");
            check(migrated.lastMonth == (legacy >= 1 && legacy <= 12 ? legacy : 1),
                    "An existing fixed month must initialize the saved Monthly selection");
        }
        values.put(WallpaperSettings.LAST_MONTH, 8);
        values.put(WallpaperSettings.CUSTOM_PRIMARY, 0x00112233);
        values.put(WallpaperSettings.CUSTOM_SECONDARY, 0x88445566);
        values.put(WallpaperSettings.CUSTOM_TERTIARY, 0xff778899);
        for (int mode : new int[]{WallpaperSettings.COLOUR_CUSTOM, WallpaperSettings.COLOUR_SYSTEM, 0, 8,
                WallpaperSettings.COLOUR_CUSTOM}) {
            values.put(WallpaperSettings.COLOUR_MONTH, mode);
            WallpaperSettings switched = read(values);
            check(switched.colourMonth == mode && switched.lastMonth == 8,
                    "Switching colour modes must keep the last picked month");
            check(switched.customPrimary == 0xff112233 && switched.customSecondary == 0xff445566
                    && switched.customTertiary == 0xff778899,
                    "Switching colour modes must preserve each opaque custom colour");
        }
        WallpaperSettings savedCustom = read(values);
        values.put(WallpaperSettings.CUSTOM_PRIMARY, "#aabbcc");
        values.put(WallpaperSettings.CUSTOM_SECONDARY, 0L);
        values.put(WallpaperSettings.CUSTOM_TERTIARY, null);
        values.put(WallpaperSettings.LAST_MONTH, "August");
        WallpaperSettings invalidCustom = read(values);
        check(savedCustom.customPrimary == 0xff112233, "Changing saved values must not mutate an existing snapshot");
        check(invalidCustom.customPrimary == SystemPalette.FALLBACK_PRIMARY
                && invalidCustom.customSecondary == SystemPalette.FALLBACK_SECONDARY
                && invalidCustom.customTertiary == SystemPalette.FALLBACK_TERTIARY && invalidCustom.lastMonth == 1,
                "Invalid custom colour types must use safe defaults");
        values.put(WallpaperSettings.LAST_MONTH, 99);
        check(read(values).lastMonth == 12, "Saved months must remain within the calendar");

        values.put("fps", "60"); values.put("resolutionPercent", 50L); values.put("mesh", true);
        values.put("particleCount", 123); values.put("waveSpeedPercent", -1);
        values.put("wavePositionPercent", -1);
        values.put("scrollStrengthPercent", 999); values.put("panDistancePercent", -3); values.put("colourMonth", -3);
        values.put("timeMode", 9); values.put("brightnessPercent", 0);
        values.put("fxaa", "false"); values.put("panEnabled", 0);
        values.put("navigationParticles", "false");
        WallpaperSettings sanitized = read(values);
        check(sanitized.fps == 60 && sanitized.resolutionPercent == 100 && sanitized.mesh == 128
                && sanitized.particleCount == 2048 && sanitized.fxaa && sanitized.panEnabled && sanitized.navigationParticles,
                "Wrong stored types must use defaults without throwing");
        check(sanitized.waveSpeedPercent == 25 && sanitized.wavePositionPercent == 20
                && sanitized.scrollStrengthPercent == 100 && sanitized.panDistancePercent == 0
                && sanitized.colourMonth == 0 && sanitized.timeMode == 2 && sanitized.brightnessPercent == 25,
                "Out-of-range values must stay within supported bounds");
        values.put("panDistancePercent", 101);
        check(read(values).panDistancePercent == 100, "Pan distance must not exceed the scene width");
        values.put("panDistancePercent", "30");
        check(read(values).panDistancePercent == 30, "Wrong pan distance types must use the subtle default");
        values.put("wavePositionPercent", 101);
        check(read(values).wavePositionPercent == 80, "Wave position must stay within the screen bounds");
        values.put("wavePositionPercent", "50");
        check(read(values).wavePositionPercent == 40, "Wrong wave position types must use the higher default");
        System.out.println("Wallpaper settings checks passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
