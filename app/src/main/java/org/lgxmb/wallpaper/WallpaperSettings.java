// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Map;

/** One validated snapshot shared by the settings screen and wallpaper engines. */
public final class WallpaperSettings {
    public static final String FPS = "fps";
    public static final String RESOLUTION = "resolutionPercent";
    public static final String MESH = "mesh";
    public static final String PARTICLES = "particleCount";
    static final int MAX_PARTICLES = 2048;
    static final int[] PARTICLE_COUNTS = {0, 500, 1000, MAX_PARTICLES};
    public static final String WAVE_SPEED = "waveSpeedPercent";
    public static final String WAVE_POSITION = "wavePositionPercent";
    public static final String SCROLL_STRENGTH = "scrollStrengthPercent";
    public static final String COLOUR_MONTH = "colourMonth";
    public static final String MATCH_ANDROID_COLOURS = "matchAndroidColours";
    public static final int COLOUR_SYSTEM = 13;
    public static final int COLOUR_CUSTOM = 14;
    public static final String LAST_MONTH = "lastMonth";
    public static final String CUSTOM_PRIMARY = "customPrimary";
    public static final String CUSTOM_SECONDARY = "customSecondary";
    public static final String CUSTOM_TERTIARY = "customTertiary";
    public static final String TIME_MODE = "timeMode";
    public static final String MUSIC_VISUALIZER = "musicVisualizer";
    public static final String AUDIO_RESPONSE_BOOST = "audioResponseBoost";
    static final int MAX_AUDIO_RESPONSE_BOOST = 12;
    public static final String SHIZUKU_AUDIO = "shizukuAudio";
    public static final String CANYON_GROUP = "canyonGroup";
    public static final String CANYON_PRESET = "canyonPreset";
    public static final String CANYON_SMOOTH_TERRAIN = "canyonSmoothTerrain";
    public static final String CANYON_FOCUS_SAMPLES = "canyonFocusSamples";
    public static final int MUSIC_OFF = 0, MUSIC_WAVE = 1, MUSIC_CANYON = 2, MUSIC_GAIA = 3, MUSIC_FILAMENTS = 4;
    public static final int MUSIC_ALIEN_CONTACT = 5, MUSIC_ALLSEEING = 6, MUSIC_CONSCIOUS_THOUGHT = 7,
            MUSIC_MODULAR = 8, MUSIC_ODYSSEY = 9, MUSIC_FIBRE = 10;
    static final int[] MUSIC_MODES = {MUSIC_OFF, MUSIC_WAVE, MUSIC_CANYON, MUSIC_GAIA, MUSIC_FILAMENTS,
            MUSIC_ALIEN_CONTACT, MUSIC_ALLSEEING, MUSIC_CONSCIOUS_THOUGHT, MUSIC_MODULAR, MUSIC_ODYSSEY, MUSIC_FIBRE};
    public static final String BRIGHTNESS = "brightnessPercent";
    // Transient UI state only. The first value in a touch gesture may just be a tap.
    static volatile int brightnessTouchChanges = -1;
    final boolean brightnessDrag;
    public static final String FXAA = "fxaa";
    public static final String HDR = "hdr";
    public static final int HDR_OFF = 0, HDR_VISUALIZERS = 1, HDR_ALWAYS = 2;
    public static final String PAN_ENABLED = "panEnabled";
    public static final String PAN_DISTANCE = "panDistancePercent";
    public static final String NAVIGATION_PARTICLES = "navigationParticles";
    public static final String PHONE_MOTION = "phoneMotion";
    public static final String EXTRA_WAVE_MOTION = "extraWaveMotion";
    public static final String MOTION_STRENGTH = "motionStrengthPercent";
    public static final String SCREENSAVER_BACKGROUND = "screensaverBackgroundPercent";
    public static final String SCREENSAVER_WAVE = "screensaverWavePercent";
    public static final String SCREENSAVER_SPARKLE = "screensaverSparklePercent";

    public final int fps, resolutionPercent, mesh, particleCount;
    public final int waveSpeedPercent, wavePositionPercent, scrollStrengthPercent, panDistancePercent, colourMonth, timeMode, brightnessPercent;
    public final int motionStrengthPercent;
    public final int musicVisualizer, audioResponseBoost, canyonGroup, canyonPreset;
    public final boolean shizukuAudio;
    private final int[] musicVariants = new int[MUSIC_MODES.length];
    public final boolean canyonSmoothTerrain;
    public final int canyonFocusSamples;
    public final int lastMonth, customPrimary, customSecondary, customTertiary;
    public final boolean matchAndroidColours;
    public final int screensaverBackgroundPercent, screensaverWavePercent, screensaverSparklePercent;
    public final int hdrMode;
    public final boolean fxaa, panEnabled, navigationParticles, phoneMotion, extraWaveMotion;

