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
    private long lastFrameNs = Long.MIN_VALUE;
    private float waveSpeed = 1, scrollStrength;
    final float[] musicWeights = new float[WallpaperSettings.MUSIC_MODES.length];
    private final float[] fadeStart = new float[musicWeights.length];
    private float fadeProgress = 1;
    int visualizer = WallpaperSettings.MUSIC_OFF;
    double gaiaTime;
    final GaiaFlight gaiaFlight = new GaiaFlight();
    double musicTime;
    final MusicBands musicBands = new MusicBands();
    ConsciousFlock consciousFlock;
    ModularMotion modularMotion;
    OdysseyMotion odysseyMotion;
    float visualizerDelta;
    CanyonTerrain canyonTerrain;
    float canyonTiltX, canyonTiltY;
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

    Runnable wallpaperPresented(Object host, long stamp) {
        if (!awaitingWallpaper || stamp != lastFrameNs || !attachedWallpapers.containsKey(host)) return null;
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

    boolean tapCanyon(Object host, boolean changeGroup) {
        if (!isOwner(host) || dreams.contains(host) || visualizer != WallpaperSettings.MUSIC_CANYON
                || canyonTerrain == null) return false;
        return changeGroup ? canyonTerrain.flight.changeGroup() : canyonTerrain.flight.nextPreset();
    }

    void setVisualizer(Object host, int mode) {
        if (!isOwner(host) || awaitingWallpaper || mode == visualizer) return;
        System.arraycopy(musicWeights, 0, fadeStart, 0, musicWeights.length);
        fadeProgress = 0;
        visualizer = mode;
    }

    float waveWeight() {
        return musicWeights[WallpaperSettings.MUSIC_OFF] + musicWeights[WallpaperSettings.MUSIC_WAVE];
    }

    boolean hasBandEffect() {
        for (int mode = WallpaperSettings.MUSIC_FILAMENTS; mode < musicWeights.length; mode++) {
            if (musicWeights[mode] > 0) return true;
        }
        return false;
    }

    boolean hasMusicVisualizer() {
        // Keep the outgoing music scene's output until its crossfade finishes.
        return visualizer != WallpaperSettings.MUSIC_OFF || musicWeights[WallpaperSettings.MUSIC_OFF] < 1f;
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
        if (!isOwner(host) || awaitingWallpaper || wave == null || frameNs <= lastFrameNs) return;
        lastFrameNs = frameNs;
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
        if (musicWeights[WallpaperSettings.MUSIC_GAIA] > 0) {
            gaiaFlight.advance(elapsed);
            gaiaTime += elapsed;
            if (gaiaTime >= 9600) gaiaTime -= 9600;
        }
        if (hasBandEffect()) {
            musicBands.advance(elapsed, spectrum);
            musicTime += elapsed;
            if (musicWeights[WallpaperSettings.MUSIC_CONSCIOUS_THOUGHT] > 0) {
                if (consciousFlock == null) consciousFlock = new ConsciousFlock();
                consciousFlock.advance(elapsed, musicBands);
            }
            if (musicWeights[WallpaperSettings.MUSIC_ODYSSEY] > 0) {
                if (odysseyMotion == null) odysseyMotion = new OdysseyMotion();
                odysseyMotion.advance(elapsed, musicBands);
            }
            if (musicWeights[WallpaperSettings.MUSIC_MODULAR] > 0) {
                if (modularMotion == null) modularMotion = new ModularMotion();
                modularMotion.advance(elapsed, musicBands);
            }
        }
        if (waveWeight() == 0) return;
        phoneMotion.advance(elapsed);
        wave.setPhoneMotion(phoneMotion.waveX, phoneMotion.waveY, phoneMotion.waveShake);
        if (samples == null) particles.clearPadSensors();
        scroll.advance(elapsed);
        int navigation = scroll.consumeNavigationDirection();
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
}
