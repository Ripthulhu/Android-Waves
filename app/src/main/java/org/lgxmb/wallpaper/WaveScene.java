// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.util.ArrayList;
import java.util.HashMap;
import org.json.JSONException;
import org.json.JSONObject;

/** CPU animation shared across surfaces. Callers hold this scene's monitor. */
final class WaveScene {
    enum Host { WALLPAPER, PREVIEW, FULLSCREEN, DREAM }

    WaveSimulation wave;
    ParticleSimulation particles;
    final ScrollMotion scroll = new ScrollMotion();
    final PhoneMotionResponse phoneMotion = new PhoneMotionResponse();
    private final ArrayList<Object> wallpapers = new ArrayList<>();
    private final ArrayList<Object> fullscreenHosts = new ArrayList<>();
    private final ArrayList<Object> dreams = new ArrayList<>();
    private final FrameTiming timing = new FrameTiming();
    private Object owner;
    private WallpaperSettings configured;
    private int[] sessionVariants;
    private long lastFrameNs = Long.MIN_VALUE;
    private long presentationRevision;
    private float waveSpeed = 1, scrollStrength;
    final float[] musicWeights = new float[WallpaperSettings.MUSIC_MODES.length];
    private final float[] fadeStart = new float[musicWeights.length];
    private float fadeProgress = 1;
    int visualizer = WallpaperSettings.MUSIC_OFF;
    private int requestedVisualizer = WallpaperSettings.MUSIC_OFF;
    final GaiaFlight gaiaFlight = new GaiaFlight();
    double musicTime;
    final MusicBands musicBands = new MusicBands();
    private final long[] previousAudioFrame = new long[musicWeights.length];
    private final long[] consumedAudio = new long[musicWeights.length];
    ConsciousFlock consciousFlock;
    ModularMotion modularMotion;
    OdysseyMotion odysseyMotion;
    PatternMotion patternMotion;
    FibreMotion fibreMotion;
    float visualizerDelta;
    CanyonTerrain canyonTerrain;
    float canyonTiltX;
    private float canyonTiltY;
    private boolean portraitDisplay;
    private final PhoneMotion canyonMotion = new PhoneMotion(true);
    private int canyonRotation = -1;
    private float canyonTiltGain;
    private final HashMap<Object, Runnable> attachedWallpapers = new HashMap<>();
    private boolean awaitingWallpaper;
    private Runnable wallpaperReady;

    WaveScene() {
        musicWeights[WallpaperSettings.MUSIC_OFF] = 1;
    }

    void initialize(JSONObject reference) throws JSONException {
        if (wave != null) return;
        WaveSimulation createdWave = new WaveSimulation(reference);
        ParticleSimulation createdParticles = new ParticleSimulation(reference, createdWave);
        wave = createdWave;
        particles = createdParticles;
    }

    void activate(Object host, Host role) {
        ArrayList<Object> active;
        switch (role) {
            case DREAM: active = dreams; break;
            case FULLSCREEN: active = fullscreenHosts; break;
            default: active = wallpapers;
        }
        if (!active.contains(host)) active.add(host);
        chooseOwner();
    }

    void deactivate(Object host) {
        wallpapers.remove(host);
        fullscreenHosts.remove(host);
        dreams.remove(host);
        chooseOwner();
    }

    void wallpaperAttached(Object host, Runnable redraw) { attachedWallpapers.put(host, redraw); }

    void wallpaperDetached(Object host) {
        if (attachedWallpapers.remove(host) == null)
            throw new IllegalStateException("Wallpaper was not attached");
    }

    Runnable beginWallpaperHandoff(Object dream, Runnable ready) {
        if (attachedWallpapers.isEmpty() || !isOwner(dream) || !dreams.contains(dream)) return ready;
        // Hold the last dream frame until the wallpaper has actually submitted it.
        awaitingWallpaper = true;
        wallpaperReady = ready;
        // Redraw hidden wallpaper buffers without making them part of the dream's transition.
        ArrayList<Runnable> redraws = new ArrayList<>(attachedWallpapers.values());
        return () -> { for (Runnable redraw : redraws) redraw.run(); };
    }

    long frameStamp() { return lastFrameNs; }

    void setDisplaySize(int width, int height) {
        portraitDisplay = width < height;
    }

    float canyonPitch() {
        return portraitDisplay ? -canyonTiltY : canyonTiltY;
    }
    long presentationRevision() { return presentationRevision; }

    Runnable wallpaperPresented(Object host, long stamp) {
        if (!awaitingWallpaper || !attachedWallpapers.containsKey(host)) return null;
        // Battery Saver can replace a music frame while the wallpaper buffer is being submitted.
        if (stamp != presentationRevision) return attachedWallpapers.get(host);
        Runnable ready = wallpaperReady;
        endWallpaperHandoff();
        return ready;
    }

