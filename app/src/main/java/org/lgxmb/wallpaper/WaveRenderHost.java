// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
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
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.view.Choreographer;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceHolder;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.HashMap;

/** Surface owner for the shared renderer. Lifecycle calls arrive on the main thread. */
final class WaveRenderHost implements SurfaceHolder.Callback2 {
    private static final String TAG = "XMBWallpaper";
    private static final int EGL_GL_COLORSPACE_KHR = 0x309D;
    private static final int EGL_GL_COLORSPACE_BT2020_PQ_EXT = 0x3340;
    private static EGLDisplay sharedDisplay = EGL14.EGL_NO_DISPLAY;
    private static int displayUsers;
    private static final HashMap<Integer, WaveScene> scenes = new HashMap<>();
    private final Context ownerContext;
    private final WaveScene scene;
    private final WaveScene.Host role;

    private static synchronized WaveScene sceneFor(Display screen) {
        WaveScene scene = scenes.get(screen.getDisplayId());
        if (scene == null) {
            scene = new WaveScene();
            scenes.put(screen.getDisplayId(), scene);
        }
        return scene;
    }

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

    private final HandlerThread thread = new HandlerThread("XMB renderer");
    private final Handler handler;
    private final FrameTiming timing = new FrameTiming();
    private final Choreographer.FrameCallback frame = this::onFrame;
    private final Runnable applySettings = this::updateSettings;
    private final SharedPreferences preferences;
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener;
    private final DisplayManager displayManager;
    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) {}
        @Override public void onDisplayRemoved(int id) {}
        @Override public void onDisplayChanged(int id) {
            if (screen != null && id == screen.getDisplayId()) {
                timing.setRefreshRate(screen.getRefreshRate());
                updateDisplayHdr();
                if (motionInput != MotionInput.OFF && screen.getRotation() != motionRotation) {
                    motionRotation = screen.getRotation();
                    if (motionInput == MotionInput.WAVE) startMotionSamples();
                }
            }
        }
    };
    private final SensorManager sensorManager;
    private final MusicPlayback playback;
    private final CanyonAudio canyonAudio;
    private final float[] spectrum = new float[128];
    private boolean canyonPreview;
    private final PhoneMotion phoneMotion = new PhoneMotion();
    private final PadSamples padSamples = new PadSamples();
    private boolean samplingPad;
    private enum MotionInput { OFF, WAVE, CANYON }
    private MotionInput motionInput = MotionInput.OFF;
    private int poseSensorType;
    private int motionRotation;
    private final SensorEventListener motionListener = new SensorEventListener() {
        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
        @Override public void onSensorChanged(SensorEvent event) {
            if (motionInput == MotionInput.OFF || !visible || !surfaceAvailable || destroyed || failed
                    || event.values.length < 3) return;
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
    };
    private Choreographer choreographer;
    private final Display screen;
    private volatile WallpaperSettings requestedSettings;
    private WallpaperSettings settings;
    private int[] systemColours;
    private boolean systemColoursChanged;
    private volatile boolean visible, surfaceAvailable, destroyed;
    private volatile int surfaceGeneration;
    private final Object scrollLock = new Object();
    private float scrollX = .5f, scrollY = .5f, scrollXStep, scrollYStep;
    private Surface surface;
    private int width, height;
    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private EGLSurface eglSurface = EGL14.EGL_NO_SURFACE;
    private EGLConfig windowConfig;
    private WaveRenderer renderer;
    private boolean displayHdr, hdrFailed, hdrWindowCapable, outputHdr;
    private boolean failed, retriedContext, sizeChanged, settingsChanged = true;
    private boolean framePosted;
    private boolean screensaver, screensaverChanged = true;
    private Runnable screensaverRendered;

    WaveRenderHost(Context ownerContext, Display screen, WaveScene.Host role) {
        this.ownerContext = ownerContext;
        this.screen = screen;
        this.role = role;
        scene = role == WaveScene.Host.PREVIEW ? new WaveScene() : sceneFor(screen);
        preferences = WallpaperSettings.preferences(ownerContext);
        requestedSettings = WallpaperSettings.read(preferences);
        settings = requestedSettings;
        displayManager = ownerContext.getSystemService(DisplayManager.class);
        sensorManager = ownerContext.getSystemService(SensorManager.class);
        thread.start();
        handler = new Handler(thread.getLooper());
        playback = new MusicPlayback(ownerContext, handler);
        canyonAudio = new CanyonAudio(ownerContext);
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
            timing.setRefreshRate(screen.getRefreshRate());
            updateDisplayHdr();
            updateSettings();
        });
        if (role == WaveScene.Host.WALLPAPER) synchronized (scene) {
            scene.wallpaperAttached(this, () -> handler.post(() -> {
                if (canDrawSurface()) drawFrame(0, false);
            }));
        }
    }

    void configurationChanged() {
        if (!destroyed) refreshSystemColours(resolveSystemColours());
    }

    void previewCanyon(boolean enabled) {
        handler.post(() -> canyonPreview = enabled);
    }

    void onWallpaperTap(boolean changeGroup) {
        handler.post(() -> {
            synchronized (scene) {
                if (canRender() && scene.tapCanyon(this, changeGroup)) {
                    Log.d(TAG, changeGroup ? "Canyon group changed by tap" : "Canyon preset advanced by tap");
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
        synchronized (scrollLock) {
            scrollX = x;
            scrollY = y;
            scrollXStep = xStep;
            scrollYStep = yStep;
        }
    }

    void setVisible(boolean nowVisible) {
        if (destroyed || visible == nowVisible) return;
        Log.d(TAG, role + " visible=" + nowVisible);
        visible = nowVisible;
        int[] colours = nowVisible ? resolveSystemColours() : null;
        handler.post(() -> {
            stopFrames();
            if (colours != null) updateSystemColours(colours);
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
            failed = retriedContext = hdrFailed = false;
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
            scheduleFrame();
        });
    }

    @Override public void surfaceRedrawNeeded(SurfaceHolder holder) {
        // WallpaperService finishes the window redraw as soon as its synchronous callback returns.
        CountDownLatch finished = new CountDownLatch(1);
        Runnable request = postRedraw(holder, finished::countDown);
        if (!awaitSurface(finished, "redraw")) handler.removeCallbacks(request);
    }

    @Override public void surfaceRedrawNeededAsync(SurfaceHolder holder, Runnable finished) {
        postRedraw(holder, finished);
    }

    private Runnable postRedraw(SurfaceHolder holder, Runnable finished) {
        Surface requested = holder.getSurface();
        int generation = surfaceGeneration;
        Runnable request = () -> {
            try {
                if (generation == surfaceGeneration && surface == requested && canDrawSurface()) drawFrame(0, false);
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
        releaseSurface(false);
    }

    void close() {
        if (destroyed) return;
        destroyed = true;
        visible = false;
        surfaceAvailable = false;
        if (role == WaveScene.Host.WALLPAPER) synchronized (scene) { scene.wallpaperDetached(this); }
        preferences.unregisterOnSharedPreferenceChangeListener(preferenceListener);
        displayManager.unregisterDisplayListener(displayListener);
        handler.removeCallbacks(applySettings);
        releaseSurface(true);
    }

    private void releaseSurface(boolean closeThread) {
        CountDownLatch released = new CountDownLatch(1);
        boolean posted = handler.post(() -> {
            try {
                stopFrames();
                updateSurfaceFrameRate();
                releaseEgl();
                surface = null;
                width = height = 0;
            } finally {
                if (closeThread) thread.quitSafely();
                released.countDown();
            }
        });
        if (posted) awaitSurface(released, "release");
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
        return visible && canDrawSurface();
    }

    private boolean canDrawSurface() {
        return !destroyed && surfaceAvailable && !failed && width > 0 && height > 0
                && surface != null && surface.isValid();
    }

    private void scheduleFrame() {
        if (!framePosted && canRender()) {
            synchronized (scene) { scene.activate(this, role); }
            playback.setListening(canyonPreview || MusicPlayback.needsPlayback(settings.musicVisualizer,
                    role == WaveScene.Host.FULLSCREEN));
            updateMotionSensors();
            framePosted = true;
            choreographer.postFrameCallback(frame);
        }
    }

    private void stopFrames() {
        if (choreographer != null) choreographer.removeFrameCallback(frame);
        framePosted = false;
        screensaverRendered = null;
        timing.pause();
        synchronized (scene) { scene.deactivate(this); }
        playback.setListening(false);
        canyonAudio.stop();
        stopMotionSensors();
    }

    private void updateSettings() {
        if (motionInput == MotionInput.WAVE && settings.extraWaveMotion != requestedSettings.extraWaveMotion)
            stopMotionSensors();
        if (settings.hdrMode != requestedSettings.hdrMode) hdrFailed = false;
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

    private void updateDisplayHdr() {
        // The dream is composited through a TextureView, which accepts HDR from Android 13.
        boolean capable = (role != WaveScene.Host.DREAM || Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                && supportsHdr10(screen);
        if (capable == displayHdr) return;
        displayHdr = capable;
        hdrFailed = false;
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
        float fps = visible && surfaceAvailable && !destroyed ? settings.fps : 0;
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
            stopFrames();
            return;
        }
        // Reserve the next vsync before a slow swap can carry us past its deadline.
        scheduleFrame();
        if (timing.shouldRender(frameTimeNs)) drawFrame(frameTimeNs, true);
    }

    private void drawFrame(long frameTimeNs, boolean animate) {
        boolean retryInSdr = false;
        try {
            long submittedFrame;
            // Keep CPU state stable while each surface uploads it; swaps never hold this lock.
            synchronized (scene) {
                boolean owner = animate && canRender() && scene.isOwner(this);
                if (owner) {
                    int selected = canyonPreview ? WallpaperSettings.MUSIC_CANYON : settings.musicVisualizer;
                    boolean explicit = canyonPreview || role == WaveScene.Host.FULLSCREEN;
                    int playing = playback.mode(selected, explicit ? WallpaperSettings.MUSIC_OFF : scene.visualizer);
                    canyonAudio.setListening(WallpaperSettings.usesSpectrum(playing));
                    int mode = explicit ? selected : playing;
                    if (WallpaperSettings.usesSpectrum(mode)
                            || scene.musicWeights[WallpaperSettings.MUSIC_CANYON] > 0
                            || scene.hasBandEffect()) {
                        canyonAudio.snapshot(spectrum);
                    }
                    int prior = scene.visualizer;
                    scene.setVisualizer(this, mode);
                    if (prior != scene.visualizer) Log.d(TAG, "Music visualizer changed to " + scene.visualizer);
                }
                boolean canUseHdr = displayHdr && !hdrFailed && settings.hdrForScene(true);
                boolean hdr = canUseHdr && settings.hdrForScene(scene.hasMusicVisualizer());
                if (renderer != null && hdr && !hdrWindowCapable) releaseEgl();
                if (renderer == null) {
                    retryInSdr = canUseHdr;
                    createEgl(hdr, canUseHdr);
                } else if (hdr != outputHdr) {
                    retryInSdr = true;
                    // Reconnect only the window. The simulation, fades, programs and textures stay live.
                    require(EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT));
                    require(EGL14.eglDestroySurface(display, eglSurface));
                    eglSurface = EGL14.EGL_NO_SURFACE;
                    attachWindow(hdr);
                    renderer.setHdr(hdr);
                }
                retryInSdr = hdr;
                if (settingsChanged) {
                    renderer.applySettings(settings);
                    settingsChanged = false;
                }
                if (screensaverChanged) {
                    renderer.setScreensaver(screensaver);
                    screensaverChanged = false;
                }
                if (systemColoursChanged && systemColours != null) {
                    renderer.setSystemColours(systemColours[0], systemColours[1], systemColours[2]);
                    systemColoursChanged = false;
                }
                if (sizeChanged) {
                    renderer.surfaceChanged(width, height);
                    sizeChanged = false;
                }
                if (owner && (role == WaveScene.Host.WALLPAPER || role == WaveScene.Host.PREVIEW)) {
                    synchronized (scrollLock) {
                        scene.setOffsets(this, scrollX, scrollY, scrollXStep, scrollYStep);
                    }
                }
                long previousFrame = scene.frameStamp();
                if (owner) {
                    scene.configure(settings);
                    long sensorTimeNs = 0;
                    boolean waveInput = motionInput == MotionInput.WAVE;
                    if (waveInput || scene.musicWeights[WallpaperSettings.MUSIC_CANYON] > 0
                            || scene.visualizer == WallpaperSettings.MUSIC_CANYON) {
                        long now = SystemClock.elapsedRealtimeNanos();
                        // Sensor time includes suspend, whereas Choreographer uses uptime.
                        sensorTimeNs = frameTimeNs + (now - System.nanoTime());
                        if (waveInput && settings.extraWaveMotion) {
                            phoneMotion.sample(now);
                            scene.setPhoneMotion(this, phoneMotion.tiltX(), phoneMotion.tiltY(), phoneMotion.shake());
                        }
                    }
                    scene.advance(this, frameTimeNs, samplingPad ? padSamples : null, sensorTimeNs, spectrum);
                } else if (animate) {
                    canyonAudio.stop();
                }
                renderer.drawFrame(animate ? timing.deltaSeconds(frameTimeNs) : 0,
                        owner && previousFrame != scene.frameStamp() ? scene.visualizerDelta : 0, spectrum);
                submittedFrame = scene.frameStamp();
            }
            if (!EGL14.eglSwapBuffers(display, eglSurface)) {
                int error = EGL14.eglGetError();
                releaseEgl();
                timing.pause();
                if (error != EGL14.EGL_CONTEXT_LOST || retriedContext)
                    throw new IllegalStateException("EGL swap failed: 0x" + Integer.toHexString(error));
                retriedContext = true;
                // A hidden surface has no next vsync on which to retry its requested redraw.
                if (!animate && canDrawSurface()) drawFrame(frameTimeNs, false);
            } else {
                retriedContext = false;
                if (role == WaveScene.Host.WALLPAPER) {
                    Runnable ready;
                    synchronized (scene) { ready = scene.wallpaperPresented(this, submittedFrame); }
                    if (ready != null) ready.run();
                }
                if (screensaverRendered != null && !renderer.isScreensaverFading()) {
                    Runnable completed = screensaverRendered;
                    screensaverRendered = null;
                    completed.run();
                }
            }
        } catch (RuntimeException error) {
            releaseEgl();
            if (retryInSdr && !hdrFailed && canDrawSurface()) {
                Log.w(TAG, "HDR output unavailable; retrying in SDR", error);
                hdrFailed = true;
                timing.pause();
                drawFrame(frameTimeNs, animate);
                return;
            }
            Log.e(TAG, "Wallpaper rendering stopped", error);
            failed = true;
            stopFrames();
        }
    }

    private void updateMotionSensors() {
        MotionInput wanted = MotionInput.OFF;
        if (sensorManager != null && canRender() && settings.phoneMotion && settings.motionStrengthPercent > 0) {
            synchronized (scene) {
                if (scene.isOwner(this)) {
                    if (scene.visualizer == WallpaperSettings.MUSIC_CANYON) wanted = MotionInput.CANYON;
                    else if (scene.visualizer <= WallpaperSettings.MUSIC_WAVE
                            && (settings.particleCount > 0 || settings.extraWaveMotion)) wanted = MotionInput.WAVE;
                }
            }
        }
        if (wanted == motionInput) {
            if (wanted == MotionInput.WAVE) updateParticleSensors();
            return;
        }
        stopMotionSensors();
        motionInput = wanted;
        if (wanted == MotionInput.OFF) return;
        motionRotation = screen.getRotation();
        if (wanted == MotionInput.CANYON) {
            poseSensorType = registerRotationSensor();
            if (poseSensorType == 0) {
                if (registerMotionSensor(Sensor.TYPE_GRAVITY, 20_000)) poseSensorType = Sensor.TYPE_GRAVITY;
                else if (registerMotionSensor(Sensor.TYPE_ACCELEROMETER, 20_000)) poseSensorType = Sensor.TYPE_ACCELEROMETER;
            }
        } else {
            startMotionSamples();
            if (settings.extraWaveMotion) poseSensorType = registerRotationSensor();
            registerMotionSensor(Sensor.TYPE_ACCELEROMETER, 10_000);
            updateParticleSensors();
        }
    }

    private static boolean isRotationSensor(int type) {
        return type == Sensor.TYPE_GAME_ROTATION_VECTOR || type == Sensor.TYPE_ROTATION_VECTOR;
    }

    private int registerRotationSensor() {
        // Gravity cannot sense a turn around the vertical axis while the phone is upright.
        if (registerMotionSensor(Sensor.TYPE_GAME_ROTATION_VECTOR, 20_000)) return Sensor.TYPE_GAME_ROTATION_VECTOR;
        if (registerMotionSensor(Sensor.TYPE_ROTATION_VECTOR, 20_000)) return Sensor.TYPE_ROTATION_VECTOR;
        return 0;
    }

    private void startMotionSamples() {
        if (settings.extraWaveMotion) phoneMotion.start(motionRotation, SystemClock.elapsedRealtimeNanos());
        if (samplingPad) startPadSamples();
    }

    private void updateParticleSensors() {
        boolean needed = settings.particleCount > 0;
        if (needed == samplingPad) return;
        samplingPad = needed;
        if (needed) {
            startPadSamples();
            registerMotionSensor(Sensor.TYPE_GYROSCOPE, 10_000);
        } else {
            Sensor gyro = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
            if (gyro != null) sensorManager.unregisterListener(motionListener, gyro);
        }
    }

    private void startPadSamples() {
        padSamples.start(motionRotation, SystemClock.elapsedRealtimeNanos());
        synchronized (scene) {
            if (scene.isOwner(this) && scene.particles != null) scene.particles.clearPadSensors();
        }
    }

    private boolean registerMotionSensor(int type, int periodUs) {
        try {
            Sensor sensor = sensorManager.getDefaultSensor(type);
            return sensor != null && sensorManager.registerListener(motionListener, sensor, periodUs, handler);
        } catch (RuntimeException unavailable) {
            Log.w(TAG, "Motion sensor unavailable: " + type, unavailable);
            return false;
        }
    }

    private void stopMotionSensors() {
        samplingPad = false;
        if (motionInput != MotionInput.OFF) {
            motionInput = MotionInput.OFF;
            poseSensorType = 0;
            sensorManager.unregisterListener(motionListener);
        }
        phoneMotion.stop();
    }

    private EGLConfig chooseConfig(boolean hdr) {
        int rgb = hdr ? 10 : 8;
        int[] attributes = {
                EGL14.EGL_RENDERABLE_TYPE, 0x40, // EGL_OPENGL_ES3_BIT
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_RED_SIZE, rgb, EGL14.EGL_GREEN_SIZE, rgb,
                EGL14.EGL_BLUE_SIZE, rgb, EGL14.EGL_ALPHA_SIZE, hdr ? 2 : 8,
                EGL14.EGL_DEPTH_SIZE, 0, EGL14.EGL_STENCIL_SIZE, 0, EGL14.EGL_NONE
        };
        int[] count = {1};
        if (hdr) require(EGL14.eglChooseConfig(display, attributes, 0, null, 0, 0, count, 0));
        EGLConfig[] configs = new EGLConfig[count[0]];
        require(EGL14.eglChooseConfig(display, attributes, 0, configs, 0, configs.length, count, 0));
        if (count[0] == 0) throw new IllegalStateException("No compatible EGL window config");
        if (!hdr) return configs[0];
        int[] size = new int[1];
        for (int i = 0; i < count[0]; i++) {
            // eglChooseConfig treats channel sizes as minima. Exclude larger float formats.
            require(EGL14.eglGetConfigAttrib(display, configs[i], EGL14.EGL_BUFFER_SIZE, size, 0));
            if (size[0] == 32) return configs[i];
        }
        throw new IllegalStateException("No RGB10_A2 EGL window config");
    }

    private void createEgl(boolean hdr, boolean prepareHdr) {
        display = acquireDisplay();
        if (prepareHdr && !hasExtension(EGL14.eglQueryString(display, EGL14.EGL_EXTENSIONS),
                "EGL_EXT_gl_colorspace_bt2020_pq"))
            throw new IllegalStateException("EGL lacks a BT.2020 PQ window surface");
        hdrWindowCapable = prepareHdr;
        windowConfig = chooseConfig(prepareHdr);
        context = EGL14.eglCreateContext(display, windowConfig, EGL14.EGL_NO_CONTEXT,
                new int[] { EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE }, 0);
        require(context != EGL14.EGL_NO_CONTEXT);
        attachWindow(hdr);
        renderer = new WaveRenderer(ownerContext, scene, hdr);
        sizeChanged = settingsChanged = true;
        systemColoursChanged = screensaverChanged = true;
    }

    private void attachWindow(boolean hdr) {
        int[] colorspace = hdr ? new int[]{EGL_GL_COLORSPACE_KHR, EGL_GL_COLORSPACE_BT2020_PQ_EXT, EGL14.EGL_NONE}
                : new int[]{EGL14.EGL_NONE};
        eglSurface = EGL14.eglCreateWindowSurface(display, windowConfig, surface, colorspace, 0);
        require(eglSurface != EGL14.EGL_NO_SURFACE);
        require(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context));
        EGL14.eglSwapInterval(display, 1);
        if (hdr) {
            int[] value = new int[1];
            require(EGL14.eglQuerySurface(display, eglSurface, EGL_GL_COLORSPACE_KHR, value, 0));
            if (value[0] != EGL_GL_COLORSPACE_BT2020_PQ_EXT)
                throw new IllegalStateException("EGL did not select BT.2020 PQ");
            GLES30.glGetIntegerv(GLES30.GL_MINOR_VERSION, value, 0);
            String extensions = GLES30.glGetString(GLES30.GL_EXTENSIONS);
            if (value[0] < 2 && !hasExtension(extensions, "GL_EXT_color_buffer_half_float")
                    && !hasExtension(extensions, "GL_EXT_color_buffer_float"))
                throw new IllegalStateException("GLES lacks half-float color attachments");
        }
        outputHdr = hdr;
        Log.d(TAG, hdr ? "Output: HDR10 (RGB10_A2, BT.2020 PQ)" : "Output: SDR");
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
        hdrWindowCapable = outputHdr = false;
    }
}
