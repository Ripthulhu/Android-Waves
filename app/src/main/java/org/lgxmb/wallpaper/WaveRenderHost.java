// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.Point;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.display.DisplayManager;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES30;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.Choreographer;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceHolder;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Surface owner for the shared renderer. Lifecycle calls arrive on the main thread. */
final class WaveRenderHost implements SurfaceHolder.Callback2 {
    private static final String TAG = "XMBWallpaper";
    private static final int EGL_GL_COLORSPACE_KHR = 0x309D;
    private static final int EGL_GL_COLORSPACE_BT2020_PQ_EXT = 0x3340;
    private static final int EGL_GL_COLORSPACE_DISPLAY_P3_PASSTHROUGH_EXT = 0x3490;
    private static EGLDisplay sharedDisplay = EGL14.EGL_NO_DISPLAY;
    private static int displayUsers;
    private final Context ownerContext;
    private final WaveScene scene;
    private final DisplayScene sharedScene;
    private final WaveScene.Host role;

    private int[] resolveSystemColours() {
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                // Read the service's refreshed resources, not an Activity theme wrapper.
                Resources resources = ownerContext.getResources();
                return new int[] {
                        resources.getColor(android.R.color.system_accent1_500, null) | 0xff000000,
                        resources.getColor(android.R.color.system_accent2_500, null) | 0xff000000,
                        resources.getColor(android.R.color.system_accent3_500, null) | 0xff000000
                };
            } catch (Resources.NotFoundException unavailable) {
                Log.w(TAG, "System palette unavailable; using the blue theme", unavailable);
            }
        }
        // Match the app's blue theme on Android versions without a system palette.
        return new int[] {SystemPalette.FALLBACK_PRIMARY, SystemPalette.FALLBACK_SECONDARY,
                SystemPalette.FALLBACK_TERTIARY};
    }

    // Wallpaper, preview and dream surfaces share the EGL display until the last one closes.
    private static synchronized EGLDisplay acquireDisplay() {
        if (displayUsers == 0) {
            EGLDisplay candidate = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] version = new int[2];
            if (candidate == EGL14.EGL_NO_DISPLAY
                    || !EGL14.eglInitialize(candidate, version, 0, version, 1))
                throw new IllegalStateException("EGL display initialization failed");
            sharedDisplay = candidate;
        }
        displayUsers++;
        return sharedDisplay;
    }

    private static synchronized void releaseDisplay() {
        if (--displayUsers == 0) {
            EGL14.eglTerminate(sharedDisplay);
            sharedDisplay = EGL14.EGL_NO_DISPLAY;
        }
    }

    private final HandlerThread thread = new HandlerThread("XMB renderer", Process.THREAD_PRIORITY_DISPLAY);
    private final Handler handler;
    private final FrameTiming timing = new FrameTiming();
    private final Choreographer.FrameCallback frame = this::onFrame;
    private final Runnable applySettings = this::updateSettings;
    private final SharedPreferences preferences;
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener;
    private final DisplayManager displayManager;
    private final Point displaySize = new Point();
    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) {}
        @Override public void onDisplayRemoved(int id) {
            if (sharedScene != null && id == sharedScene.displayId) sharedScene.disconnected();
        }
        @Override public void onDisplayChanged(int id) {
            if (screen != null && id == screen.getDisplayId()) {
                updateDisplay();
                if (motionInput != MotionInput.OFF && screen.getRotation() != motionRotation) {
                    motionRotation = screen.getRotation();
                    if (motionInput == MotionInput.WAVE) startMotionSamples();
                }
            }
        }
    };
    private final SensorManager sensorManager;
    private final MusicPlayback playback;
    private final GaiaTracks gaiaTracks;
    private final BatterySaver batterySaver;
    private boolean powerSaving;
    private final CanyonAudio canyonAudio;
    private final MicrophoneAudio microphone;
    private final Handler mainHandler;
    private volatile int roomVisualizer;
    private volatile ControllerInput controller;
    private volatile int controllerSession;
    private volatile boolean regularWaves;
    private final ControllerMotion controllerMotion = new ControllerMotion();
    private final ControllerSensors controllerSensors;
    private PadSamples controllerSamples;
    private boolean controllerWind;
    private final float[] spectrum = new float[MusicBands.SNAPSHOT_SIZE];
    private boolean canyonPreview;
    private final PhoneMotion phoneMotion = new PhoneMotion();
    private final PadSamples padSamples = new PadSamples();
    private boolean samplingPad;
    private enum MotionInput { OFF, WAVE, CANYON }
    private MotionInput motionInput = MotionInput.OFF;
    private int motionRotation;
    // Sensor service calls can take a full frame on wake. Serialize starts and
    // stops off the render looper, but keep delivery on it with the scene.
    static final ThreadPoolExecutor SENSOR_WORKER = new ThreadPoolExecutor(
            0, 1, 5, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> new Thread(r, "Waves sensors"));
    private volatile MotionListener motionListener;
    private final class MotionListener implements SensorEventListener {
        private volatile int poseSensorType;

        void start(MotionInput mode, boolean extraMotion, boolean gyro) {
            if (mode == MotionInput.CANYON || extraMotion) {
                if (register(Sensor.TYPE_GAME_ROTATION_VECTOR, 20_000)) poseSensorType = Sensor.TYPE_GAME_ROTATION_VECTOR;
                else if (register(Sensor.TYPE_ROTATION_VECTOR, 20_000)) poseSensorType = Sensor.TYPE_ROTATION_VECTOR;
            }
            if (mode == MotionInput.CANYON) {
                if (poseSensorType == 0) {
                    if (register(Sensor.TYPE_GRAVITY, 20_000)) poseSensorType = Sensor.TYPE_GRAVITY;
                    else if (register(Sensor.TYPE_ACCELEROMETER, 20_000)) poseSensorType = Sensor.TYPE_ACCELEROMETER;
                }
            } else {
                register(Sensor.TYPE_ACCELEROMETER, 10_000);
                if (gyro) register(Sensor.TYPE_GYROSCOPE, 10_000);
            }
        }

        private boolean register(int type, int periodUs) {
            if (this != motionListener || destroyed || !visible || !surfaceAvailable) return false;
            try {
                Sensor sensor = sensorManager.getDefaultSensor(type);
                return sensor != null && sensorManager.registerListener(this, sensor, periodUs, handler);
            } catch (RuntimeException unavailable) {
                Log.w(TAG, "Motion sensor unavailable: " + type, unavailable);
                return false;
            }
        }

        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
        @Override public void onSensorChanged(SensorEvent event) {
            if (this != motionListener || !visible || activeVisibility != visibilityGeneration
                    || !surfaceAvailable || destroyed || failed || event.values.length < 3) return;
            float[] values = event.values;
            int type = event.sensor.getType();
            if (motionInput == MotionInput.CANYON) {
                if (type == poseSensorType) synchronized (scene) {
                    if (isRotationSensor(type)) {
                        if (values.length >= 4)
                            scene.setCanyonRotationVector(WaveRenderHost.this, motionRotation,
                                    values[0], values[1], values[2], values[3], event.timestamp);
                    } else {
                        scene.setCanyonGravity(WaveRenderHost.this, motionRotation, values[0], values[1], values[2],
                                event.timestamp, type == Sensor.TYPE_ACCELEROMETER);
                    }
                }
            } else if (type == poseSensorType && values.length >= 4) {
                phoneMotion.rotationVector(values[0], values[1], values[2], values[3], event.timestamp);
            } else if (type == Sensor.TYPE_ACCELEROMETER) {
                if (samplingPad) padSamples.acceleration(values[0], values[1], values[2], event.timestamp);
                if (settings.extraWaveMotion)
                    phoneMotion.accelerometer(values[0], values[1], values[2], event.timestamp, poseSensorType == 0, true);
            } else if (type == Sensor.TYPE_GYROSCOPE && samplingPad) {
                padSamples.gyro(values[2], event.timestamp);
            }
        }
    }
    private Choreographer choreographer;
    private final Display screen;
    private volatile WallpaperSettings requestedSettings;
    private WallpaperSettings settings;
    private int[] systemColours;
    private boolean systemColoursChanged;
    private volatile boolean visible, surfaceAvailable, destroyed;
    private volatile int visibilityGeneration;
    private int activeVisibility;
    private volatile int surfaceGeneration;
    private final WaveScene.LauncherOffsets offsets = new WaveScene.LauncherOffsets();
    private Surface surface;
    private boolean wallpaperAttached;
    private int width, height;
    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private EGLSurface eglSurface = EGL14.EGL_NO_SURFACE;
    private EGLConfig windowConfig;
    private WaveRenderer renderer;
    private final boolean[] disabledVisualizers = new boolean[WallpaperSettings.MUSIC_MODES.length];
    private boolean displayHdr, displayP3, hdrFailed, p3Failed, p3NeedsEightBit, tenBitWindow;
    private WaveRenderer.Output output;
    private boolean failed, retriedContext, sizeChanged, settingsChanged = true;
    private boolean framePosted;
    // Keep the displayed gains and fade clock through surface and EGL replacements.
    private final ScreensaverFade screensaverFade = new ScreensaverFade();
    private boolean screensaver, screensaverChanged = true;
    private Runnable screensaverRendered;

    WaveRenderHost(Context ownerContext, Display screen, WaveScene.Host role) {
        this(ownerContext, screen, role, null);
    }

    static WaveRenderHost forRoomMicrophone(RoomVisualizerActivity activity, Display screen, Runnable onFailure) {
        WaveRenderHost room = new WaveRenderHost(activity, screen, WaveScene.Host.FULLSCREEN,
                java.util.Objects.requireNonNull(onFailure));
        if (activity.getIntent().getBooleanExtra(RoomVisualizerActivity.FROM_CANYON_BROWSER, false))
            room.roomVisualizer = WallpaperSettings.MUSIC_CANYON;
        return room;
    }

    private WaveRenderHost(Context ownerContext, Display screen, WaveScene.Host role, Runnable onMicFailure) {
        this.ownerContext = ownerContext;
        this.screen = screen;
        this.role = role;
        // Room audio and its animation state belong exclusively to this foreground session.
        sharedScene = role == WaveScene.Host.PREVIEW || onMicFailure != null
                ? null : DisplayScene.acquire(screen.getDisplayId());
        scene = sharedScene == null ? new WaveScene() : sharedScene.scene;
        gaiaTracks = new GaiaTracks(() -> {
            synchronized (scene) {
                if (canRender() && scene.isOwner(this) && scene.visualizer == WallpaperSettings.MUSIC_GAIA)
                    scene.gaiaFlight.onTrackChanged();
            }
        });
        preferences = WallpaperSettings.preferences(ownerContext);
        requestedSettings = WallpaperSettings.read(preferences);
        settings = requestedSettings;
        displayManager = ownerContext.getSystemService(DisplayManager.class);
        sensorManager = ownerContext.getSystemService(SensorManager.class);
        thread.start();
        handler = new Handler(thread.getLooper());
        controllerSensors = new ControllerSensors(handler, SENSOR_WORKER);
        mainHandler = new Handler(ownerContext.getMainLooper());
        if (onMicFailure != null) {
            microphone = new MicrophoneAudio(ownerContext, mainHandler, () -> {
                if (visible && surfaceAvailable && !destroyed) onMicFailure.run();
            });
            roomVisualizer = WallpaperSettings.usesSpectrum(settings.musicVisualizer)
                    ? settings.musicVisualizer : WallpaperSettings.MUSIC_CANYON;
            canyonAudio = null;
            playback = null;
        } else {
            microphone = null;
            canyonAudio = new CanyonAudio(ownerContext);
            playback = new MusicPlayback(ownerContext, handler, canyonAudio::playbackChanged);
        }
        batterySaver = new BatterySaver(ownerContext, () -> handler.post(this::updateBatterySaver));
        batterySaver.start();
        powerSaving = batterySaver.isOn();
        preferenceListener = (prefs, key) -> {
            if (destroyed) return;
            requestedSettings = WallpaperSettings.read(prefs);
            handler.removeCallbacks(applySettings);
            handler.post(applySettings);
        };
        preferences.registerOnSharedPreferenceChangeListener(preferenceListener);
        requestedSettings = WallpaperSettings.read(preferences);
        displayManager.registerDisplayListener(displayListener, handler);
        int[] colours = resolveSystemColours();
        handler.post(() -> {
            choreographer = Choreographer.getInstance();
            updateSystemColours(colours);
            updateDisplay();
            updateSettings();
        });
    }

    void configurationChanged() {
        if (!destroyed) refreshSystemColours(resolveSystemColours());
    }

    void previewCanyon(boolean enabled) {
        handler.post(() -> canyonPreview = enabled);
    }

    int visualizerForGestures() {
        if (regularWaves) return WallpaperSettings.MUSIC_OFF;
        return microphone == null ? WallpaperSettings.read(preferences).musicVisualizer : roomVisualizer;
    }

    void openFromHome(boolean shortcut, Runnable onModeChanged) {
        if (microphone != null) return;
        handler.post(() -> {
            synchronized (scene) {
                // Continue a quiet Home scene without changing the saved music visualizer.
                regularWaves = shortcut && scene.frameStamp() != Long.MIN_VALUE
                        && scene.visualizer == WallpaperSettings.MUSIC_OFF;
            }
            mainHandler.post(onModeChanged);
        });
    }

    void setController(ControllerInput active) {
        controllerSession++;
        controller = active;
        if (active == null) handler.post(this::stopController);
    }

    private void stopController() {
        controllerSensors.stop();
        controllerMotion.reset();
        if (controllerSamples == null && !controllerWind) return;
        synchronized (scene) {
            if (scene.isOwner(this) && scene.particles != null) {
                if (controllerSamples != null) scene.particles.clearPadSensors();
                if (controllerWind) scene.particles.setNavigationEnabled(
                        settings.navigationParticles && settings.particleCount > 0);
            }
        }
        controllerSamples = null;
        controllerWind = false;
    }

    void onTap(int fingers) { onTap(fingers, null); }

    void onTap(int fingers, Runnable onModeChanged) {
        dispatchAction(fingers, onModeChanged, null);
    }

    void onControllerAction(ControllerInput.Action command, Runnable onModeChanged) {
        int fingers = switch (command) {
            case NEXT_SCENE, PREVIOUS_SCENE -> 3;
            case UP, DOWN -> 2;
            default -> 1;
        };
        dispatchAction(fingers, onModeChanged, command);
    }

    private void dispatchAction(int fingers, Runnable onModeChanged, ControllerInput.Action command) {
        int session = controllerSession;
        handler.post(() -> {
            synchronized (scene) {
                if (powerSaving || !canRender()) return;
                if (command != null && (controller == null || session != controllerSession || !scene.isOwner(this))) return;
                int mode = scene.visualizer;
                if (fingers == 3) {
                    int current = visualizerForGestures();
                    // A failed renderer falls back to Waves while its music can still be playing.
                    int playing = microphone == null ? playback.mode(current, mode, settings.shizukuAudio) : current;
                    if (!scene.canCycleVisualizer(this, role, playing)) return;
                    int direction = command == ControllerInput.Action.PREVIOUS_SCENE ? -1 : 1;
                    int next = WallpaperSettings.stepVisualizer(current, disabledVisualizers, microphone != null,
                            direction, command != null && microphone == null);
                    if (next == current) return;
                    regularWaves = next == WallpaperSettings.MUSIC_OFF;
                    if (microphone != null) roomVisualizer = next;
                    else if (!regularWaves) preferences.edit().putInt(WallpaperSettings.MUSIC_VISUALIZER, next).apply();
                    if (onModeChanged != null) mainHandler.post(onModeChanged);
                    return;
                }
                // Fullscreen actions follow the selected family even while its incoming fade is queued.
                if (role == WaveScene.Host.FULLSCREEN) mode = visualizerForGestures();
                if (command != null && command.wind >= 0) {
                    if (mode != scene.visualizer || !scene.canCycleVisualizer(this, role, mode)) return;
                    if (mode <= WallpaperSettings.MUSIC_WAVE && scene.particles != null && scene.particles.limit > 0) {
                        controllerWind = true;
                        scene.particles.setNavigationEnabled(true);
                        scene.particles.setWindViewport(scene.windScaleX, 0);
                        scene.particles.navigate(command.wind);
                    }
                    if (mode != WallpaperSettings.MUSIC_CANYON) return;
                    if (command == ControllerInput.Action.LEFT) {
                        if (scene.canyonTerrain != null) scene.canyonTerrain.flight.previousPreset();
                        return;
                    }
                }
                int variants = fingers == 1 ? WallpaperSettings.variantCount(mode) : 0;
                if (variants > 0) {
                    if (!scene.canCycleVisualizer(this, role, mode)) return;
                    if (microphone != null) {
                        scene.nextSessionVariant(mode, variants);
                    } else {
                        int current = WallpaperSettings.read(preferences).musicVariant(mode);
                        preferences.edit().putInt(WallpaperSettings.variantKey(mode), (current + 1) % variants).apply();
                    }
                } else if (mode == scene.visualizer && scene.tapVisualizer(this, fingers)) {
                    Log.d(TAG, mode == WallpaperSettings.MUSIC_GAIA ? "Gaia camera advanced by tap"
                            : fingers == 2 ? "Canyon group changed by tap" : "Canyon preset advanced by tap");
                }
            }
        });
    }

    void setScreensaver(boolean active) {
        setScreensaver(active, null);
    }

    void wakeScreensaver(Runnable onReady) {
        setScreensaver(false, () -> {
            Log.d(TAG, "Dream exit fade submitted");
            Runnable handoff;
            synchronized (scene) { handoff = scene.beginWallpaperHandoff(this, onReady); }
            handoff.run();
        });
    }

    void endScreensaverHandoff() {
        handler.post(() -> {
            screensaverRendered = null;
            synchronized (scene) {
                if (scene.isOwner(this)) scene.endWallpaperHandoff();
            }
        });
    }

    /** Completion runs on the render thread after the fade's final frame is submitted. */
    void setScreensaver(boolean active, Runnable onRendered) {
        if (destroyed) return;
        handler.post(() -> {
            if (destroyed) return;
            screensaver = active;
            screensaverChanged = true;
            screensaverRendered = onRendered;
            scheduleFrame();
        });
    }

    void setOffsets(float x, float y, float xStep, float yStep) {
        // WallpaperService supplies no event time. Capture receipt on the same
        // uptime clock as Choreographer, independent of the sensor clock.
        long timeNs = System.nanoTime();
        synchronized (offsets) {
            if (!offsets.hasOffsets()) {
                // The launcher's initial page can arrive after the single frozen frame.
                handler.post(() -> { if (powerSaving) scheduleFrame(); });
            }
            offsets.add(timeNs, x, y, xStep, yStep);
        }
    }

    void setVisible(boolean nowVisible) {
        if (destroyed || visible == nowVisible) return;
        Log.d(TAG, role + " visible=" + nowVisible);
        int generation = ++visibilityGeneration;
        visible = nowVisible;
        if (!nowVisible) stopMicrophone();
        handler.post(() -> {
            // A quick app switch can queue both edges during a swap. Always pause the
            // old clock, but only the latest show may restart playback and motion.
            if (!nowVisible) {
                stopFrames(!destroyed && !powerSaving);
                if (!visible) updateSurfaceFrameRate();
                return;
            }
            if (destroyed || generation != visibilityGeneration) return;
            activeVisibility = generation;
            updateSystemColours(resolveSystemColours());
            updateBatterySaver();
            updateSurfaceFrameRate();
            scheduleFrame();
        });
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {
        surfaceCreated(holder.getSurface());
    }

    void surfaceCreated(Surface created) {
        if (destroyed) return;
        surfaceGeneration++;
        surfaceAvailable = true;
        handler.post(() -> {
            stopFrames();
            releaseEgl();
            surface = created;
            failed = retriedContext = hdrFailed = p3Failed = p3NeedsEightBit = false;
            Arrays.fill(disabledVisualizers, false);
            updateSurfaceFrameRate();
        });
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {
        surfaceChanged(w, h);
    }

    void surfaceChanged(int w, int h) {
        if (destroyed) return;
        handler.post(() -> {
            width = w;
            height = h;
            sizeChanged = true;
            setWallpaperAttached(surface != null && w > 0 && h > 0);
            scheduleFrame();
        });
    }

    // A wallpaper engine can outlive its surface. Only a sized surface can submit a handoff frame.
    private void setWallpaperAttached(boolean attached) {
        if (role != WaveScene.Host.WALLPAPER || wallpaperAttached == attached) return;
        wallpaperAttached = attached;
        Runnable handoff;
        synchronized (scene) {
            if (attached) {
                scene.wallpaperAttached(this, () -> handler.post(() -> {
                    if (canDrawSurface()) drawFrame(0, false);
                }));
                return;
            }
            handoff = scene.wallpaperDetached(this);
        }
        if (handoff != null) handoff.run();
    }

    @Override public void surfaceRedrawNeeded(SurfaceHolder holder) {
        // WallpaperService finishes the window redraw as soon as its synchronous callback returns.
        CountDownLatch finished = new CountDownLatch(1);
        Runnable request = postRedraw(holder, finished::countDown, true);
        if (!awaitSurface(finished, "redraw")) handler.removeCallbacks(request);
    }

    @Override public void surfaceRedrawNeededAsync(SurfaceHolder holder, Runnable finished) {
        postRedraw(holder, finished, false);
    }

    private Runnable postRedraw(SurfaceHolder holder, Runnable finished, boolean synchronous) {
        Surface requested = holder.getSurface();
        int generation = surfaceGeneration;
        Runnable request = () -> {
            try {
                if (generation == surfaceGeneration && surface == requested && canDrawSurface())
                    drawFrame(0, false, synchronous);
            } finally {
                finished.run();
            }
        };
        if (Thread.currentThread() == thread) request.run();
        else if (!surfaceAvailable || destroyed || !handler.post(request)) finished.run();
        return request;
    }

    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceDestroyed();
    }

    void surfaceDestroyed() {
        surfaceAvailable = false;
        stopMicrophone();
        releaseSurface(false);
    }

    void close() {
        if (destroyed) return;
        destroyed = true;
        visible = false;
        surfaceAvailable = false;
        stopMicrophone();
        preferences.unregisterOnSharedPreferenceChangeListener(preferenceListener);
        batterySaver.stop();
        displayManager.unregisterDisplayListener(displayListener);
        handler.removeCallbacks(applySettings);
        releaseSurface(true);
    }

    private void releaseSurface(boolean closeThread) {
        CountDownLatch released = new CountDownLatch(1);
        boolean posted = handler.post(() -> {
            try {
                setWallpaperAttached(false);
                stopFrames(!destroyed && !powerSaving);
                updateSurfaceFrameRate();
                releaseEgl();
                surface = null;
                width = height = 0;
            } finally {
                if (closeThread) {
                    if (sharedScene != null) sharedScene.release();
                    // Pending sensor registrations still need a live delivery looper.
                    SENSOR_WORKER.execute(thread::quitSafely);
                }
                released.countDown();
            }
        });
        if (!posted && closeThread && sharedScene != null) sharedScene.release();
        if (posted && !closeThread) awaitSurface(released, "release");
    }

    private static boolean awaitSurface(CountDownLatch finished, String operation) {
        try {
            if (finished.await(2, TimeUnit.SECONDS)) return true;
            Log.w(TAG, "Surface " + operation + " timed out");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        return false;
    }

    private boolean canRender() {
        return visible && activeVisibility == visibilityGeneration && canDrawSurface();
    }

    private boolean canDrawSurface() {
        return !destroyed && surfaceAvailable && !failed && width > 0 && height > 0
                && surface != null && surface.isValid();
    }

    private void scheduleFrame() {
        if (!framePosted && canRender()) {
            // Request the pulse before registering observers. The callback runs on
            // this same looper after the initial playback snapshot is available.
            framePosted = true;
            choreographer.postFrameCallback(frame);
            boolean observePlayback, observeTracks;
            synchronized (scene) {
                scene.activate(this, role);
                boolean observe = !powerSaving && playback != null && scene.isOwner(this);
                observeTracks = observe && scene.visualizer == WallpaperSettings.MUSIC_GAIA;
                observePlayback = observe && (canyonPreview || MusicPlayback.needsPlayback(selectedVisualizer(),
                        role == WaveScene.Host.FULLSCREEN, scene.visibleSpectrumMode()));
            }
            if (playback != null) playback.setListening(observePlayback);
            gaiaTracks.listen(ownerContext, handler, observeTracks);
        }
    }

    private void stopFrames() {
        stopFrames(false);
    }

    private void stopFrames(boolean keepShizuku) {
        stopAnimation(keepShizuku);
        screensaverRendered = null;
        Runnable handoff;
        synchronized (scene) { handoff = scene.deactivate(this); }
        if (handoff != null) handoff.run();
    }

    private void stopAnimation(boolean keepShizuku) {
        if (choreographer != null) choreographer.removeFrameCallback(frame);
        framePosted = false;
        timing.pause();
        if (playback != null) playback.setListening(false);
        gaiaTracks.listen(ownerContext, handler, false);
        stopAudio(keepShizuku);
        stopMotionSensors();
        stopController();
    }

    private void stopMicrophone() {
        if (microphone != null) microphone.stop();
    }

    private void stopAudio(boolean keepShizuku) {
        if (microphone != null) microphone.stop();
        else canyonAudio.stop(keepShizuku);
    }

    private void updateBatterySaver() {
        if (destroyed) return;
        boolean enabled = batterySaver.isOn();
        if (powerSaving == enabled) return;
        powerSaving = enabled;
        stopAnimation(false);
        if (enabled && playback != null && settings.shizukuAudio) ShizukuPlayback.releasePaused();
        settingsChanged = true;
        updateSurfaceFrameRate();
        scheduleFrame();
    }

    private void updateSettings() {
        if (playback != null && settings.shizukuAudio && !requestedSettings.shizukuAudio) ShizukuPlayback.releasePaused();
        if (motionInput == MotionInput.WAVE && settings.extraWaveMotion != requestedSettings.extraWaveMotion)
            stopMotionSensors();
        if (settings.hdrMode != requestedSettings.hdrMode) {
            hdrFailed = false;
            Arrays.fill(disabledVisualizers, false);
        }
        settings = requestedSettings;
        timing.setFramesPerSecond(settings.fps);
        settingsChanged = true;
        failed = false;
        updateMotionSensors();
        updateSurfaceFrameRate();
        scheduleFrame();
    }

    @SuppressWarnings("deprecation")
    static boolean supportsHdr10(Display display) {
        // This getter also filters out HDR formats disabled in the system display settings.
        Display.HdrCapabilities capabilities = display.getHdrCapabilities();
        if (capabilities == null) return false;
        for (int type : capabilities.getSupportedHdrTypes()) {
            if (type == Display.HdrCapabilities.HDR_TYPE_HDR10) return true;
        }
        return false;
    }

    @SuppressWarnings("deprecation")
    private void updateDisplay() {
        // A preview or padded wallpaper can have a different aspect from the display the user tilts.
        screen.getRealSize(displaySize);
        synchronized (scene) { scene.setDisplaySize(displaySize.x, displaySize.y); }
        timing.setRefreshRate(screen.getRefreshRate());
        // The dream is composited through a TextureView, which accepts HDR from Android 13.
        boolean hdr = (role != WaveScene.Host.DREAM || Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                && supportsHdr10(screen);
        boolean p3 = screen.isWideColorGamut();
        if (hdr == displayHdr && p3 == displayP3) return;
        displayHdr = hdr;
        displayP3 = p3;
        hdrFailed = p3Failed = p3NeedsEightBit = false;
        failed = false;
        if (choreographer != null) scheduleFrame();
    }

    private void refreshSystemColours(int[] colours) {
        if (destroyed) return;
        handler.post(() -> {
            if (destroyed) return;
            updateSystemColours(colours);
            scheduleFrame();
        });
    }

    private void updateSystemColours(int[] colours) {
        if (systemColours != null && systemColours[0] == colours[0]
                && systemColours[1] == colours[1] && systemColours[2] == colours[2]) return;
        systemColours = colours;
        systemColoursChanged = true;
    }

    private void updateSurfaceFrameRate() {
        if (Build.VERSION.SDK_INT < 30 || surface == null || !surface.isValid()) return;
        float fps = visible && surfaceAvailable && !destroyed && !powerSaving ? settings.fps : 0;
        try {
            if (Build.VERSION.SDK_INT >= 31)
                surface.setFrameRate(fps, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
                        Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS);
            else surface.setFrameRate(fps, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT);
        } catch (IllegalStateException | IllegalArgumentException unavailable) {
            Log.w(TAG, "Could not set wallpaper frame rate", unavailable);
        }
    }

    private void onFrame(long frameTimeNs) {
        framePosted = false;
        if (!canRender()) {
            boolean paused = !visible || !surfaceAvailable || activeVisibility != visibilityGeneration;
            stopFrames(paused && !destroyed && !powerSaving);
            return;
        }
        if (powerSaving) {
            // Leave one still wave in the surface until Android requests a redraw or saving ends.
            drawFrame(0, false);
            return;
        }
        // Reserve the next vsync before a slow swap can carry us past its deadline.
        scheduleFrame();
        if (timing.shouldRender(frameTimeNs)) drawFrame(frameTimeNs, true);
    }

    private void drawFrame(long frameTimeNs, boolean animate) {
        drawFrame(frameTimeNs, animate, false);
    }

    private void drawFrame(long frameTimeNs, boolean animate, boolean synchronousRedraw) {
        int generation = surfaceGeneration;
        try {
            long submittedFrame;
            boolean backdropOnly;
            boolean warmGaia = false;
            while (true) {
                // Keep CPU state stable while each surface uploads it; swaps never hold this lock.
                synchronized (scene) {
                    // A hide can arrive while waiting for the shared scene. Explicit
                    // redraws and dream handoffs still need a buffer while hidden.
                    if (animate && !canRender()) return;
                    boolean owner = animate && scene.isOwner(this);
                    boolean waitingForCanyonAudio = false;
                    if (powerSaving) scene.pauseForBatterySaver();
                    if (owner) {
                        int selected = selectedVisualizer();
                        if (disabledVisualizers[selected]) selected = WallpaperSettings.MUSIC_OFF;
                        int outgoing = scene.visibleSpectrumMode();
                        int mode = selected;
                        if (microphone != null) {
                            waitingForCanyonAudio = readRoomAudio(selected, outgoing, frameTimeNs);
                        } else {
                            boolean explicit = canyonPreview || role == WaveScene.Host.FULLSCREEN;
                            // Cycling through Gaia or Purple Wave must not change which players count as active.
                            int playing = playback.mode(selected, explicit ? WallpaperSettings.MUSIC_OFF : scene.visualizer,
                                    settings.shizukuAudio);
                            // Keep the outgoing layer reactive while the next scene loads and fades in.
                            int audioMode = MusicPlayback.spectrumMode(playing, outgoing,
                                    playback.isPlaying(settings.shizukuAudio), canyonAudio.isListening());
                            canyonAudio.listenFor(audioMode, settings.shizukuAudio, settings.audioResponseBoost);
                            mode = explicit ? selected : playing;
                            if (WallpaperSettings.usesSpectrum(mode) || outgoing != WallpaperSettings.MUSIC_OFF) {
                                waitingForCanyonAudio = !canyonAudio.snapshot(scene.frameStamp(), frameTimeNs, spectrum)
                                        && audioMode == WallpaperSettings.MUSIC_CANYON;
                            }
                        }
                        if (mode == WallpaperSettings.MUSIC_GAIA && (renderer == null || renderer.needsGaiaWarmup())) {
                            warmGaia = true;
                            mode = scene.visualizer;
                        }
                        int prior = scene.visualizer;
                        scene.setVisualizer(this, mode);
                        if (prior != scene.visualizer) Log.d(TAG, "Music visualizer changed to " + scene.visualizer);
                    }
                    boolean music = scene.hasMusicVisualizer();
                    // WallpaperService needs an immediate buffer even when the surface is still hidden.
                    backdropOnly = synchronousRedraw && renderer == null && !music;
                    configureWindow(music);
                    if (renderer == null) {
                        renderer = new WaveRenderer(ownerContext, scene, output, !tenBitWindow,
                                disabledVisualizers, screensaverFade, this);
                        sizeChanged = settingsChanged = true;
                        systemColoursChanged = screensaverChanged = true;
                    }
                    if (systemColoursChanged && systemColours != null) {
                        renderer.setSystemColours(systemColours[0], systemColours[1], systemColours[2]);
                        systemColoursChanged = false;
                    }
                    boolean inheritedGaia = scene.visualizer == WallpaperSettings.MUSIC_GAIA
                            || scene.musicWeights[WallpaperSettings.MUSIC_GAIA] > 0;
                    if (!inheritedGaia || !renderer.needsGaiaWarmup()) {
                        if (backdropOnly) {
                            renderer.drawInitialBackdrop(settings, width, height);
                        } else {
                            drawScene(frameTimeNs, animate, owner, waitingForCanyonAudio);
                        }
                        submittedFrame = scene.presentationRevision();
                        break;
                    }
                }
                // A new surface must present the current Gaia pose before completing its handoff.
                renderer.warmGaia(true);
                if (generation != surfaceGeneration || !canDrawSurface()) return;
            }
            if (generation != surfaceGeneration || !(animate ? canRender() : canDrawSurface())) return;
            if (!EGL14.eglSwapBuffers(display, eglSurface)) {
                int error = EGL14.eglGetError();
                releaseEgl();
                timing.pause();
                if (generation != surfaceGeneration || !canDrawSurface()) return;
                if ((error != EGL14.EGL_CONTEXT_LOST && error != EGL14.EGL_BAD_SURFACE) || retriedContext)
                    throw new IllegalStateException("EGL swap failed: 0x" + Integer.toHexString(error));
                retriedContext = true;
                // A hidden surface has no next vsync on which to retry its requested redraw.
                if (!animate) drawFrame(frameTimeNs, false, synchronousRedraw);
                return;
            }
            retriedContext = false;
            if (backdropOnly) return;
            if (role == WaveScene.Host.WALLPAPER) {
                Runnable handoff;
                synchronized (scene) { handoff = scene.wallpaperPresented(this, submittedFrame); }
                if (handoff != null) handoff.run();
            }
            if (screensaverRendered != null && !renderer.isScreensaverFading()) {
                Runnable completed = screensaverRendered;
                screensaverRendered = null;
                completed.run();
            }
            // The first frame re-establishes the clock and needs no motion sample.
            // Register only the sensors for the scene that actually made it on screen.
            if (animate) updateMotionSensors();
            // Share upload work across outgoing frames. A surface inheriting Gaia
            // still completes its first frame synchronously above.
            // Smaller strips multiply driver overhead on mobile. Check the budget between 1 MiB uploads.
            if (warmGaia && animate && canRender() && !powerSaving) renderer.warmGaia(false, 2_000_000L, 1 << 20);
            if (animate && canRender() && selectedVisualizer() == WallpaperSettings.MUSIC_CANYON
                    && renderer.needsCanyonWarmup()) {
                synchronized (scene) {
                    if (scene.isOwner(this)) renderer.warmCanyon();
                }
            }
        } catch (RuntimeException error) {
            releaseEgl();
            Log.e(TAG, "Wallpaper rendering stopped", error);
            failed = true;
            stopFrames();
        }
    }

    private int selectedVisualizer() {
        if (microphone != null) return roomVisualizer;
        if (regularWaves) return WallpaperSettings.MUSIC_OFF;
        return canyonPreview ? WallpaperSettings.MUSIC_CANYON : settings.musicVisualizer;
    }

    private boolean readRoomAudio(int selected, int outgoing, long frameTimeNs) {
        int audioMode = MusicPlayback.spectrumMode(selected, outgoing);
        synchronized (microphone) {
            // A pause can arrive between checking scene ownership and starting capture.
            if (canRender() && !powerSaving && WallpaperSettings.usesSpectrum(audioMode)) {
                microphone.start(settings.audioResponseBoost);
                return !microphone.snapshot(scene.frameStamp(), frameTimeNs, spectrum)
                        && audioMode == WallpaperSettings.MUSIC_CANYON;
            }
            microphone.stop();
            Arrays.fill(spectrum, 0);
            return false;
        }
    }

    private void drawScene(long frameTimeNs, boolean animate, boolean owner, boolean waitingForCanyonAudio) {
        if (settingsChanged) {
            renderer.applySettings(settings);
            settingsChanged = false;
        }
        if (screensaverChanged) {
            renderer.setScreensaver(screensaver);
            screensaverChanged = false;
        }
        if (powerSaving) renderer.finishScreensaverFade();
        if (sizeChanged) {
            renderer.surfaceChanged(width, height);
            sizeChanged = false;
        }
        if (owner) scene.configure(settings);
        if ((owner || (powerSaving && visible))
                && (role == WaveScene.Host.WALLPAPER || role == WaveScene.Host.PREVIEW)) {
            synchronized (offsets) { offsets.apply(scene, this, frameTimeNs); }
        }
        long previousFrame = scene.frameStamp();
        if (owner) {
            // Room music can select a different visualizer from the saved one.
            if (scene.visualizer == WallpaperSettings.MUSIC_FIBRE) renderer.warmFibreMotion();
            long sensorTimeNs = 0;
            ControllerInput active = controller;
            boolean padWaves = scene.visualizer <= WallpaperSettings.MUSIC_WAVE && settings.particleCount > 0;
            boolean padCanyon = scene.visualizer == WallpaperSettings.MUSIC_CANYON;
            if (active != null) controllerSensors.setDevice(padWaves || padCanyon ? active.sensorDevice : null);
            boolean waveInput = motionInput == MotionInput.WAVE;
            if (waveInput || scene.musicWeights[WallpaperSettings.MUSIC_CANYON] > 0
                    || padCanyon || (padWaves && active != null && active.sensorDevice != null)) {
                long now = SystemClock.elapsedRealtimeNanos();
                // Sensor time includes suspend, whereas Choreographer uses uptime.
                sensorTimeNs = frameTimeNs + (now - System.nanoTime());
                if (waveInput && settings.extraWaveMotion) {
                    phoneMotion.sample(sensorTimeNs);
                    scene.setPhoneMotion(this, phoneMotion.tiltX(), phoneMotion.tiltY(), phoneMotion.shake());
                }
            }
            renderer.syncSceneInputs();
            if (role == WaveScene.Host.WALLPAPER && previousFrame == Long.MIN_VALUE && !powerSaving
                    && !playback.isPlaying(settings.shizukuAudio))
                scene.startWallpaperIntro();
            PadSamples phone = samplingPad ? padSamples : null;
            PadSamples pad = active != null && padWaves ? controllerSensors.samples(sensorTimeNs, phone) : null;
            if (pad != controllerSamples) {
                scene.particles.clearPadSensors();
                controllerSamples = pad;
            }
            scene.advance(this, frameTimeNs, pad != null ? pad : phone, sensorTimeNs, spectrum,
                    microphone != null ? microphone.history() : canyonAudio.history());
            if (active != null && previousFrame != scene.frameStamp()) {
                active.readStick(controllerMotion);
                if (padCanyon) controllerSensors.sample(sensorTimeNs);
                controllerMotion.applyCanyon(scene, controllerSensors.tiltX(), controllerSensors.tiltY());
            }
        } else if (animate) {
            if (controller != null) stopController();
            stopAudio((!visible || !surfaceAvailable) && !destroyed && !powerSaving);
        }
        renderer.trimInactiveVisualizers(microphone == null ? settings.musicVisualizer : roomVisualizer);
        renderer.drawFrame(animate ? timing.deltaSeconds(frameTimeNs) : 0,
                owner && previousFrame != scene.frameStamp() ? scene.visualizerDelta : 0,
                waitingForCanyonAudio ? null : spectrum);
    }

    private void updateMotionSensors() {
        MotionInput wanted = MotionInput.OFF;
        if (!powerSaving && sensorManager != null && canRender() && settings.phoneMotion && settings.motionStrengthPercent > 0) {
            synchronized (scene) {
                if (scene.isOwner(this)) {
                    if (scene.visualizer == WallpaperSettings.MUSIC_CANYON) wanted = MotionInput.CANYON;
                    else if (scene.visualizer <= WallpaperSettings.MUSIC_WAVE
                            && (settings.particleCount > 0 || settings.extraWaveMotion)) wanted = MotionInput.WAVE;
                }
            }
        }
        boolean gyro = wanted == MotionInput.WAVE && settings.particleCount > 0;
        if (wanted == motionInput && gyro == samplingPad) return;
        stopMotionSensors();
        motionInput = wanted;
        if (wanted == MotionInput.OFF) return;
        motionRotation = screen.getRotation();
        samplingPad = gyro;
        if (wanted == MotionInput.WAVE) startMotionSamples();
        MotionListener listener = new MotionListener();
        motionListener = listener;
        MotionInput mode = wanted;
        boolean extraMotion = settings.extraWaveMotion;
        SENSOR_WORKER.execute(() -> listener.start(mode, extraMotion, gyro));
    }

    private static boolean isRotationSensor(int type) {
        return type == Sensor.TYPE_GAME_ROTATION_VECTOR || type == Sensor.TYPE_ROTATION_VECTOR;
    }

    private void startMotionSamples() {
        if (settings.extraWaveMotion) {
            synchronized (scene) {
                scene.startPhoneMotion(this, phoneMotion, motionRotation, SystemClock.elapsedRealtimeNanos());
            }
        }
        if (samplingPad) startPadSamples();
    }

    private void startPadSamples() {
        padSamples.start(motionRotation, SystemClock.elapsedRealtimeNanos());
        synchronized (scene) {
            if (scene.isOwner(this) && scene.particles != null) scene.particles.clearPadSensors();
        }
    }

    private void stopMotionSensors() {
        samplingPad = false;
        MotionListener listener = motionListener;
        if (listener != null) {
            // Invalidate queued samples immediately, including across rapid returns.
            motionListener = null;
            motionInput = MotionInput.OFF;
            SENSOR_WORKER.execute(() -> sensorManager.unregisterListener(listener));
        }
        phoneMotion.stop();
    }

    private EGLConfig chooseConfig(int rgb) {
        int[] attributes = {
                EGL14.EGL_RENDERABLE_TYPE, 0x40, // EGL_OPENGL_ES3_BIT
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_RED_SIZE, rgb, EGL14.EGL_GREEN_SIZE, rgb,
                EGL14.EGL_BLUE_SIZE, rgb, EGL14.EGL_ALPHA_SIZE, rgb == 10 ? 2 : 8,
                EGL14.EGL_DEPTH_SIZE, 0, EGL14.EGL_STENCIL_SIZE, 0, EGL14.EGL_NONE
        };
        int[] count = new int[1];
        require(EGL14.eglChooseConfig(display, attributes, 0, null, 0, 0, count, 0));
        if (count[0] == 0) return null;
        EGLConfig[] configs = new EGLConfig[count[0]];
        require(EGL14.eglChooseConfig(display, attributes, 0, configs, 0, configs.length, count, 0));
        if (count[0] == 0) return null;
        if (rgb == 8) return configs[0];
        int[] size = new int[1];
        for (int i = 0; i < count[0]; i++) {
            // eglChooseConfig treats channel sizes as minima. Exclude larger float formats.
            require(EGL14.eglGetConfigAttrib(display, configs[i], EGL14.EGL_BUFFER_SIZE, size, 0));
            if (size[0] == 32) return configs[i];
        }
        return null;
    }

    private void configureWindow(boolean music) {
        while (true) {
            boolean hdr = displayHdr && !hdrFailed && settings.hdrForScene(true);
            WaveRenderer.Output wanted = displayP3 && !p3Failed
                    ? WaveRenderer.Output.DISPLAY_P3 : WaveRenderer.Output.SRGB;
            if (hdr && settings.hdrForScene(music)) wanted = WaveRenderer.Output.HDR10;
            boolean needsEightBit = wanted == WaveRenderer.Output.DISPLAY_P3 && p3NeedsEightBit;
            try {
                if (context != EGL14.EGL_NO_CONTEXT
                        && (wanted == WaveRenderer.Output.HDR10 && !tenBitWindow || needsEightBit && tenBitWindow)) {
                    releaseEgl();
                }
                if (context == EGL14.EGL_NO_CONTEXT) {
                    createEgl(wanted, !needsEightBit && (hdr || wanted == WaveRenderer.Output.DISPLAY_P3));
                } else if (wanted != output) {
                    // Reconnect only the window so the fade and the scene textures stay live.
                    require(EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE,
                            EGL14.EGL_NO_CONTEXT));
                    require(EGL14.eglDestroySurface(display, eglSurface));
                    eglSurface = EGL14.EGL_NO_SURFACE;
                    attachWindow(wanted);
                    if (renderer != null) renderer.setOutput(wanted);
                }
                return;
            } catch (RuntimeException error) {
                boolean hadTenBit = tenBitWindow;
                releaseEgl();
                if (!canDrawSurface()) throw error;
                switch (wanted) {
                    case HDR10 -> hdrFailed = true;
                    case DISPLAY_P3 -> {
                        if (hadTenBit && !needsEightBit) p3NeedsEightBit = true;
                        else p3Failed = true;
                    }
                    case SRGB -> {
                        if (!hadTenBit || hdrFailed) throw error;
                        hdrFailed = true;
                    }
                }
                Log.w(TAG, wanted + " unavailable; retrying with the next supported output", error);
                timing.pause();
            }
        }
    }

    private void createEgl(WaveRenderer.Output wanted, boolean preferTenBit) {
        display = acquireDisplay();
        windowConfig = preferTenBit ? chooseConfig(10) : null;
        tenBitWindow = windowConfig != null;
        if (!tenBitWindow) {
            if (wanted == WaveRenderer.Output.HDR10)
                throw new IllegalStateException("No RGB10_A2 EGL window config");
            windowConfig = chooseConfig(8);
        }
        if (windowConfig == null) throw new IllegalStateException("No compatible EGL window config");
        context = EGL14.eglCreateContext(display, windowConfig, EGL14.EGL_NO_CONTEXT,
                new int[] { EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE }, 0);
        require(context != EGL14.EGL_NO_CONTEXT);
        attachWindow(wanted);
    }

    private void attachWindow(WaveRenderer.Output wanted) {
        String extension = switch (wanted) {
            case HDR10 -> "EGL_EXT_gl_colorspace_bt2020_pq";
            case DISPLAY_P3 -> "EGL_EXT_gl_colorspace_display_p3_passthrough";
            case SRGB -> null;
        };
        int space = switch (wanted) {
            case HDR10 -> EGL_GL_COLORSPACE_BT2020_PQ_EXT;
            case DISPLAY_P3 -> EGL_GL_COLORSPACE_DISPLAY_P3_PASSTHROUGH_EXT;
            case SRGB -> EGL14.EGL_NONE;
        };
        if (extension != null && !hasExtension(EGL14.eglQueryString(display, EGL14.EGL_EXTENSIONS), extension))
            throw new IllegalStateException("EGL lacks " + extension);
        int[] colorspace = extension == null ? new int[]{EGL14.EGL_NONE}
                : new int[]{EGL_GL_COLORSPACE_KHR, space, EGL14.EGL_NONE};
        eglSurface = EGL14.eglCreateWindowSurface(display, windowConfig, surface, colorspace, 0);
        require(eglSurface != EGL14.EGL_NO_SURFACE);
        require(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context));
        EGL14.eglSwapInterval(display, 1);
        if (extension != null) {
            int[] value = new int[1];
            require(EGL14.eglQuerySurface(display, eglSurface, EGL_GL_COLORSPACE_KHR, value, 0));
            if (value[0] != space) throw new IllegalStateException("EGL did not select " + wanted);
        }
        if (wanted == WaveRenderer.Output.HDR10) {
            int[] value = new int[1];
            GLES30.glGetIntegerv(GLES30.GL_MINOR_VERSION, value, 0);
            String extensions = GLES30.glGetString(GLES30.GL_EXTENSIONS);
            if (value[0] < 2 && !hasExtension(extensions, "GL_EXT_color_buffer_half_float")
                    && !hasExtension(extensions, "GL_EXT_color_buffer_float"))
                throw new IllegalStateException("GLES lacks half-float color attachments");
            if (renderer == null) WaveRenderer.dispose(new WaveRenderer.Target(1, 1, GLES30.GL_RGBA16F));
        }
        output = wanted;
        Log.d(TAG, role + " output: " + wanted + (tenBitWindow ? " (10-bit)" : " (8-bit)"));
    }

    private static boolean hasExtension(String list, String name) {
        return list != null && (" " + list + " ").contains(" " + name + " ");
    }

    private void require(boolean success) {
        if (!success) throw new IllegalStateException("EGL setup failed: 0x"
                + Integer.toHexString(EGL14.eglGetError()));
    }

    private void releaseEgl() {
        if (renderer != null) {
            try {
                renderer.release();
            } catch (RuntimeException error) {
                Log.w(TAG, "Renderer cleanup failed", error);
            }
            renderer = null;
        }
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface);
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
            releaseDisplay();
            EGL14.eglReleaseThread();
        }
        display = EGL14.EGL_NO_DISPLAY;
        context = EGL14.EGL_NO_CONTEXT;
        eglSurface = EGL14.EGL_NO_SURFACE;
        windowConfig = null;
        tenBitWindow = false;
        output = null;
    }
}