    void endWallpaperHandoff() {
        if (!awaitingWallpaper) return;
        awaitingWallpaper = false;
        wallpaperReady = null;
        timing.pause();
    }

    private void chooseOwner() {
        Object next = !dreams.isEmpty() ? dreams.get(0)
                : !fullscreenHosts.isEmpty() ? fullscreenHosts.get(0)
                : !wallpapers.isEmpty() ? wallpapers.get(0) : null;
        if (owner == next) return;
        owner = next;
        endWallpaperHandoff();
        // A handoff keeps the scene, but never catches up time spent hidden.
        timing.pause();
        phoneMotion.recenter();
        if (particles != null) particles.clearPadSensors();
    }

    boolean isOwner(Object host) { return owner == host; }

    int musicVariant(int mode) {
        if (sessionVariants != null) return sessionVariants[mode];
        return configured == null ? 0 : configured.musicVariant(mode);
    }

    void nextSessionVariant(int mode, int count) {
        if (sessionVariants == null) {
            sessionVariants = new int[musicWeights.length];
            if (configured != null) for (int i : WallpaperSettings.MUSIC_MODES)
                sessionVariants[i] = configured.musicVariant(i);
        }
        sessionVariants[mode] = (sessionVariants[mode] + 1) % count;
    }

    boolean canCycleVisualizer(Object host, Host role, int playingMode) {
        return isOwner(host) && !awaitingWallpaper && (role == Host.FULLSCREEN
                || (role == Host.WALLPAPER && playingMode != WallpaperSettings.MUSIC_OFF));
    }

    boolean tapVisualizer(Object host, int fingers) {
        if (!isOwner(host) || awaitingWallpaper || dreams.contains(host)) return false;
        if (visualizer == WallpaperSettings.MUSIC_GAIA && fingers == 1) {
            gaiaFlight.nextAngle();
            return true;
        }
        if (visualizer != WallpaperSettings.MUSIC_CANYON || canyonTerrain == null) return false;
        if (fingers == 1) return canyonTerrain.flight.nextPreset();
        return fingers == 2 && canyonTerrain.flight.changeGroup();
    }

    void setVisualizer(Object host, int mode) {
        if (!isOwner(host) || awaitingWallpaper) return;
        requestedVisualizer = mode;
        if (fadeProgress == 0 || fadeProgress == 1) startMusicFade();
    }

    private void startMusicFade() {
        if (visualizer == requestedVisualizer) return;
        visualizer = requestedVisualizer;
        if (musicWeights[visualizer] == 1) {
            fadeProgress = 1;
            return;
        }
        System.arraycopy(musicWeights, 0, fadeStart, 0, musicWeights.length);
        fadeProgress = 0;
    }

    float waveWeight() {
        return musicWeights[WallpaperSettings.MUSIC_OFF] + musicWeights[WallpaperSettings.MUSIC_WAVE];
    }

    private int visibleBandEffect() {
        for (int mode = WallpaperSettings.MUSIC_FILAMENTS; mode < musicWeights.length; mode++) {
            if (musicWeights[mode] > 0) return mode;
        }
        return WallpaperSettings.MUSIC_OFF;
    }

    int visibleSpectrumMode() {
        return musicWeights[WallpaperSettings.MUSIC_CANYON] > 0 ? WallpaperSettings.MUSIC_CANYON : visibleBandEffect();
    }

    boolean hasMusicVisualizer() {
        // Keep the outgoing music scene's output until its crossfade finishes.
        return visualizer != WallpaperSettings.MUSIC_OFF || musicWeights[WallpaperSettings.MUSIC_OFF] < 1f;
    }

    void pauseForBatterySaver() {
        timing.pause();
        visualizerDelta = 0;
        requestedVisualizer = WallpaperSettings.MUSIC_OFF;
        if (!hasMusicVisualizer()) return;
        presentationRevision++;
        visualizer = WallpaperSettings.MUSIC_OFF;
        fadeProgress = 1;
        java.util.Arrays.fill(musicWeights, 0);
        musicWeights[WallpaperSettings.MUSIC_OFF] = 1;
        if (wave != null && wave.musicBlend != 0) {
            wave.setMusicBlend(0);
            wave.advance(0);
        }
    }

    private void advanceMusicFade(float seconds) {
        if (fadeProgress == 1) return;
        fadeProgress = Math.min(1, fadeProgress + seconds * 2);
        float blend = fadeProgress * fadeProgress * (3 - 2 * fadeProgress);
        for (int i = 0; i < musicWeights.length; i++) {
            musicWeights[i] = fadeStart[i] * (1 - blend) + (i == visualizer ? blend : 0);
        }
        float waves = waveWeight();
        if (waves > 0) wave.setMusicBlend(musicWeights[WallpaperSettings.MUSIC_WAVE] / waves);
        if (fadeProgress == 1) startMusicFade();
    }