    public static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("wallpaper", Context.MODE_PRIVATE);
    }

    public static WallpaperSettings read(SharedPreferences preferences) {
        return new WallpaperSettings(preferences.getAll());
    }

    private WallpaperSettings(Map<String, ?> values) {
        fps = choice(values, FPS, 60, 30, 60, 120);
        resolutionPercent = choice(values, RESOLUTION, 100, 50, 75, 100);
        mesh = choice(values, MESH, 128, 64, 128);
        // The former 2,000 maximum follows the new default without rewriting preferences.
        particleCount = choice(values, PARTICLES, MAX_PARTICLES, PARTICLE_COUNTS);
        waveSpeedPercent = range(values, WAVE_SPEED, 100, 25, 200);
        wavePositionPercent = range(values, WAVE_POSITION, 40, 20, 80);
        scrollStrengthPercent = range(values, SCROLL_STRENGTH, 0, 0, 100);
        panDistancePercent = range(values, PAN_DISTANCE, 30, 0, 100);
        colourMonth = range(values, COLOUR_MONTH, COLOUR_SYSTEM, 0, COLOUR_CUSTOM);
        matchAndroidColours = flag(values, MATCH_ANDROID_COLOURS, false);
        lastMonth = range(values, LAST_MONTH, colourMonth >= 1 && colourMonth <= 12 ? colourMonth : 1, 1, 12);
        customPrimary = number(values, CUSTOM_PRIMARY, SystemPalette.FALLBACK_PRIMARY) | 0xff000000;
        customSecondary = number(values, CUSTOM_SECONDARY, SystemPalette.FALLBACK_SECONDARY) | 0xff000000;
        customTertiary = number(values, CUSTOM_TERTIARY, SystemPalette.FALLBACK_TERTIARY) | 0xff000000;
        timeMode = range(values, TIME_MODE, 0, 0, 2);
        musicVisualizer = choice(values, MUSIC_VISUALIZER, MUSIC_CANYON, MUSIC_MODES);
        audioResponseBoost = range(values, AUDIO_RESPONSE_BOOST, 0, 0, MAX_AUDIO_RESPONSE_BOOST);
        shizukuAudio = flag(values, SHIZUKU_AUDIO, false);
        for (int mode : MUSIC_MODES) {
            int count = variantCount(mode);
            if (count > 0) musicVariants[mode] = range(values, variantKey(mode), 0, 0, count - 1);
        }
        canyonGroup = range(values, CANYON_GROUP, CanyonPresets.VOYAGE, 0, CanyonPresets.GROUP_NAMES.length - 1);
        canyonPreset = range(values, CANYON_PRESET, 0, 0, CanyonPresets.count(canyonGroup) - 1);
        canyonSmoothTerrain = flag(values, CANYON_SMOOTH_TERRAIN, true);
        canyonFocusSamples = choice(values, CANYON_FOCUS_SAMPLES, 4, 1, 4, 12);
        brightnessPercent = range(values, BRIGHTNESS, 100, 25, 100);
        brightnessDrag = brightnessTouchChanges > 1;
        fxaa = flag(values, FXAA, true);
        // Older versions stored a boolean only when someone changed the HDR switch.
        hdrMode = values.get(HDR) instanceof Boolean oldSwitch
                ? (oldSwitch ? HDR_ALWAYS : HDR_OFF)
                : choice(values, HDR, HDR_VISUALIZERS, HDR_OFF, HDR_VISUALIZERS, HDR_ALWAYS);
        panEnabled = flag(values, PAN_ENABLED, true);
        navigationParticles = flag(values, NAVIGATION_PARTICLES, true);
        phoneMotion = flag(values, PHONE_MOTION, true);
        extraWaveMotion = flag(values, EXTRA_WAVE_MOTION, false);
        motionStrengthPercent = range(values, MOTION_STRENGTH, 100, 0, 100);
        screensaverBackgroundPercent = range(values, SCREENSAVER_BACKGROUND, 0, 0, 100);
        screensaverWavePercent = range(values, SCREENSAVER_WAVE, 50, 0, 100);
        screensaverSparklePercent = range(values, SCREENSAVER_SPARKLE, 100, 0, 100);
    }

    public boolean hdrForScene(boolean visualizerActive) {
        return hdrMode == HDR_ALWAYS || (hdrMode == HDR_VISUALIZERS && visualizerActive);
    }

    static boolean usesSpectrum(int mode) {
        return mode == MUSIC_CANYON || (mode >= MUSIC_FILAMENTS && mode <= MUSIC_FIBRE);
    }

    static int nextVisualizer(int current, boolean[] unavailable) {
        return nextVisualizer(current, unavailable, false);
    }

    static int nextVisualizer(int current, boolean[] unavailable, boolean spectrumOnly) {
        return stepVisualizer(current, unavailable, spectrumOnly, 1, false);
    }

    static int stepVisualizer(int current, boolean[] unavailable, boolean spectrumOnly,
                              int direction, boolean includeWaves) {
        int first = includeWaves ? 0 : 1;
        int index = 0;
        while (index < MUSIC_MODES.length && MUSIC_MODES[index] != current) index++;
        for (int count = 1; count < MUSIC_MODES.length; count++) {
            index += direction;
            if (index >= MUSIC_MODES.length) index = first;
            if (index < first) index = MUSIC_MODES.length - 1;
            int next = MUSIC_MODES[index];
            if (!unavailable[next] && (!spectrumOnly || usesSpectrum(next))) return next;
        }
        return current;
    }

    static int variantCount(int mode) {
        return switch (mode) {
            case MUSIC_ALLSEEING, MUSIC_ALIEN_CONTACT, MUSIC_ODYSSEY -> 5;
            case MUSIC_FIBRE, MUSIC_MODULAR, MUSIC_CONSCIOUS_THOUGHT -> 6;
            default -> 0;
        };
    }

    static String variantKey(int mode) { return "musicVariant" + mode; }

    int musicVariant(int mode) { return musicVariants[mode]; }

    private static int number(Map<String, ?> values, String key, int fallback) {
        Object value = values.get(key);
        return value instanceof Integer ? (Integer) value : fallback;
    }

    private static int choice(Map<String, ?> values, String key, int fallback, int... choices) {
        int value = number(values, key, fallback);
        for (int allowed : choices) if (value == allowed) return value;
        return fallback;
    }

    private static int range(Map<String, ?> values, String key, int fallback, int low, int high) {
        return Math.max(low, Math.min(high, number(values, key, fallback)));
    }

    private static boolean flag(Map<String, ?> values, String key, boolean fallback) {
        Object value = values.get(key);
        return value instanceof Boolean ? (Boolean) value : fallback;
    }
}
