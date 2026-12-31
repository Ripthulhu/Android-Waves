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
    private final PendingNavigation navigation = new PendingNavigation();
    final PhoneMotionResponse phoneMotion = new PhoneMotionResponse();
    private final ArrayList<Object> wallpapers = new ArrayList<>();
    private final ArrayList<Object> fullscreenHosts = new ArrayList<>();
    private final ArrayList<Object> dreams = new ArrayList<>();
    private final FrameTiming timing = new FrameTiming();
    private Object owner;
    private WallpaperSettings configured;
    private int[] sessionVariants, pendingVariants;
    private long lastFrameNs = Long.MIN_VALUE;
    private boolean introAllowed = true;
    private long presentationRevision;
    private double waveSpeed = 1;
    private float homeGain = 1, gainStart = 1, gainTarget = 1;
    private double gainProgress = 1;
    private boolean snapBrightness = true;
    private float scrollStrength;
    float windScaleX = 1;
    final float[] musicWeights = new float[WallpaperSettings.MUSIC_MODES.length];
    private final float[] fadeStart = new float[musicWeights.length];
    private float fadeProgress = 1;
    int visualizer = WallpaperSettings.MUSIC_OFF;
    private int requestedVisualizer = WallpaperSettings.MUSIC_OFF;
    final GaiaFlight gaiaFlight = new GaiaFlight();
    double musicTime;
    final MusicBands musicBands = new MusicBands();
    private long lastBandFrameNs = Long.MIN_VALUE;
    private final long[] previousAudioFrame = new long[musicWeights.length];
    private final long[] consumedAudio = new long[musicWeights.length];
    ConsciousFlock consciousFlock;
    final CanvasCheckpoint consciousCanvas = new CanvasCheckpoint();
    ModularMotion modularMotion;
    OdysseyMotion odysseyMotion;
    PatternMotion patternMotion;
    FibreMotion fibreMotion;
    float visualizerDelta;
    CanyonTerrain canyonTerrain;
    float canyonTiltX;
    private float canyonTiltY;
    private boolean portraitDisplay;
    private int consciousWidth = 1920, consciousHeight = 1080;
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

    Runnable deactivate(Object host) {
        boolean retarget = awaitingWallpaper && visibleWallpaper() == host;
        wallpapers.remove(host);
        fullscreenHosts.remove(host);
        dreams.remove(host);
        chooseOwner();
        return retarget && awaitingWallpaper ? requestWallpaperFrame() : null;
    }

    void wallpaperAttached(Object host, Runnable redraw) { attachedWallpapers.put(host, redraw); }

    Runnable wallpaperDetached(Object host) {
        boolean retarget = awaitingWallpaper && visibleWallpaper() == host;
        if (attachedWallpapers.remove(host) == null)
            throw new IllegalStateException("Wallpaper was not attached");
        if (!awaitingWallpaper) return null;
        if (attachedWallpapers.isEmpty()) return finishWallpaperHandoff();
        return retarget ? requestWallpaperFrame() : null;
    }

    Runnable beginWallpaperHandoff(Object dream, Runnable ready) {
        if (attachedWallpapers.isEmpty() || !isOwner(dream) || !dreams.contains(dream)) return ready;
        // Hold the last dream frame until the wallpaper has actually submitted it.
        awaitingWallpaper = true;
        wallpaperReady = ready;
        return requestWallpaperFrame();
    }

    private Object visibleWallpaper() {
        // Match the wallpaper that will inherit the scene when the dream leaves.
        for (Object host : wallpapers) if (attachedWallpapers.containsKey(host)) return host;
        return null;
    }

    private Runnable requestWallpaperFrame() {
        Object visible = visibleWallpaper();
        if (visible != null) return attachedWallpapers.get(visible);
        // Android can keep every wallpaper hidden until the dream finishes.
        ArrayList<Runnable> redraws = new ArrayList<>(attachedWallpapers.values());
        return () -> { for (Runnable redraw : redraws) redraw.run(); };
    }

    long frameStamp() { return lastFrameNs; }

    void startWallpaperIntro() {
        // A new surface or return from another app reuses this display's scene.
        if (!introAllowed || lastFrameNs != Long.MIN_VALUE || hasMusicVisualizer()) return;
        introAllowed = false;
        wave.intro.start();
        wave.updateIntro(0, 1);
        wave.advanceTicks(0);
        particles.startEmpty();
    }

    void setDisplaySize(int width, int height) {
        portraitDisplay = width < height;
    }

    void setConsciousCanvas(int width, int height) {
        consciousWidth = width;
        consciousHeight = height;
    }

    // The paint is premultiplied RGBA before lighting, glare and fractional brush previews.
    // Only completed pixels cross GL contexts. Both hosts access them under the scene lock.
    static final class CanvasCheckpoint {
        java.nio.ByteBuffer pixels;
        int width, height;
        float aspect;
        long tick = -1;
        ConsciousFlock flock;

        boolean canResume(ConsciousFlock current) {
            return pixels != null && flock == current && tick >= 0 && tick <= current.paintTick
                    && tick >= current.oldestStamp() - 1 && !current.clearedSince(tick);
        }
    }

    float canyonPitch() {
        return portraitDisplay ? -canyonTiltY : canyonTiltY;
    }

    // A separate controller stays upright even when the display is portrait.
    void setCanyonView(float right, float up) {
        canyonTiltX = right;
        canyonTiltY = portraitDisplay ? -up : up;
    }

    long presentationRevision() { return presentationRevision; }

    Runnable wallpaperPresented(Object host, long stamp) {
        if (!awaitingWallpaper || !attachedWallpapers.containsKey(host)) return null;
        Object visible = visibleWallpaper();
        if (visible != null && visible != host) return null;
        // Battery Saver can replace a music frame while the wallpaper buffer is being submitted.
        if (stamp != presentationRevision) return attachedWallpapers.get(host);
        return finishWallpaperHandoff();
    }

    private Runnable finishWallpaperHandoff() {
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
        if (next == null) pauseBrightness();
        endWallpaperHandoff();
        // A handoff keeps the scene, but never catches up time spent hidden.
        timing.pause();
        navigation.clear();
        phoneMotion.recenter();
        if (particles != null) particles.clearPadSensors();
    }

    boolean isOwner(Object host) { return owner == host; }

    void syncHomeProfile(Object host, BackgroundClock clock) {
        // A second surface can redraw between emitter ticks. Its own clock must
        // never rebase pending births on the owner's partially advanced sheet.
        // Standalone renderers have no host. Hidden startup can have no owner.
        if (host == null || owner == null || host == owner) particles.syncHomeProfile(clock);
    }

    int musicVariant(int mode) {
        if (sessionVariants != null) return sessionVariants[mode];
        return configured == null ? 0 : configured.musicVariant(mode);
    }

    void nextSessionVariant(int mode, int count) {
        queueSessionVariant(mode, count);
        applyQueuedVariants();
    }

    // A paused desktop may redraw on a new surface before the simulation can move.
    // Keep its palette and paint on the same variation until the next live frame.
    void queueSessionVariant(int mode, int count) {
        if (pendingVariants == null) {
            pendingVariants = new int[musicWeights.length];
            for (int i : WallpaperSettings.MUSIC_MODES) pendingVariants[i] = musicVariant(i);
        }
        pendingVariants[mode] = (pendingVariants[mode] + 1) % count;
    }

    private void applyQueuedVariants() {
        if (pendingVariants == null) return;
        sessionVariants = pendingVariants;
        pendingVariants = null;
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

    // A new selection or GL context invalidates the previously staged destination.
    // Finish a visible fade, but hold its source if the next fade hasn't drawn yet.
    void holdCurrentFade(Object host) {
        int target = visualizer;
        if (fadeProgress == 0) {
            for (int mode : WallpaperSettings.MUSIC_MODES) {
                if (musicWeights[mode] == 1) { target = mode; break; }
            }
        }
        setVisualizer(host, target);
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
        introAllowed = false;
        if (wave != null && wave.intro.active()) {
            wave.updateIntro(0, 0);
            wave.advanceTicks(0);
            presentationRevision++;
        }
        pauseBrightness();
        navigation.clear();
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

    private void pauseBrightness() {
        homeGain = gainTarget;
        gainProgress = 1;
        snapBrightness = true;
    }

    // Both surfaces share a single Home fade. A still redraw with a new setting
    // and a settled music visualizer use the requested brightness immediately.
    float waveBrightness(float requested, float music) {
        if (requested != gainTarget || music == 1) return requested;
        return homeGain + (requested - homeGain) * music;
    }

    void configure(WallpaperSettings settings) {
        if (configured == settings) return;
        configured = settings;
        float requested = settings.brightnessPercent / 100f;
        if (requested != gainTarget) {
            gainStart = homeGain;
            gainTarget = requested;
            if (snapBrightness || settings.brightnessDrag) {
                homeGain = requested;
                gainProgress = 1;
            } else gainProgress = 0;
        }
        canyonTiltGain = settings.phoneMotion ? settings.motionStrengthPercent / 100f : 0;
        if (canyonTiltGain == 0) canyonRotation = -1;
        if (particles.limit > 0 && settings.particleCount == 0) particles.resetEmitterHistory();
        particles.limit = settings.particleCount;
        particles.setNavigationEnabled(settings.navigationParticles && settings.particleCount > 0);
        if (!settings.navigationParticles || settings.particleCount == 0) navigation.clear();
        phoneMotion.configure(settings.phoneMotion && settings.extraWaveMotion, settings.motionStrengthPercent / 100f);
        waveSpeed = settings.waveSpeedPercent / 100d;
        scrollStrength = settings.scrollStrengthPercent / 100f;
    }

    // Keep callbacks in order until the rendering thread can apply the page
    // hysteresis. 32 entries cover the 100 ms frame cap even at 240 Hz.
    static final class LauncherOffsets {
        private static final int SIZE = 32;
        private final long[] times = new long[SIZE];
        private final float[] xs = new float[SIZE], ys = new float[SIZE];
        private final float[] xSteps = new float[SIZE], ySteps = new float[SIZE];
        private int head, count;

        boolean hasOffsets() { return count != 0; }

        void add(long timeNs, float x, float y, float xStep, float yStep) {
            int i = (head + count) % SIZE;
            times[i] = timeNs;
            xs[i] = x;
            ys[i] = y;
            xSteps[i] = xStep;
            ySteps[i] = yStep;
            if (count == SIZE) head = (head + 1) % SIZE;
            else count++;
        }

        void apply(WaveScene scene, Object host, long frameNs) {
            while (count > 0 && (frameNs == 0 || times[head] <= frameNs)) {
                scene.setOffsets(host, xs[head], ys[head], xSteps[head], ySteps[head], times[head]);
                // Retain the current page for a surface replacement or a frozen redraw.
                if (count == 1) break;
                head = (head + 1) % SIZE;
                count--;
            }
        }
    }

    // A subframe may accept a launcher change without running a worker tick.
    // Consume at most one accepted direction per tick, including after a dropped frame.
    private static final class PendingNavigation implements ParticleSimulation.NavigationQueue {
        private static final int SIZE = 32;
        private final long[] times = new long[SIZE];
        private final int[] directions = new int[SIZE];
        private int head, count;

        void clear() { count = 0; }

        void discardBefore(long startNs) {
            while (count > 0 && times[head] < startNs) poll(startNs);
        }

        void add(long timeNs, int direction) {
            int i = (head + count) % SIZE;
            times[i] = timeNs;
            directions[i] = direction;
            if (count == SIZE) head = (head + 1) % SIZE;
            else count++;
        }

        @Override public int poll(long tickNs) {
            if (count == 0 || times[head] > tickNs) return 4;
            int direction = directions[head];
            head = (head + 1) % SIZE;
            count--;
            return direction;
        }
    }

    void setOffsets(Object host, float x, float y, float xStep, float yStep) {
        setOffsets(host, x, y, xStep, yStep, lastFrameNs);
    }

    void setOffsets(Object host, float x, float y, float xStep, float yStep, long timeNs) {
        if (!isOwner(host) || !wallpapers.contains(host)) return;
        scroll.setOffsets(x, y, xStep, yStep);
        int direction = scroll.consumeNavigationDirection();
        if (direction != 4 && waveWeight() > 0 && configured != null
                && configured.navigationParticles && particles.limit > 0)
            navigation.add(timeNs, direction);
    }

    void startPhoneMotion(Object host, PhoneMotion sensor, int rotation, long nowNs) {
        sensor.start(rotation, nowNs);
        // A new zero after rotation or a visualizer switch must not look like a tilt.
        if (isOwner(host)) phoneMotion.recenter();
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
        snapBrightness = false;
        if (!(elapsed > 0)) {
            // The first page after a pause or handoff establishes a baseline.
            navigation.clear();
            return;
        }
        applyQueuedVariants();
        if (gainProgress < 1) {
            gainProgress = Math.min(1, gainProgress + elapsed);
            float t = (float) gainProgress;
            homeGain = t == 1 ? gainTarget : gainStart + (gainTarget - gainStart) * (t * t * (3 - 2 * t));
        }
        advanceMusicFade(elapsed);
        wave.updateIntro(elapsed * 60., musicWeights[WallpaperSettings.MUSIC_OFF]);
        if (musicWeights[WallpaperSettings.MUSIC_CANYON] > 0) {
            if (canyonTerrain == null) canyonTerrain = new CanyonTerrain();
            canyonTerrain.setCapture(audioHistory, previous);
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
            // Release old Filaments peaks across inactive scenes without running
            // any detectors or animation while those scenes are hidden.
            if (lastBandFrameNs != Long.MIN_VALUE && lastBandFrameNs < previous)
                musicBands.advance((previous - lastBandFrameNs) * 1e-9f, null);
            lastBandFrameNs = frameNs;
            if (audioHistory != null && musicWeights[WallpaperSettings.MUSIC_FILAMENTS] > 0)
                musicBands.advanceFilaments(audioHistory, previous, frameNs);
            else musicBands.advance(elapsed, spectrum);
            musicTime += elapsed;
            for (int mode = WallpaperSettings.MUSIC_ALIEN_CONTACT; mode < musicWeights.length; mode++) {
                if (musicWeights[mode] == 0) continue;
                if (audioHistory == null) advanceEffect(mode, elapsed);
                else advanceWithAudio(mode, previous, frameNs, audioHistory);
            }
        }
        // Launcher swipes can finish while another visualizer covers the waves.
        scroll.advance(elapsed);
        if (waveWeight() == 0) {
            navigation.clear();
            return;
        }
        phoneMotion.advance(elapsed);
        wave.setPhoneMotion(phoneMotion.waveX, phoneMotion.waveY, phoneMotion.waveShake);
        if (samples == null) particles.clearPadSensors();
        // Keep the frame timestamp precision through the speed adjustment and
        // apply FrameTiming's 100 ms cap before splitting the emitter ticks.
        long elapsedNs = Math.min(frameNs - previous, 100_000_000L);
        if (previous < frameNs - elapsedNs) navigation.discardBefore(frameNs - elapsedNs);
        double sceneTicks = elapsedNs * 60e-9 * waveSpeed * scroll.speed(scrollStrength);
        if (particles.limit == 0) {
            wave.advanceTicks(sceneTicks * phoneMotion.speed());
            return;
        }
        if (configured != null && configured.navigationParticles) {
            float pan = scroll.pan(windScaleX, configured.panEnabled, configured.panDistancePercent / 100f);
            particles.setWindViewport(windScaleX, pan);
        }
        float phoneStrength = configured == null ? 0 : configured.motionStrengthPercent / 100f;
        float strength = samples == null ? 0 : samples.workerStrength(phoneStrength);
        particles.advanceWithWave(sceneTicks, phoneMotion.speed(), samples, sensorTimeNs, elapsedNs, strength,
                frameNs, navigation);
    }

    private void advanceWithAudio(int mode, long previous, long now, MusicSnapshots history) {
        // A handoff, hidden surface or slow frame must not replay notes from outside the simulated interval.
        long start = Math.max(previous, now - 100_000_000L);
        if (previousAudioFrame[mode] != previous || start != previous) consumedAudio[mode] = start;
        previousAudioFrame[mode] = now;
        // Keep the frame timestamps precise through the split. Rounding each piece to float
        // could move a packet on the 50 ms boundary into a different tick at 144 Hz.
        double remaining = (now - start) * 1e-9;
        while (remaining > 0) {
            double before = tickFraction(mode);
            double untilTick = (1 - before) / 60;
            if (before + 60.0 * untilTick < 1) untilTick = Math.nextUp(untilTick);
            double step = remaining + 1e-9 >= untilTick ? untilTick : remaining;
            remaining -= step;
            if (remaining < 1e-9) remaining = 0;
            long end = now - Math.round(remaining * 1e9);
            musicBands.sampleInputs(history, consumedAudio[mode], end);
            advanceEffect(mode, step);
            // Intermediate draws keep their samples until a simulation tick consumes them.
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
            case WallpaperSettings.MUSIC_FIBRE -> fibreMotion == null ? 0 : fibreMotion.fraction;
            default -> 0;
        };
    }

    private void advanceEffect(int mode, double elapsed) {
        switch (mode) {
            case WallpaperSettings.MUSIC_CONSCIOUS_THOUGHT -> {
                if (consciousFlock == null) consciousFlock = new ConsciousFlock();
                consciousFlock.setVariant(musicVariant(mode));
                consciousFlock.setCanvasSize(consciousWidth, consciousHeight);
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