    void configure(WallpaperSettings settings) {
        if (configured == settings) return;
        configured = settings;
        canyonTiltGain = settings.phoneMotion ? settings.motionStrengthPercent / 100f : 0;
        if (canyonTiltGain == 0) canyonRotation = -1;
        if (particles.limit > 0 && settings.particleCount == 0) particles.resetEmitterHistory();
        particles.limit = settings.particleCount;
        particles.setNavigationEnabled(settings.navigationParticles && settings.particleCount > 0);
        phoneMotion.configure(settings.phoneMotion && settings.extraWaveMotion, settings.motionStrengthPercent / 100f);
        waveSpeed = settings.waveSpeedPercent / 100f;
        scrollStrength = settings.scrollStrengthPercent / 100f;
    }

    void setOffsets(Object host, float x, float y, float xStep, float yStep) {
        if (isOwner(host) && wallpapers.contains(host)) scroll.setOffsets(x, y, xStep, yStep);
    }

    void setPhoneMotion(Object host, float tiltX, float tiltY, float shake) {
        if (isOwner(host)) phoneMotion.setInput(tiltX, tiltY, shake);
    }

    void setCanyonGravity(Object host, int rotation, float x, float y, float z, long sampleNs,
            boolean accelerometer) {
        if (!prepareCanyonMotion(host, rotation, sampleNs)) return;
        if (accelerometer) canyonMotion.accelerometer(x, y, z, sampleNs, true, false);
        else canyonMotion.gravity(x, y, z, sampleNs);
    }

    void setCanyonRotationVector(Object host, int rotation, float x, float y, float z, float w, long sampleNs) {
        if (prepareCanyonMotion(host, rotation, sampleNs)) canyonMotion.rotationVector(x, y, z, w, sampleNs);
    }

    private boolean prepareCanyonMotion(Object host, int rotation, long sampleNs) {
        if (!isOwner(host) || awaitingWallpaper || visualizer != WallpaperSettings.MUSIC_CANYON
                || canyonTiltGain == 0) return false;
        if (rotation != canyonRotation) {
            canyonRotation = rotation;
            canyonMotion.calibrate(rotation, sampleNs);
        }
        return true;
    }

    void advance(Object host, long frameNs) {
        advance(host, frameNs, null, 0);
    }

    void advance(Object host, long frameNs, PadSamples samples, long sensorTimeNs) {
        advance(host, frameNs, samples, sensorTimeNs, null);
    }

    void advance(Object host, long frameNs, PadSamples samples, long sensorTimeNs, float[] spectrum) {
        advance(host, frameNs, samples, sensorTimeNs, spectrum, null);
    }

    void advance(Object host, long frameNs, PadSamples samples, long sensorTimeNs, float[] spectrum,
                 MusicSnapshots audioHistory) {
        if (!isOwner(host) || awaitingWallpaper || wave == null || frameNs <= lastFrameNs) return;
        long previous = lastFrameNs;
        lastFrameNs = frameNs;
        presentationRevision++;
        float elapsed = timing.deltaSeconds(frameNs);
        visualizerDelta = elapsed;
        if (!(elapsed > 0)) return;
        advanceMusicFade(elapsed);
        if (musicWeights[WallpaperSettings.MUSIC_CANYON] > 0) {
            canyonMotion.sample(sensorTimeNs, canyonTiltGain);
            canyonTiltX = -canyonMotion.tiltX();
            canyonTiltY = -canyonMotion.tiltY();
        } else if (canyonRotation != -1 || canyonTiltX != 0 || canyonTiltY != 0) {
            canyonMotion.stop();
            canyonRotation = -1;
            canyonTiltX = canyonTiltY = 0;
        }
        if (musicWeights[WallpaperSettings.MUSIC_GAIA] > 0) gaiaFlight.advance(elapsed);
        if (visibleBandEffect() != WallpaperSettings.MUSIC_OFF) {
            musicBands.advance(elapsed, spectrum);
            musicTime += elapsed;
            for (int mode = WallpaperSettings.MUSIC_ALIEN_CONTACT; mode < musicWeights.length; mode++) {
                if (musicWeights[mode] == 0) continue;
                if (audioHistory == null) advanceEffect(mode, elapsed);
                else advanceWithAudio(mode, elapsed, previous, frameNs, audioHistory);
            }
        }
        // Launcher swipes can finish while another visualizer covers the waves.
        scroll.advance(elapsed);
        int navigation = scroll.consumeNavigationDirection();
        if (waveWeight() == 0) return;
        phoneMotion.advance(elapsed);
        wave.setPhoneMotion(phoneMotion.waveX, phoneMotion.waveY, phoneMotion.waveShake);
        if (samples == null) particles.clearPadSensors();
        if (navigation != 4) particles.navigate(navigation);
        float sceneSeconds = elapsed * waveSpeed * scroll.speed(scrollStrength);
        float waveSeconds = sceneSeconds * phoneMotion.speed();
        if (particles.limit == 0) {
            wave.advance(waveSeconds);
            return;
        }
        // The emitter measures velocity between successive wave meshes, even on a 30 fps display.
        int steps = Math.max(1, Math.round(sceneSeconds * 60));
        float realStep = elapsed / steps;
        float strength = configured == null ? 0 : configured.motionStrengthPercent / 100f;
        for (int i = 1; i <= steps; i++) {
            wave.advance(waveSeconds / steps);
            long endNs = sensorTimeNs - Math.round((steps - i) * (double) realStep * 1_000_000_000);
            particles.advance(sceneSeconds / steps, samples, endNs, realStep, strength, i == steps);
        }
    }

    private void advanceWithAudio(int mode, float elapsed, long previous, long now, MusicSnapshots history) {
        // A handoff, hidden surface or slow frame must not replay notes from outside the simulated interval.
        long start = Math.max(previous, now - 100_000_000L);
        if (previousAudioFrame[mode] != previous || start != previous) consumedAudio[mode] = start;
        previousAudioFrame[mode] = now;
        double remaining = elapsed;
        while (remaining > 0) {
            double before = tickFraction(mode);
            float untilTick = (float)((1 - before) / 60);
            if (before + 60.0 * untilTick < 1) untilTick = Math.nextUp(untilTick);
            // Float seconds round a nominal 30 Hz frame a few nanoseconds short of two native ticks.
            float step = remaining + 1e-8 >= untilTick ? untilTick : (float)remaining;
            remaining = Math.max(0, remaining - step);
            long end = now - Math.round((now - start) * remaining / elapsed);
            musicBands.sampleInputs(history, consumedAudio[mode], end);
            advanceEffect(mode, step);
            // A 120 Hz intermediate draw advances interpolation only. Keep its samples until the tick consumes them.
            if (before + 60.0 * step - tickFraction(mode) > .5) consumedAudio[mode] = end;
        }
    }

    private double tickFraction(int mode) {
        return switch (mode) {
            case WallpaperSettings.MUSIC_CONSCIOUS_THOUGHT -> consciousFlock == null ? 0 : consciousFlock.tickFraction();
            case WallpaperSettings.MUSIC_ODYSSEY -> odysseyMotion == null ? 0 : odysseyMotion.fraction;
            case WallpaperSettings.MUSIC_MODULAR -> modularMotion == null ? 0 : modularMotion.tickFraction();
            case WallpaperSettings.MUSIC_ALLSEEING -> patternMotion == null ? 0 : patternMotion.allseeingFraction();
            case WallpaperSettings.MUSIC_ALIEN_CONTACT -> patternMotion == null ? 0 : patternMotion.alienFraction();
            case WallpaperSettings.MUSIC_FIBRE ->
                    fibreMotion == null || fibreMotion.variant != musicVariant(mode) ? 0 : fibreMotion.fraction;
            default -> 0;
        };
    }

    private void advanceEffect(int mode, float elapsed) {
        switch (mode) {
            case WallpaperSettings.MUSIC_CONSCIOUS_THOUGHT -> {
                if (consciousFlock == null) consciousFlock = new ConsciousFlock();
                consciousFlock.setVariant(musicVariant(mode));
                consciousFlock.advance(elapsed, musicBands);
            }
            case WallpaperSettings.MUSIC_ODYSSEY -> {
                if (odysseyMotion == null) odysseyMotion = new OdysseyMotion();
                odysseyMotion.setVariant(musicVariant(mode));
                odysseyMotion.advance(elapsed, musicBands);
            }
            case WallpaperSettings.MUSIC_MODULAR -> {
                if (modularMotion == null) modularMotion = new ModularMotion();
                modularMotion.advance(elapsed, musicBands);
            }
            case WallpaperSettings.MUSIC_ALLSEEING -> {
                if (patternMotion == null) patternMotion = new PatternMotion();
                patternMotion.advanceAllseeing(elapsed, musicBands);
            }
            case WallpaperSettings.MUSIC_ALIEN_CONTACT -> {
                if (patternMotion == null) patternMotion = new PatternMotion();
                patternMotion.advanceAlien(elapsed, musicBands);
            }
            case WallpaperSettings.MUSIC_FIBRE -> {
                if (fibreMotion == null) fibreMotion = new FibreMotion();
                fibreMotion.advance(elapsed, musicBands, musicVariant(mode));
            }
        }
    }
}
