/* LG-XMB, 2026. SPDX-License-Identifier: GPL-3.0-or-later
 * Native GLES port of LG-XMB's ps3-native-renderer.js. Shader research and
 * reference data retain their existing notices; see app/src/main/assets/licenses/.
 */
package org.lgxmb.wallpaper;

import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.TimeZone;

import static android.opengl.GLES30.*;

/** All methods run on the engine's GL thread with its GLES3 context current. */
public final class WaveRenderer {
    // Keep the order in sync with displayColour.glsl.
    enum Output { HDR10, SRGB, DISPLAY_P3 }

    private final AssetManager assets;
    private final WaveScene scene;
    private final Object host;
    private Output output;
    private final boolean eightBitOutput;
    private float uploadedGamut = -1f;
    private CanyonRenderer canyon;
    private GaiaRenderer gaia;
    private FibreRenderer.Bank fibreBank;
    private final MusicEffect[] effects = new MusicEffect[WallpaperSettings.MUSIC_MODES.length];
    private VisualizerGlare visualizerGlare;
    private AddonGlare addonGlare;
    private int canyonGroup, canyonPreset;
    private boolean canyonSmoothTerrain;
    private int canyonFocusSamples = 4;
    private Program sceneBlend, displayOutput;
    private Target transitionTarget, displayScene;
    private boolean stagingCanyon;
    private final ArrayList<Integer> textures = new ArrayList<>();
    private final ArrayList<Integer> buffers = new ArrayList<>();
    private final ArrayList<Integer> vaos = new ArrayList<>();
    private final ArrayList<Program> programs = new ArrayList<>();
    private final BackgroundClock clock = new BackgroundClock();
    private final ScrollMotion scroll;
    private final SystemPalette systemPalette = new SystemPalette();
    private final SystemPalette customPalette = new SystemPalette();
    private final ScreensaverFade screensaver;
    private final float[] particleProjection = new float[16];
    private final float[] originalProjection = new float[16];
    private final float[] waveBand = new float[2], purpleBand = new float[2], basis = new float[32];
    private WaveSimulation wave;
    private ParticleSimulation particles;
    private static volatile JSONObject renderReference;
    private FloatBuffer controlData, particleData, birthData;
    private Program waveProgram, monthlyProgram, systemProgram, backdropProgram, compositeProgram;
    private Program musicProgram;
    private Program particleProgram, glareProgram;
    private int waveVao, fullscreenVao, particleVao, instanceBuffer, birthBuffer, indexBuffer;
    private int controlTexture, waveMaterialTexture, iridescentTexture, monthlyTexture;
    private int indexCount, width, height;
    private Target waveTarget, monthlyTarget, backdropTarget;
    private Target musicTarget;
    private float musicDayTime = Float.NaN;
    private float uploadedMusic = Float.NaN;
    private float[] focus, particleSize, glare, transparency;
    private float uploadedRibbon = 1, uploadedReveal = 1;
    private int uploadedOptics = -1;
    private int uploadedParticleRevision = -1, uploadedParticleCount;
    private long clockSecond = Long.MIN_VALUE;
    private long preparedMillis = Long.MIN_VALUE;
    private boolean backdropDirty;
    private Target calendarSnapshot;
    private long calendarFadeSecond = Long.MIN_VALUE;
    private float cachedDaylight;
    private int grid = 128, resolutionPercent = 100, particleLimit = WallpaperSettings.MAX_PARTICLES;
    private int colourMonth, timeMode;
    private float panDistance = .3f, brightness = 1;
    private float uploadedBrightness = Float.NaN;
    private float scaleX = 1, uploadedPan = Float.NaN;
    private float lift = SceneProjection.lift(40), uploadedLift = Float.NaN;
    private float uploadedDimBackground = 1, uploadedDimWave = 1, uploadedSparkleGain = 1;
    private boolean panEnabled = true, fxaa = true;
    private boolean released;
    private final boolean[] disabledVisualizers;

    WaveRenderer(Context context, WaveScene scene, Output output, boolean eightBitOutput) {
        this(context, scene, output, eightBitOutput, new boolean[WallpaperSettings.MUSIC_MODES.length]);
    }

    WaveRenderer(Context context, WaveScene scene, Output output, boolean eightBitOutput, boolean[] disabledVisualizers) {
        this(context, scene, output, eightBitOutput, disabledVisualizers, new ScreensaverFade(), null);
    }

    WaveRenderer(Context context, WaveScene scene, Output output, boolean eightBitOutput,
                 boolean[] disabledVisualizers, ScreensaverFade screensaver, Object host) {
        this.scene = scene;
        this.host = host;
        this.screensaver = screensaver;
        this.disabledVisualizers = disabledVisualizers;
        this.output = output;
        this.eightBitOutput = eightBitOutput;
        assets = context.getAssets();
        scroll = scene.scroll;
        try {
            monthlyProgram = program(assets, "fullscreenVertex.vert", "monthlyBackground.frag");
            systemProgram = program(assets, "fullscreenVertex.vert", "systemBackground.frag");
            backdropProgram = program(assets, "fullscreenVertex.vert", "backdropFragment.frag");
            displayOutput = program(assets, "fullscreenVertex.vert", "displayOutput.frag");
            displayOutput.use();
            displayOutput.i("uOutput", output.ordinal());
            displayOutput.i("uEightBitOutput", eightBitOutput ? 1 : 0);
            glDisable(GL_DITHER); // The output shader rounds once, in the display's color space.
            fullscreenVao = vao();
            glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
            byte[] months = read(assets, "monthly.rgba");
            if (months.length != 64 * 32 * 24 * 4) throw new IllegalStateException("Invalid month texture data");
            monthlyTexture = texture(GL_TEXTURE_2D_ARRAY);
            glTexStorage3D(GL_TEXTURE_2D_ARRAY, 1, GL_RGBA8, 64, 32, 24);
            glTexSubImage3D(GL_TEXTURE_2D_ARRAY, 0, 0, 0, 0, 64, 32, 24, GL_RGBA, GL_UNSIGNED_BYTE, bytes(months));
            filtering(GL_TEXTURE_2D_ARRAY, GL_LINEAR);
            monthlyTarget = output == Output.HDR10 ? new Target(64, 32, GL_RGBA16F)
                    : targetWithFallback(64, 32, GL_RGBA16F);
            // Eight samples per source texel preserve the cubic gradient through launcher panning.
            int backdropFormat = monthlyTarget.format == GL_RGBA16F ? GL_RGBA16F : GL_RGB10_A2;
            backdropTarget = new Target(512, 256, backdropFormat);
            check("Backdrop initialization");
        } catch (Exception error) {
            release();
            throw new IllegalStateException("Cannot initialize XMB wallpaper", error);
        }
    }

    private void initializeWaves() {
        if (wave != null) return;
        try {
            JSONObject reference = renderReference;
            if (reference == null || scene.wave == null) {
                reference = new JSONObject(new String(read(assets, "reference.json"), StandardCharsets.UTF_8));
                if (reference.getInt("format") != 1) throw new IllegalStateException("Unsupported reference format");
                scene.initialize(reference);
                // The simulation copies its seed data. Recreated GL renderers only need the material data.
                reference.remove("wave");
                reference.remove("particles");
                renderReference = reference;
            }
            wave = scene.wave;
            particles = scene.particles;
            controlData = floats(wave.controls.length);
            particleData = floats(particles.instances.length);
            birthData = floats(particles.birthHeights.length);
            waveProgram = program(assets, "waveVertex.vert", "waveFragment.frag");
            compositeProgram = program(assets, "fullscreenVertex.vert", "compositeFragment.frag");
            particleProgram = program(assets, "particleVertex.vert", "particleFragment.frag");
            glareProgram = program(assets, "glareVertex.vert", "glareFragment.frag");
            createMesh();
            createParticles();
            controlTexture = texture(GL_TEXTURE_2D);
            glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGBA32F, 19, 19);
            filtering(GL_TEXTURE_2D, GL_NEAREST);
            byte[] waveMaterial = read(assets, "wave-material.rg8");
            if (waveMaterial.length != 512 * 4 * 2) throw new IllegalStateException("Invalid wave material data");
            waveMaterialTexture = texture(GL_TEXTURE_2D);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RG8, 512, 4, 0, GL_RG, GL_UNSIGNED_BYTE, bytes(waveMaterial));
            filtering(GL_TEXTURE_2D, GL_LINEAR);
            iridescentTexture = uploadIridescence(reference.getJSONObject("iridescence"));
            prepareWaveMaterial(reference);
            prepareParticleMaterial(reference);
            check("Renderer initialization");
        } catch (Exception error) {
            release();
            throw new IllegalStateException("Cannot initialize XMB wallpaper", error);
        }
    }

    public void surfaceChanged(int newWidth, int newHeight) {
        if (released || newWidth <= 0 || newHeight <= 0) return;
        if (width == newWidth && height == newHeight && waveTarget != null) return;
        initializeWaves();
        width = newWidth;
        height = newHeight;
        resizeSceneTargets();
        scaleX = SceneProjection.scaleX(width, height);
        waveProgram.use();
        waveProgram.f2("uSceneScale", Math.max(1, scaleX), 1);
        float edgeFit = Math.max(0, 1 - scaleX);
        uploadedPan = Float.NaN;
        updatePan();
        float spread = SceneProjection.particleSpread(width, height);
        particleProgram.use();
        particleProgram.f("uPortraitSpread", spread);
        particleProgram.f("uWaveEdgeFit", edgeFit);
        glareProgram.use();
        glareProgram.f("uPortraitSpread", spread);
        glareProgram.f("uWaveEdgeFit", edgeFit);
        prepareWaveFit();
        clockSecond = Long.MIN_VALUE;
        check("Surface resize");
    }

    public void applySettings(WallpaperSettings settings) {
        if (released) return;
        if (wave == null) grid = settings.mesh;
        initializeWaves();
        if (settings.musicVisualizer == WallpaperSettings.MUSIC_FIBRE) warmFibreMotion();
        canyonGroup = settings.canyonGroup;
        canyonPreset = settings.canyonPreset;
        canyonSmoothTerrain = settings.canyonSmoothTerrain;
        canyonFocusSamples = settings.canyonFocusSamples;
        if (canyon != null) canyon.setQuality(canyonSmoothTerrain, canyonFocusSamples);
        boolean fitChanged = grid != settings.mesh || resolutionPercent != settings.resolutionPercent;
        if (grid != settings.mesh) {
            grid = settings.mesh;
            createMesh();
            waveProgram.use();
            waveProgram.i("uGrid", grid);
        }
        if (resolutionPercent != settings.resolutionPercent) {
            resolutionPercent = settings.resolutionPercent;
            if (width > 0 && height > 0) resizeSceneTargets();
        }
        if (fitChanged && waveTarget != null) prepareWaveFit();
        applyBackdropSettings(settings);
        particleLimit = settings.particleCount;
        screensaver.configure(settings.screensaverBackgroundPercent, settings.screensaverWavePercent,
                settings.screensaverSparklePercent);
        panDistance = settings.panDistancePercent / 100f;
        panEnabled = settings.panEnabled;
        lift = SceneProjection.lift(settings.wavePositionPercent);
        fxaa = settings.fxaa;
        compositeProgram.use();
        compositeProgram.i("uFilter", fxaa ? 1 : 0);
    }

    private void applyBackdropSettings(WallpaperSettings settings) {
        if (colourMonth != settings.colourMonth || timeMode != settings.timeMode) {
            colourMonth = settings.colourMonth;
            timeMode = settings.timeMode;
            clockSecond = Long.MIN_VALUE;
            uploadedOptics = -1;
        }
        if (customPalette.set(settings.customPrimary, settings.customSecondary, settings.customTertiary)
                && colourMonth == WallpaperSettings.COLOUR_CUSTOM) clockSecond = Long.MIN_VALUE;
        brightness = settings.brightnessPercent / 100f;
    }

    private boolean exactPalette() {
        return colourMonth == WallpaperSettings.COLOUR_SYSTEM || colourMonth == WallpaperSettings.COLOUR_CUSTOM;
    }

    static void setHomeTone(Program program, BackgroundClock clock, boolean exactPalette) {
        program.f3("uHomeTone", exactPalette ? 0 : clock.waveExposure * (16f / 127),
                1 / (clock.waveWhite * clock.waveWhite), clock.waveThreshold(0));
    }

    void drawInitialBackdrop(WallpaperSettings settings, int width, int height) {
        applyBackdropSettings(settings);
        float x = SceneProjection.scaleX(width, height);
        updateBackgroundMillis(System.currentTimeMillis());
        float pan = scroll.pan(x, settings.panEnabled, settings.panDistancePercent / 100f);
        float cropX = 1 / Math.max(1, x);
        displayOutput.use();
        setHomeTone(displayOutput, clock, exactPalette());
        displayOutput.f4("uBackdropFrame", cropX - 1, 0, -.5f * pan * cropX, scene.waveBrightness(brightness, 0) + 1);
        outputFrame(backdropTarget.texture, width, height, false);
        displayOutput.f4("uBackdropFrame", 0, 0, 0, 0);
    }

    public void setSystemColours(int primary, int secondary, int tertiary) {
        if (systemPalette.set(primary, secondary, tertiary) && colourMonth == WallpaperSettings.COLOUR_SYSTEM)
            clockSecond = Long.MIN_VALUE;
    }

    public void setScreensaver(boolean active) { screensaver.setActive(active); }

    void finishScreensaverFade() { screensaver.finish(); }

    public boolean isScreensaverFading() { return screensaver.isFading(); }

    void setOutput(Output output) {
        if (output == Output.HDR10 && sceneFormat() != GL_RGBA16F)
            throw new IllegalStateException("HDR needs half-float scene targets");
        this.output = output;
        displayOutput.use();
        displayOutput.i("uOutput", output.ordinal());
        if (compositeProgram != null) {
            compositeProgram.use();
            compositeProgram.i("uHdr", output == Output.HDR10 ? 1 : 0);
        }
        if (canyon != null) canyon.setOutput(output);
        if (gaia != null) gaia.setOutput(output);
    }

    private void resizeSceneTargets() {
        int[] limit = new int[1];
        glGetIntegerv(GL_MAX_TEXTURE_SIZE, limit, 0);
        float maxScale = limit[0] / (float) Math.max(width, height);
        // A padded launcher surface can exceed the GPU's texture limit. The final pass fills the window.
        displayScene = resizeTarget(displayScene, Math.min(1f, maxScale), opaqueFormat());
        Target next = resizeTarget(waveTarget, Math.min(resolutionPercent / 100f, maxScale), sceneFormat());
        if (next != waveTarget) {
            dispose(transitionTarget);
            transitionTarget = null;
            waveTarget = next;
        }
    }

    // Sample the sheet with the current lighting before launching particles.
    // The paint canvas also follows this host's render target, not its display.
    void syncSceneInputs() {
        if (waveTarget == null) return;
        scene.windScaleX = scaleX;
        scene.setConsciousCanvas(waveTarget.width, waveTarget.height);
        if (scene.waveWeight() > 0 || scene.visualizer <= WallpaperSettings.MUSIC_WAVE) {
            preparedMillis = System.currentTimeMillis();
            updateClock(Math.floorDiv(preparedMillis, 1000L));
            if (clock.sampleProfile((int) Math.floorMod(preparedMillis, 1000L))) {
                // Repeatedly rebasing the emitter here would erase motion between 120 Hz draws.
                wave.prepareHomeProfile(clock.waveScaleY, clock.waveScaleZ, clock.waveTaper,
                        clock.waveAngle, clock.wavePerturbation);
            } else particles.syncHomeProfile(clock);
        }
    }

    private Target resizeTarget(Target current, float scale, int format) {
        int w = Math.max(1, Math.round(width * scale)), h = Math.max(1, Math.round(height * scale));
        if (current != null && current.width == w && current.height == h) return current;
        dispose(current);
        return new Target(w, h, format);
    }

    private void updatePan() {
        float pan = scroll.pan(scaleX, panEnabled, panDistance);
        if (pan == uploadedPan && lift == uploadedLift) return;
        uploadedPan = pan;
        uploadedLift = lift;
        float cropX = 1 / Math.max(1, scaleX);
        compositeProgram.use();
        compositeProgram.f3("uBackdropCrop", cropX - 1, 0, -.5f * pan * cropX);
        waveProgram.use();
        waveProgram.f("uPan", pan);
        waveProgram.f("uLift", lift);
        SceneProjection.particleRows(originalProjection, particleProjection, Math.max(1, scaleX), pan, lift);
        particleProgram.use();
        glUniform4fv(particleProgram.location("uModelviewProjection"), 4, particleProjection, 0);
        glareProgram.use();
        glUniform4fv(glareProgram.location("uModelviewProjection"), 4, particleProjection, 0);
    }

    /** Delta excludes hidden time. The service caps it after a delayed frame. */
    public void drawFrame(float deltaSeconds, float sceneSeconds, float[] spectrum) {
        if (released || waveTarget == null) return;
        if (deltaSeconds > 0 && Float.isFinite(deltaSeconds)) {
            float elapsed = Math.min(deltaSeconds, .1f);
            screensaver.advance(elapsed);
        }
        float drawnWeight = scene.waveWeight();
        int lastLayer = scene.musicWeights.length - 1;
        while (lastLayer >= WallpaperSettings.MUSIC_CANYON
                && (scene.musicWeights[lastLayer] == 0 || disabledVisualizers[lastLayer])) {
            lastLayer--;
        }
        if (canyon != null && (disabledVisualizers[WallpaperSettings.MUSIC_CANYON]
                || (!stagingCanyon && scene.musicWeights[WallpaperSettings.MUSIC_CANYON] == 0))) canyon.releaseTargets();
        // A fade from an add-on can leave a spare full-screen target in Canyon.
        if (!stagingCanyon && (lastLayer < WallpaperSettings.MUSIC_CANYON
                || (lastLayer == WallpaperSettings.MUSIC_CANYON && waveTarget.format == opaqueFormat()))) {
            dispose(transitionTarget);
            transitionTarget = null;
        }
        for (int mode = WallpaperSettings.MUSIC_CANYON; mode < disabledVisualizers.length; mode++) {
            if (effects[mode] != null && (scene.musicWeights[mode] == 0 || disabledVisualizers[mode])) {
                effects[mode].discardHistory();
            }
            if (disabledVisualizers[mode]) drawnWeight += scene.musicWeights[mode];
        }
        int displayTexture = displayScene.texture;
        boolean includeMusic = true;
        if (drawnWeight > 0) drawWaves(displayScene);
        else preparedMillis = Long.MIN_VALUE;
        for (int mode = WallpaperSettings.MUSIC_CANYON; mode <= lastLayer; mode++) {
            float weight = scene.musicWeights[mode];
            if (weight <= 0 || disabledVisualizers[mode]) continue;
            drawnWeight += weight;
            try {
                displayTexture = drawMusic(mode, weight / drawnWeight, mode != lastLayer, sceneSeconds, spectrum);
            } catch (RuntimeException error) {
                disableVisualizer(mode, error);
                drawWaves(displayScene);
                displayTexture = displayScene.texture;
                includeMusic = false;
                break;
            }
        }
        if (displayTexture == 0) return;
        outputFrame(displayTexture, width, height, includeMusic);
    }

    private void outputFrame(int displayTexture, int width, int height, boolean includeMusic) {
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        glViewport(0, 0, width, height);
        glDisable(GL_BLEND);
        glBindVertexArray(fullscreenVao);
        displayOutput.use();
        if (output != Output.SRGB) {
            boolean exactPalette = exactPalette();
            float gamut = exactPalette ? 0f : 1f;
            if (exactPalette && includeMusic) {
                for (int mode = WallpaperSettings.MUSIC_WAVE; mode < disabledVisualizers.length; mode++) {
                    if (!disabledVisualizers[mode]) gamut += scene.musicWeights[mode];
                }
            }
            if (uploadedGamut != gamut) {
                displayOutput.f("uWideGamut", gamut);
                uploadedGamut = gamut;
            }
        }
        bindTexture(0, GL_TEXTURE_2D, displayTexture);
        glDrawArrays(GL_TRIANGLES, 0, 3);
    }

    // Wave coverage and Canyon focus both need continuous alpha.
    private int sceneFormat() { return monthlyTarget.format; }

    private int opaqueFormat() { return sceneFormat() == GL_RGBA8 ? GL_RGB10_A2 : GL_RGBA16F; }

    private void prepareWaveFit() {
        boolean nativeSize = waveTarget.width == width && waveTarget.height == height;
        float sampleFit = SceneProjection.waveSampleFit(width, height, grid, nativeSize);
        waveProgram.use();
        waveProgram.f("uWaveEdgeFit", Math.max(0, 1 - scaleX) - sampleFit);
        compositeProgram.use();
        compositeProgram.f("uWaveSampleFit", sampleFit);
        try {
            if (visualizerGlare == null) visualizerGlare = new VisualizerGlare(this, assets, opaqueFormat());
            visualizerGlare.prepare(width, height, sampleFit);
        } catch (Exception error) {
            throw new IllegalStateException("Could not prepare wave glare", error);
        }
    }

    boolean needsCanyonWarmup() {
        return canyon == null && !disabledVisualizers[WallpaperSettings.MUSIC_CANYON];
    }

    boolean needsGaiaWarmup() {
        return !disabledVisualizers[WallpaperSettings.MUSIC_GAIA] && (gaia == null || !gaia.ready());
    }

    // Android can keep this GL context alive across many scene changes. A paused
    // player shows Home but should retain the selected scene's warm textures.
    void trimInactiveVisualizers(int selectedMode) {
        int modular = WallpaperSettings.MUSIC_MODULAR;
        if (scene.musicWeights[modular] == 0 && effects[modular] instanceof PatternRenderer pattern)
            pattern.discardStencil();

        int earth = WallpaperSettings.MUSIC_GAIA;
        if (selectedMode == earth || scene.visualizer == earth || scene.musicWeights[earth] > 0) return;
        if (gaia != null) gaia.discardMaps();
        if (addonGlare == null || !addonGlare.hasTargets()
                || AddonGlare.profile(selectedMode, scene.musicVariant(selectedMode)) != null) return;
        for (int mode = WallpaperSettings.MUSIC_FILAMENTS; mode < effects.length; mode++) {
            if ((mode == scene.visualizer || scene.musicWeights[mode] > 0)
                    && AddonGlare.profile(mode, scene.musicVariant(mode)) != null) return;
        }
        addonGlare.release();
    }

    /** A new surface inheriting Gaia needs the complete frame. */
    void warmGaia(boolean inheritedFrame) {
        warmGaia(inheritedFrame, 0);
    }

    void warmGaia(boolean inheritedFrame, long uploadBudgetNs) {
        warmGaia(inheritedFrame, uploadBudgetNs, 256 * 1024);
    }

    void warmGaia(boolean inheritedFrame, long uploadBudgetNs, int stripBytes) {
        if (!needsGaiaWarmup()) return;
        try {
            if (gaia == null) gaia = new GaiaRenderer(this, assets, output);
            gaia.prepare(inheritedFrame, uploadBudgetNs, stripBytes);
        } catch (Exception error) {
            if (gaia != null) gaia.release();
            gaia = null;
            disableVisualizer(WallpaperSettings.MUSIC_GAIA, new IllegalStateException("Could not prepare Earth maps", error));
        }
    }

    private FibreRenderer.Bank fibreBank() throws Exception {
        if (fibreBank == null) fibreBank = FibreRenderer.Bank.load(assets, scene);
        return fibreBank;
    }

    void warmFibreMotion() {
        if (disabledVisualizers[WallpaperSettings.MUSIC_FIBRE]) return;
        try {
            fibreBank();
        } catch (Exception error) {
            disableVisualizer(WallpaperSettings.MUSIC_FIBRE, new IllegalStateException("Could not load Fibre", error));
        }
    }

    void warmCanyon() {
        try {
            prepareMusic(WallpaperSettings.MUSIC_CANYON);
        } catch (RuntimeException error) {
            disableVisualizer(WallpaperSettings.MUSIC_CANYON, error);
        }
    }

    boolean stageCanyon(boolean selected) {
        stagingCanyon = selected && !disabledVisualizers[WallpaperSettings.MUSIC_CANYON];
        if (!stagingCanyon) return true;
        try {
            if (canyon == null) {
                prepareMusic(WallpaperSettings.MUSIC_CANYON);
                return false;
            }
            if (!canyon.stageTargets(waveTarget.width, waveTarget.height)) return false;
            if (transitionTarget == null) {
                transitionTarget = new Target(waveTarget.width, waveTarget.height, opaqueFormat());
                transitionTarget.bind();
                glClear(GL_COLOR_BUFFER_BIT);
                return false;
            }
        } catch (RuntimeException error) {
            disableVisualizer(WallpaperSettings.MUSIC_CANYON, error);
            stagingCanyon = false;
        }
        return true;
    }

    private void prepareMusic(int mode) {
        try {
            if (sceneBlend == null) sceneBlend = program(assets, "fullscreenVertex.vert", "sceneBlend.frag");
            if (mode >= WallpaperSettings.MUSIC_FILAMENTS && effects[mode] == null) {
                effects[mode] = switch (mode) {
                    case WallpaperSettings.MUSIC_FILAMENTS -> new FilamentsRenderer(this, assets);
                    case WallpaperSettings.MUSIC_FIBRE -> new FibreRenderer(this, assets, fibreBank());
                    case WallpaperSettings.MUSIC_ALIEN_CONTACT -> new AlienContactRenderer(this, assets);
                    case WallpaperSettings.MUSIC_ALLSEEING -> PatternRenderer.allseeing(this, assets);
                    case WallpaperSettings.MUSIC_CONSCIOUS_THOUGHT -> new ConsciousThoughtRenderer(this, assets);
                    case WallpaperSettings.MUSIC_MODULAR -> PatternRenderer.modular(this, assets);
                    case WallpaperSettings.MUSIC_ODYSSEY -> new OdysseyRenderer(this, assets);
                    default -> throw new IllegalArgumentException("Unknown visualizer " + mode);
                };
            }
            if (mode == WallpaperSettings.MUSIC_CANYON && canyon == null) {
                if (scene.canyonTerrain == null) scene.canyonTerrain = new CanyonTerrain();
                canyon = new CanyonRenderer(this, assets, scene.canyonTerrain, sceneFormat(), output, eightBitOutput);
                canyon.setQuality(canyonSmoothTerrain, canyonFocusSamples);
            }
            if (addonGlare == null && (mode == WallpaperSettings.MUSIC_GAIA ||
                    (effects[mode] != null && AddonGlare.profile(mode, scene.musicVariant(mode)) != null)))
                addonGlare = new AddonGlare(this, assets, sceneBlend, opaqueFormat());
        } catch (Exception error) {
            throw new IllegalStateException("Could not prepare music visualizer", error);
        }
    }

    private int drawMusic(int mode, float opacity, boolean anotherLayer, float seconds, float[] spectrum) {
        boolean lastOpaqueLayer = opacity >= 1 && !anotherLayer;
        // During a Waves ↔ Canyon fade the ribbon is already composited. Its
        // target is available for Canyon's finish, including at reduced resolution.
        boolean reuseRibbon = mode == WallpaperSettings.MUSIC_CANYON && !anotherLayer
                && !stagingCanyon && !lastOpaqueLayer && waveTarget.format == opaqueFormat();
        if (!reuseRibbon && (!lastOpaqueLayer || mode != WallpaperSettings.MUSIC_CANYON)) {
            // These glare masks carry continuous coverage. Use one format throughout their crossfade.
            boolean coverage = scene.musicWeights[WallpaperSettings.MUSIC_GAIA] > 0
                    || scene.musicWeights[WallpaperSettings.MUSIC_CONSCIOUS_THOUGHT] > 0;
            int format = coverage ? sceneFormat() : opaqueFormat();
            if (transitionTarget == null || transitionTarget.format != format) {
                Target next = new Target(waveTarget.width, waveTarget.height, format);
                dispose(transitionTarget);
                transitionTarget = next;
            }
        }
        prepareMusic(mode);
        int source;
        if (mode == WallpaperSettings.MUSIC_GAIA) {
            float gain = brightness * scene.gaiaFlight.visibility();
            float skyGain = gain * screensaver.background, earthGain = gain * screensaver.wave;
            gaia.draw(scene.gaiaFlight, skyGain, earthGain, transitionTarget);
            if (earthGain > 0) gaia.configureStars(addonGlare.gaiaCompose, scene.gaiaFlight, skyGain, transitionTarget);
            AddonGlare.Profile p = GaiaGlare.SHOTS[scene.gaiaFlight.shotIndex()];
            // The waves are already composited, so their scratch target can hold Gaia's glare resolve.
            source = addonGlare.add(transitionTarget, waveTarget, p, p.level(), p.threshold(),
                    earthGain, output == Output.HDR10 ? AddonGlare.Source.GAIA_HDR
                            : AddonGlare.Source.GAIA).texture;
        } else if (effects[mode] != null) {
            MusicEffect effect = effects[mode];
            int variant = scene.musicVariant(mode), shortSide = Math.min(width, height);
            float background = brightness * screensaver.background, light = brightness * screensaver.wave;
            float sceneLight = MusicEffect.sceneLight(background, light);
            OdysseyRenderer odyssey = effect instanceof OdysseyRenderer renderer ? renderer : null;
            effect.draw(scene, background, sceneLight, shortSide, odyssey == null ? transitionTarget : waveTarget);
            // Only the host advancing the simulation should queue a canvas transfer.
            if (seconds > 0 && sceneLight > 0 && effect instanceof ConsciousThoughtRenderer thought)
                thought.checkpoint(scene, transitionTarget);
            if (odyssey != null) odyssey.distort(waveTarget, transitionTarget, variant);
            AddonGlare.Profile p = AddonGlare.profile(mode, variant);
            if (p != null && sceneLight > 0) {
                float level = p.level(), threshold = p.threshold();
                if (mode == WallpaperSettings.MUSIC_ODYSSEY && scene.odysseyMotion != null)
                    level = scene.odysseyMotion.glareLevel(level);
                if (mode == WallpaperSettings.MUSIC_CONSCIOUS_THOUGHT && scene.consciousFlock != null) {
                    level = scene.consciousFlock.glareLevel(level);
                    threshold += (.183333f - threshold) * scene.consciousFlock.glareAudioWeight();
                }
                glBindVertexArray(fullscreenVao);
                addonGlare.add(transitionTarget, null, p, level, threshold, sceneLight,
                        AddonGlare.Source.forEffect(mode), variant, background);
            }
            if (light < sceneLight) {
                // Fading individual marks changes the colour where they overlap. Mix the
                // finished scene (including glare) with its unlit backdrop instead.
                effect.draw(scene, background, 0, shortSide, waveTarget);
                transitionTarget.bind();
                glBindVertexArray(fullscreenVao);
                glEnable(GL_BLEND);
                blendScene(1 - MusicEffect.foregroundOpacity(background, light));
                if (odyssey != null) odyssey.distort(waveTarget, transitionTarget, variant);
                else {
                    sceneBlend.use();
                    bindTexture(0, GL_TEXTURE_2D, waveTarget.texture);
                    glDrawArrays(GL_TRIANGLES, 0, 3);
                }
                glDisable(GL_BLEND);
            }
            source = transitionTarget.texture;
        } else {
            canyon.resize(waveTarget.width, waveTarget.height);
            canyon.setPreset(canyonGroup, canyonPreset);
            // Finish on the trail grid even when the preset fades to zero feedback.
            // The waves are already composited, so reuse their target when upscaling.
            Target destination = lastOpaqueLayer ? null : (reuseRibbon ? waveTarget : transitionTarget);
            if (destination == null && (waveTarget.width != width || waveTarget.height != height))
                destination = waveTarget;
            source = canyon.draw(scene.frameStamp(), seconds, width, height, brightness * screensaver.background,
                    brightness * screensaver.wave, spectrum, scene.canyonTiltX, scene.canyonPitch(),
                    destination);
        }
        if (lastOpaqueLayer) return source;
        // The first opaque layer of a multi-scene fade needs no full-screen copy.
        if (opacity >= 1 && source == transitionTarget.texture && transitionTarget.format == displayScene.format
                && transitionTarget.width == displayScene.width && transitionTarget.height == displayScene.height) {
            Target spare = displayScene;
            displayScene = transitionTarget;
            transitionTarget = spare;
            return displayScene.texture;
        }
        displayScene.bind();
        glBindVertexArray(fullscreenVao);
        sceneBlend.use();
        bindTexture(0, GL_TEXTURE_2D, source);
        if (opacity < 1) {
            glEnable(GL_BLEND);
            blendScene(opacity);
        }
        glDrawArrays(GL_TRIANGLES, 0, 3);
        glDisable(GL_BLEND);
        return displayScene.texture;
    }

    private static void blendScene(float opacity) {
        // SwiftShader can return white for CONSTANT_ALPHA on RGBA16F. An equal
        // factor on each channel gives the same mix and preserves coverage.
        glBlendColor(opacity, opacity, opacity, opacity);
        glBlendEquation(GL_FUNC_ADD);
        glBlendFuncSeparate(GL_CONSTANT_COLOR, GL_ONE_MINUS_CONSTANT_COLOR, GL_ZERO, GL_ONE);
    }

    private void drawWaves(Target destination) {
        if (wave.musicBlend > 0 && !disabledVisualizers[WallpaperSettings.MUSIC_WAVE]) {
            try {
                drawWaves(destination, wave.musicBlend);
                return;
            } catch (RuntimeException error) {
                disableVisualizer(WallpaperSettings.MUSIC_WAVE, error);
            }
        }
        drawWaves(destination, 0);
    }

    private void disableVisualizer(int mode, RuntimeException error) {
        disabledVisualizers[mode] = true;
        android.util.Log.w("XMBWallpaper", "Visualizer " + mode + " failed; displaying regular waves", error);
    }

    private void drawWaves(Target destination, float musicBlend) {
        updatePan();
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_CULL_FACE);
        glDisable(GL_SCISSOR_TEST);
        glDisable(GL_STENCIL_TEST);
        glColorMask(true, true, true, true);
        // Keep the material, sheet and particles on the same clock sample.
        if (preparedMillis != Long.MIN_VALUE) {
            updateBackgroundMillis(preparedMillis);
            preparedMillis = Long.MIN_VALUE;
        } else {
            updateBackgroundMillis(System.currentTimeMillis());
            clock.sampleProfile(1000);
        }
        if (musicBlend > 0) {
            try {
                if (sceneBlend == null) sceneBlend = program(assets, "fullscreenVertex.vert", "sceneBlend.frag");
            } catch (Exception error) {
                throw new IllegalStateException("Could not prepare Purple Wave glare", error);
            }
            updateMusicBackground();
        }
        float reveal = wave.intro.sparkles;
        boolean opticsChanged = musicBlend != uploadedMusic || (musicBlend < 1 && uploadedOptics != clock.opticsRevision);
        if (opticsChanged || uploadedReveal != reveal) {
            float[] home = clock.particleOptics;
            particleSize[0] = home[0] + (.0464771f - home[0]) * musicBlend;
            glare[0] = home[1] + (.201367f - home[1]) * musicBlend;
            // Opening and music profiles share the far focus and falloff.
            float farMix = reveal == 1 ? musicBlend : 1 - reveal * (1 - musicBlend);
            focus[2] = home[2] + (12.0064f - home[2]) * farMix;
            focus[3] = focus[2] + home[3] + (3.54129f - home[3]) * farMix;
            transparency[1] = uploadedReveal = reveal;
            setParticleOptics(particleProgram);
            setParticleOptics(glareProgram);
            glUniform4fv(glareProgram.location("uGlare"), 1, glare, 0);
        }
        if (opticsChanged) {
            uploadedMusic = musicBlend;
            uploadedOptics = clock.opticsRevision;
            visualizerGlare.profile(clock, uploadedMusic, exactPalette());
            compositeProgram.use();
            setHomeTone(compositeProgram, clock, exactPalette());
            compositeProgram.f("uMusicMix", uploadedMusic);
            waveProgram.use();
            waveProgram.f3("uMaterial", clock.waveFresnel(uploadedMusic),
                    clock.waveBrightness(uploadedMusic), clock.waveMipBias(uploadedMusic));
        }

        waveTarget.bind();
        glClearColor(0, 0, 0, 0);
        glClear(GL_COLOR_BUFFER_BIT);
        clipLiftedFrame(waveTarget);
        additiveBlend();
        waveProgram.use();
        glBindVertexArray(waveVao);
        bindTexture(0, GL_TEXTURE_2D, controlTexture);
        controlData.clear();
        scene.syncHomeProfile(host, clock);
        float[] controls = wave.presentationControls();
        controlData.put(controls).flip();
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, 19, 19, GL_RGBA, GL_FLOAT, controlData);
        bindTexture(1, GL_TEXTURE_2D, waveMaterialTexture);
        glDrawElements(GL_TRIANGLE_STRIP, indexCount, GL_UNSIGNED_SHORT, 0);
        glDisable(GL_SCISSOR_TEST);

        glDisable(GL_BLEND);
        int homeGlow = 0;
        int musicBackdrop = musicTarget != null ? musicTarget.texture : backdropTarget.texture;
        SceneProjection.waveBand(controls, lift, waveTarget.height, waveBand);
        // Purple seeds its glow from the finished backdrop too. Keep its original
        // sampling footprint while culling empty ribbon and FXAA work in portrait.
        purpleBand[0] = waveBand[0];
        purpleBand[1] = waveBand[1];
        SceneProjection.visibleWaveBand(controls, basis, scaleX, uploadedPan, lift,
                waveTarget.width, waveTarget.height, waveBand);
        if (uploadedMusic < 1 && screensaver.wave > 0) {
            glBindVertexArray(fullscreenVao);
            homeGlow = visualizerGlare.homeTexture(waveTarget, backdropTarget.texture, wave.intro.ribbon,
                    scaleX, uploadedPan, Math.min(1, screensaver.background / screensaver.wave), waveBand);
        }
        destination.bind();
        glBindVertexArray(fullscreenVao);
        compositeProgram.use();
        if (uploadedRibbon != wave.intro.ribbon) {
            uploadedRibbon = wave.intro.ribbon;
            compositeProgram.f("uRibbon", uploadedRibbon);
        }
        float waveBrightness = scene.waveBrightness(brightness, musicBlend);
        if (waveBrightness != uploadedBrightness) {
            compositeProgram.f("uBrightness", waveBrightness);
            uploadedBrightness = waveBrightness;
        }
        compositeProgram.i("uHomeGlowEnabled", homeGlow == 0 ? 0 : 1);
        if (uploadedDimBackground != screensaver.background || uploadedDimWave != screensaver.wave) {
            compositeProgram.f2("uIdleBrightness", screensaver.background, screensaver.wave);
            uploadedDimBackground = screensaver.background;
            uploadedDimWave = screensaver.wave;
        }
        bindTexture(0, GL_TEXTURE_2D, waveTarget.texture);
        bindTexture(1, GL_TEXTURE_2D, backdropTarget.texture);
        bindTexture(3, GL_TEXTURE_2D, musicBackdrop);
        bindTexture(4, GL_TEXTURE_2D, homeGlow == 0 ? waveMaterialTexture : homeGlow);
        compositeProgram.f2("uTexel", 1f / waveTarget.width, 1f / waveTarget.height);
        compositeProgram.f2("uBand", waveBand[0], waveBand[1]);
        glDrawArrays(GL_TRIANGLES, 0, 3);

        if (uploadedMusic > 0 && screensaver.wave > 0) {
            visualizerGlare.add(destination, sceneBlend, .18f * uploadedMusic * screensaver.purpleGlareScale(),
                    waveBrightness * Math.max(screensaver.background, screensaver.wave), purpleBand);
        }

        int count = Math.min(particleLimit, particles.instanceCount);
        if (count > 0 && screensaver.sparkles > 0 && reveal > 0) {
            if (particles.revision != uploadedParticleRevision || count != uploadedParticleCount) {
                particleData.clear();
                particleData.put(particles.instances, 0, count * 8).flip();
                glBindBuffer(GL_ARRAY_BUFFER, instanceBuffer);
                glBufferSubData(GL_ARRAY_BUFFER, 0, count * 32, particleData);
                birthData.clear();
                birthData.put(particles.birthHeights, 0, count).flip();
                glBindBuffer(GL_ARRAY_BUFFER, birthBuffer);
                glBufferSubData(GL_ARRAY_BUFFER, 0, count * 4, birthData);
                uploadedParticleRevision = particles.revision;
                uploadedParticleCount = count;
            }
            clipLiftedFrame(destination);
            additiveBlend();
            glBindVertexArray(particleVao);
            bindTexture(1, GL_TEXTURE_2D, iridescentTexture);
            float sparkleGain = waveBrightness * screensaver.sparkles;
            particleProgram.use();
            if (uploadedSparkleGain != sparkleGain) particleProgram.f("uGamma", sparkleGain);
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, count);
            glareProgram.use();
            if (uploadedSparkleGain != sparkleGain) glareProgram.f("uGamma", sparkleGain);
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, count);
            glDisable(GL_SCISSOR_TEST);
            uploadedSparkleGain = sparkleGain;
        }
        glDisable(GL_BLEND);
        glBindVertexArray(0);
    }

    private void clipLiftedFrame(Target target) {
        int rows = SceneProjection.frameRowOffset(target.height, lift);
        if (rows == 0) return;
        // The position slider moves the visible wave and sparkle frame together.
        glEnable(GL_SCISSOR_TEST);
        glScissor(0, Math.max(0, rows), target.width, target.height - Math.abs(rows));
    }

    void updateMusicBackground() {
        if (musicDayTime == clock.dayTime) return;
        if (musicProgram == null) try {
            musicProgram = program(assets, "fullscreenVertex.vert", "musicBackground.frag");
        } catch (Exception error) {
            throw new IllegalStateException("Could not prepare Purple Wave background", error);
        }
        if (musicTarget == null) musicTarget = targetWithFallback(64, 32, GL_RGBA16F);
        musicTarget.bind();
        glDisable(GL_BLEND);
        glBindVertexArray(fullscreenVao);
        musicProgram.use();
        musicProgram.f("_Alpha", 1);
        musicProgram.f("_DayTime", clock.dayTime);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        musicDayTime = clock.dayTime;
    }

    private void updateClock(long second) {
        boolean cached = clockSecond != Long.MIN_VALUE;
        if (second == clockSecond || (cached && colourMonth != 0 && timeMode != 0)) return;
        long previousSecond = clockSecond;
        clockSecond = second;
        float previousMonth = clock.layers[0], previousBlend = clock.monthTime;
        clock.update(second * 1000, TimeZone.getDefault(), colourMonth, timeMode,
                cached && second == previousSecond + 1);
        boolean seasonChanged = previousMonth != clock.layers[0] || previousBlend != clock.monthTime;
        if (calendarFadeSecond != Long.MIN_VALUE) {
            // Complete the fade even when the light is fixed and only the date advanced.
            calendarFadeSecond = Long.MIN_VALUE;
            backdropDirty = true;
        }
        // Only bridge consecutive clock ticks with a rendered starting colour.
        // On startup, setting changes and resume after a gap, draw the endpoint.
        if (cached && !backdropDirty && colourMonth == 0 && seasonChanged && second == previousSecond + 1)
            calendarFadeSecond = second;
        if (cached && timeMode != 0 && !seasonChanged) return;
        if (exactPalette()) {
            float daylight = SystemPalette.daylight(clock.nightDayBlend);
            if (cached && daylight == cachedDaylight) return;
            cachedDaylight = daylight;
        }
        backdropDirty = true;
    }

    void updateBackground(long second) { updateBackgroundMillis(second * 1000); }

    void updateBackgroundMillis(long millis) {
        long second = Math.floorDiv(millis, 1000L);
        updateClock(second);
        boolean fading = calendarFadeSecond == second;
        if (!backdropDirty && !fading) return;
        if (fading && backdropDirty) {
            // Keep the last 64x32 image fixed throughout the one-second transition.
            Target next = calendarSnapshot;
            if (next == null) next = new Target(64, 32, monthlyTarget.format);
            calendarSnapshot = monthlyTarget;
            monthlyTarget = next;
        }
        backdropDirty = false;
        monthlyTarget.bind();
        glDisable(GL_BLEND);
        glBindVertexArray(fullscreenVao);
        if (exactPalette()) {
            SystemPalette palette = colourMonth == WallpaperSettings.COLOUR_CUSTOM ? customPalette : systemPalette;
            systemProgram.use();
            glUniform3fv(systemProgram.location("uPalette"), 3, palette.linear, 0);
            systemProgram.f("uDaylight", cachedDaylight);
        } else {
            monthlyProgram.use();
            bindTexture(0, GL_TEXTURE_2D_ARRAY, monthlyTexture);
            monthlyProgram.i("uTextures", 0);
            glUniform1fv(monthlyProgram.location("uLayers"), 4, clock.layers, 0);
            monthlyProgram.f("_DayTime", clock.dayTime);
            monthlyProgram.f("_NightTime", clock.nightTime);
            monthlyProgram.f("_MonthTime", clock.monthTime);
            monthlyProgram.f("_NightDayBlend", clock.nightDayBlend);
            monthlyProgram.f("_NightBrightness", .4860590100288391f);
            float alpha = 1;
            if (fading) {
                glBindFramebuffer(GL_READ_FRAMEBUFFER, calendarSnapshot.framebuffer);
                glBlitFramebuffer(0, 0, 64, 32, 0, 0, 64, 32, GL_COLOR_BUFFER_BIT, GL_NEAREST);
                glEnable(GL_BLEND);
                glBlendEquation(GL_FUNC_ADD);
                glBlendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ZERO, GL_ONE);
                float t = (millis - second * 1000) * .001f;
                alpha = t * t * (3 - 2 * t);
            }
            monthlyProgram.f("_Alpha", alpha);
        }
        glDrawArrays(GL_TRIANGLES, 0, 3);
        if (fading) glDisable(GL_BLEND);

        backdropTarget.bind();
        backdropProgram.use();
        bindTexture(0, GL_TEXTURE_2D, monthlyTarget.texture);
        backdropProgram.i("uMonthly", 0);
        backdropProgram.f("uCacheLevels", backdropTarget.format == GL_RGBA16F ? 0 : 1023);
        glDrawArrays(GL_TRIANGLES, 0, 3);
    }

    private void prepareWaveMaterial(JSONObject reference) throws Exception {
        float[] derivative = new float[32];
        JSONArray b = reference.getJSONArray("basis"), d = reference.getJSONArray("derivative");
        for (int j = 0; j < 8; j++) for (int k = 0; k < 4; k++) {
            basis[j * 4 + k] = (float) b.getDouble(j * 64 + k);
            derivative[j * 4 + k] = (float) d.getDouble(j * 64 + k);
        }
        waveProgram.use();
        glUniform4fv(waveProgram.location("uBasis"), 8, basis, 0);
        glUniform4fv(waveProgram.location("uDerivative"), 8, derivative, 0);
        waveProgram.i("uControls", 0);
        waveProgram.i("uWaveMaterial", 1);
        waveProgram.i("uGrid", grid);
        compositeProgram.use();
        compositeProgram.f("uRibbon", 1);
        compositeProgram.i("uFixedWave", sceneFormat() == GL_RGBA8 ? 1 : 0);
        compositeProgram.i("uScene", 0);
        compositeProgram.i("uMusicBackdrop", 3);
        compositeProgram.i("uHomeGlow", 4);
        compositeProgram.i("uBackdrop", 1);
        compositeProgram.i("uHdr", output == Output.HDR10 ? 1 : 0);
        compositeProgram.f("uBrightness", 1);
        compositeProgram.f2("uIdleBrightness", 1, 1);
        compositeProgram.f("uSoftness", 1.5f);
        compositeProgram.i("uFilter", fxaa ? 1 : 0);
        compositeProgram.f3("uTuning", .0078125f, .0833333f, .75f);
    }

    private void prepareParticleMaterial(JSONObject reference) throws Exception {
        JSONObject m = reference.getJSONObject("particleMaterial");
        ByteBuffer params = ByteBuffer.wrap(jsonBytes(reference.getJSONArray("particleParams"))).order(ByteOrder.BIG_ENDIAN);
        Map<String, float[]> values = new HashMap<>();
        values.put("uLifeBoundsMin", new float[]{params.getFloat(0x800), params.getFloat(0x804), params.getFloat(0x808), 0});
        values.put("uLifeBoundsMax", new float[]{params.getFloat(0x810), params.getFloat(0x814), params.getFloat(0x818), 0});
        float[] projection = new float[16];
        JSONArray source = reference.getJSONArray("viewProjection");
        for (int i = 0; i < 4; i++) for (int j = 0; j < 4; j++) projection[i * 4 + j] = (float) source.getDouble(j * 4 + i);
        values.put("uModelviewProjection", projection);
        values.put("uModelview", new float[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, -2, 0, 0, 0, 1});
        values.put("uLightPack", new float[]{0, number(m,"spot pos x"), number(m,"spot attn x"), number(m,"lambert coeff"), 0, number(m,"spot pos y"), number(m,"spot attn y"), number(m,"specular coeff"), 2, number(m,"spot pos z"), number(m,"spot attn z"), number(m,"exposure"), 0, number(m,"specular power"), 0, number(m,"color_control")});
        values.put("uParticleSize", new float[]{number(m,"size middle"), number(m,"size near"), number(m,"size far"), 0});
        values.put("uFocus", new float[]{number(m,"near focus"), number(m,"near focus") + number(m,"near focus_dist"), number(m,"far focus"), number(m,"far focus") + number(m,"far focus_dist")});
        values.put("uFocusCurves", new float[]{number(m,"near focus_pow"), number(m,"far focus_pow"), .9250245094299316f, 0});
        values.put("uFrontFacingQuaternion", new float[]{0, 0, 0, 1});
        values.put("uTransparency", new float[]{number(m,"fresnel"), number(m,"global alpha"), 0, 0});
        values.put("uNearControl", new float[]{number(m,"size align"), number(m,"near fuzziness"), number(m,"near align"), 0});
        values.put("uDarkness", new float[]{number(m,"near darkness"), number(m,"far darkness"), 0, 0});
        values.put("uGlare", new float[]{number(m,"glare"), number(m,"glare scale"), number(m,"glare p1"), number(m,"glare p2")});
        values.put("uColor", new float[]{1, 1, 1, 0});
        JSONObject optics = reference.optJSONObject("optics");
        if (optics != null) {
            JSONObject uniforms = optics.getJSONObject("uniforms");
            for (Iterator<String> keys = uniforms.keys(); keys.hasNext();) {
                String key = keys.next();
                JSONArray array = uniforms.optJSONArray(key);
                if (array == null) continue;
                float[] data = new float[array.length()];
                for (int i = 0; i < data.length; i++) data[i] = (float) array.getDouble(i);
                values.put(key, data);
            }
        }
        System.arraycopy(values.get("uModelviewProjection"), 0, originalProjection, 0, 16);
        focus = values.get("uFocus");
        particleSize = values.get("uParticleSize");
        glare = values.get("uGlare");
        transparency = values.get("uTransparency");
        for (Program program : new Program[]{particleProgram, glareProgram}) {
            program.use();
            for (Map.Entry<String, float[]> uniform : values.entrySet()) {
                if (uniform.getKey().equals("uModelviewProjection")) continue;
                float[] data = uniform.getValue();
                glUniform4fv(program.location(uniform.getKey()), data.length / 4, data, 0);
            }
            program.f("uIridescentExponent", number(m, "iridescent exp"));
            program.f("uGamma", 1);
            program.i("uAmbientEnabled", 0);
            program.i("uAmbient", 2);
            program.i("uIridescent", 1);
        }
    }

    private void setParticleOptics(Program program) {
        program.use();
        glUniform4fv(program.location("uTransparency"), 1, transparency, 0);
        glUniform4fv(program.location("uFocus"), 1, focus, 0);
        glUniform4fv(program.location("uParticleSize"), 1, particleSize, 0);
    }

    // The RSX draws strips 16 cells wide, reusing vertices from the previous row.
    static short[] meshIndices(int grid) {
        int cells = grid - 1, strips = (cells + 15) / 16;
        short[] indices = new short[cells * (2 * cells + 3 * strips)];
        int at = 0;
        for (int left = 0; left < cells; left += 16) {
            int end = Math.min(left + 16, cells);
            for (int row = 0; row < cells; row++) {
                for (int x = left; x <= end; x++) {
                    int vertex = row * grid + x;
                    indices[at++] = (short) vertex;
                    indices[at++] = (short) (vertex + grid);
                }
                indices[at++] = (short) 0xffff;
            }
        }
        return indices;
    }

    private void createMesh() {
        short[] indices = meshIndices(grid);
        indexCount = indices.length;
        glEnable(GL_PRIMITIVE_RESTART_FIXED_INDEX);
        if (waveVao == 0) { waveVao = vao(); indexBuffer = buffer(); }
        glBindVertexArray(waveVao);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, indexBuffer);
        ShortBuffer data = ByteBuffer.allocateDirect(indices.length * 2).order(ByteOrder.nativeOrder()).asShortBuffer();
        data.put(indices).flip();
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, indices.length * 2, data, GL_STATIC_DRAW);
        glBindVertexArray(0);
    }

    private void createParticles() {
        particleVao = vao();
        glBindVertexArray(particleVao);
        instanceBuffer = buffer();
        glBindBuffer(GL_ARRAY_BUFFER, instanceBuffer);
        glBufferData(GL_ARRAY_BUFFER, particles.instances.length * 4, null, GL_DYNAMIC_DRAW);
        for (int i = 0; i < 2; i++) {
            glEnableVertexAttribArray(i);
            glVertexAttribPointer(i, 4, GL_FLOAT, false, 32, i * 16);
            glVertexAttribDivisor(i, 1);
        }
        birthBuffer = buffer();
        glBindBuffer(GL_ARRAY_BUFFER, birthBuffer);
        glBufferData(GL_ARRAY_BUFFER, particles.birthHeights.length * 4, null, GL_DYNAMIC_DRAW);
        glEnableVertexAttribArray(3);
        glVertexAttribPointer(3, 1, GL_FLOAT, false, 4, 0);
        glVertexAttribDivisor(3, 1);
        glBindBuffer(GL_ARRAY_BUFFER, buffer());
        FloatBuffer corners = floats(8);
        corners.put(new float[]{0, 0, 1, 0, 0, 1, 1, 1}).flip();
        glBufferData(GL_ARRAY_BUFFER, 32, corners, GL_STATIC_DRAW);
        glEnableVertexAttribArray(2);
        glVertexAttribPointer(2, 2, GL_FLOAT, false, 8, 0);
        glVertexAttribDivisor(2, 0);
        glBindVertexArray(0);
    }

    private int uploadIridescence(JSONObject image) throws Exception {
        int width = image.getInt("width"), height = image.getInt("height");
        ByteBuffer pixels = iridescencePixels(width, height, image.getJSONArray("rgba"));
        int id = texture(GL_TEXTURE_2D);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
        filtering(GL_TEXTURE_2D, GL_LINEAR);
        return id;
    }

    static ByteBuffer iridescencePixels(int width, int height, JSONArray rgba) throws Exception {
        if (width <= 0 || height <= 0 || 4L * width * height != rgba.length())
            throw new IllegalStateException("Invalid iridescence texture");
        // The export is top-down. Both sparkle passes use the RSX row order and positive view-normal Y.
        byte[] source = jsonBytes(rgba);
        ByteBuffer pixels = ByteBuffer.allocateDirect(source.length);
        int stride = width * 4;
        for (int row = height - 1; row >= 0; row--) pixels.put(source, row * stride, stride);
        pixels.flip();
        return pixels;
    }

    private static void additiveBlend() {
        glEnable(GL_BLEND);
        glBlendEquationSeparate(GL_FUNC_ADD, GL_FUNC_ADD);
        glBlendFuncSeparate(GL_ONE, GL_ONE, GL_ONE, GL_ONE);
    }

    private static void bindTexture(int unit, int target, int name) {
        glActiveTexture(GL_TEXTURE0 + unit);
        glBindTexture(target, name);
    }

    private int texture(int target) {
        int[] name = new int[1];
        glGenTextures(1, name, 0);
        textures.add(name[0]);
        glBindTexture(target, name[0]);
        return name[0];
    }

    private int buffer() {
        int[] name = new int[1];
        glGenBuffers(1, name, 0);
        buffers.add(name[0]);
        return name[0];
    }

    private int vao() {
        int[] name = new int[1];
        glGenVertexArrays(1, name, 0);
        vaos.add(name[0]);
        return name[0];
    }

    private static void filtering(int target, int filter) {
        glTexParameteri(target, GL_TEXTURE_MIN_FILTER, filter);
        glTexParameteri(target, GL_TEXTURE_MAG_FILTER, filter);
        glTexParameteri(target, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(target, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    }

    private Target targetWithFallback(int width, int height, int preferred) {
        try { return new Target(width, height, preferred); }
        catch (IllegalStateException error) {
            Log.w("XmbWallpaper", "Using RGBA8 render target", error);
            return new Target(width, height, GL_RGBA8);
        }
    }

    static final class Target {
        final int width, height, format;
        int texture, framebuffer;
        Target(int width, int height, int format) {
            this.width = width; this.height = height; this.format = format;
            int[] name = new int[1];
            try {
                glGenTextures(1, name, 0); texture = name[0];
                glBindTexture(GL_TEXTURE_2D, texture);
                glTexStorage2D(GL_TEXTURE_2D, 1, format, width, height);
                filtering(GL_TEXTURE_2D, GL_LINEAR);
                glGenFramebuffers(1, name, 0); framebuffer = name[0];
                glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);
                glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
                int status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
                check("Render target");
                if (status != GL_FRAMEBUFFER_COMPLETE) throw new IllegalStateException("Incomplete framebuffer: " + status);
            } catch (RuntimeException error) { dispose(this); throw error; }
            finally { glBindFramebuffer(GL_FRAMEBUFFER, 0); }
        }
        void bind() { glBindFramebuffer(GL_FRAMEBUFFER, framebuffer); glViewport(0, 0, width, height); }
    }

    static void dispose(Target target) {
        if (target == null) return;
        int[] name = {target.framebuffer};
        glDeleteFramebuffers(1, name, 0);
        name[0] = target.texture;
        glDeleteTextures(1, name, 0);
        target.framebuffer = target.texture = 0;
    }

    public void release() {
        if (released) return;
        released = true;
        if (canyon != null) canyon.release();
        if (gaia != null) gaia.release();
        for (MusicEffect effect : effects) if (effect != null) effect.release();
        if (visualizerGlare != null) visualizerGlare.release();
        if (addonGlare != null) addonGlare.release();
        dispose(displayScene);
        dispose(transitionTarget);
        dispose(musicTarget);
        dispose(calendarSnapshot);
        dispose(waveTarget); dispose(monthlyTarget); dispose(backdropTarget);
        int[] name = new int[1];
        for (int id : textures) { name[0] = id; glDeleteTextures(1, name, 0); }
        for (int id : buffers) { name[0] = id; glDeleteBuffers(1, name, 0); }
        for (int id : vaos) { name[0] = id; glDeleteVertexArrays(1, name, 0); }
        for (Program program : programs) glDeleteProgram(program.id);
        for (int id : prelinked.values()) glDeleteProgram(id);
        prelinked.clear();
        textures.clear(); buffers.clear(); vaos.clear(); programs.clear();
    }

    Program program(AssetManager assets, String vertex, String fragment) throws Exception {
        return program(assets, vertex, fragment, false);
    }

    private record ProgramBinary(int format, ByteBuffer code) {}
    private static volatile ProgramBinary gaiaBinary;

    Program gaiaProgram() throws Exception {
        return program(assets, "gaiaVertex.vert", "gaiaFragment.frag", true);
    }

    // ANGLE can link on its compiler threads. Only consume completed programs here.
    final Map<String, Integer> prelinked = new HashMap<>();

    private Program program(AssetManager assets, String vertex, String fragment, boolean cacheGaia) throws Exception {
        if (!prelinked.isEmpty()) {
            Integer linked = prelinked.remove(vertex + "/" + fragment);
            if (linked != null) return ownProgram(linked);
        }
        int vs = 0, fs = 0, id = 0;
        try {
            id = glCreateProgram();
            int[] status = new int[1];
            ProgramBinary saved = cacheGaia ? gaiaBinary : null;
            if (saved != null) {
                glProgramBinary(id, saved.format(), saved.code(), saved.code().remaining());
                glGetProgramiv(id, GL_LINK_STATUS, status, 0);
                if (status[0] != 0) return ownProgram(id);
                // A different GL implementation may reject the previous context's format.
                glGetError();
            }
            vs = shader(GL_VERTEX_SHADER, shaderSource(assets, vertex, "waveFrame.glsl"));
            fs = shader(GL_FRAGMENT_SHADER, shaderSource(assets, fragment, "displayColour.glsl", "glareSample.glsl"));
            if (cacheGaia) glProgramParameteri(id, GL_PROGRAM_BINARY_RETRIEVABLE_HINT, GL_TRUE);
            glAttachShader(id, vs); glAttachShader(id, fs); glLinkProgram(id);
            glGetProgramiv(id, GL_LINK_STATUS, status, 0);
            if (status[0] == 0) throw new IllegalStateException(vertex + ": " + glGetProgramInfoLog(id));
            if (cacheGaia) {
                glGetProgramiv(id, GL_PROGRAM_BINARY_LENGTH, status, 0);
                if (status[0] > 0) {
                    ByteBuffer code = ByteBuffer.allocateDirect(status[0]);
                    int[] format = new int[1];
                    glGetProgramBinary(id, code.capacity(), status, 0, format, 0, code);
                    if (glGetError() == GL_NO_ERROR && status[0] > 0) {
                        code.limit(status[0]);
                        gaiaBinary = new ProgramBinary(format[0], code.asReadOnlyBuffer());
                    }
                }
            }
            return ownProgram(id);
        } catch (Exception error) { if (id != 0) glDeleteProgram(id); throw error; }
        finally { if (vs != 0) glDeleteShader(vs); if (fs != 0) glDeleteShader(fs); }
    }

    static String shaderSource(AssetManager assets, String file, String... includes) throws Exception {
        String source = new String(read(assets, "shaders/" + file), StandardCharsets.UTF_8);
        for (String include : includes) source = expandInclude(assets, source, include);
        // Shared by the Android loader and the desktop prelinker.
        source = expandInclude(assets, source, "waveFrame.glsl");
        source = expandInclude(assets, source, "homeLight.glsl");
        return expandInclude(assets, source, "gaiaStars.glsl");
    }

    private static String expandInclude(AssetManager assets, String source, String include) throws Exception {
        String directive = "#include \"" + include + "\"";
        if (!source.contains(directive)) return source;
        return source.replace(directive, new String(read(assets, "shaders/" + include), StandardCharsets.UTF_8));
    }

    private Program ownProgram(int id) {
        Program program = new Program(id);
        programs.add(program);
        return program;
    }

    private static int shader(int type, String source) {
        int id = glCreateShader(type);
        glShaderSource(id, source); glCompileShader(id);
        int[] status = new int[1];
        glGetShaderiv(id, GL_COMPILE_STATUS, status, 0);
        if (status[0] == 0) {
            String message = glGetShaderInfoLog(id);
            glDeleteShader(id);
            throw new IllegalStateException("Shader compilation: " + message);
        }
        return id;
    }

    static final class Program {
        final int id;
        final HashMap<String, Integer> uniforms = new HashMap<>();
        Program(int id) { this.id = id; }
        void use() { glUseProgram(id); }
        int location(String name) {
            Integer location = uniforms.get(name);
            if (location == null) { location = glGetUniformLocation(id, name); uniforms.put(name, location); }
            return location;
        }
        void i(String name, int value) { glUniform1i(location(name), value); }
        void f(String name, float value) { glUniform1f(location(name), value); }
        void f2(String name, float x, float y) { glUniform2f(location(name), x, y); }
        void f3(String name, float x, float y, float z) { glUniform3f(location(name), x, y, z); }
        void f4(String name, float x, float y, float z, float w) { glUniform4f(location(name), x, y, z, w); }
    }

    private static void check(String operation) {
        int error = glGetError();
        if (error == GL_NO_ERROR) return;
        while (glGetError() != GL_NO_ERROR) { /* Drain errors before a format retry. */ }
        throw new IllegalStateException(operation + ": GLES error 0x" + Integer.toHexString(error));
    }

    private static float number(JSONObject object, String key) throws Exception { return (float) object.getDouble(key); }
    private static FloatBuffer floats(int count) { return ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder()).asFloatBuffer(); }
    private static ByteBuffer bytes(byte[] values) { ByteBuffer result = ByteBuffer.allocateDirect(values.length); result.put(values).flip(); return result; }
    private static byte[] jsonBytes(JSONArray values) throws Exception {
        byte[] result = new byte[values.length()];
        for (int i = 0; i < result.length; i++) result[i] = (byte) values.getInt(i);
        return result;
    }
    static byte[] read(AssetManager assets, String name) throws Exception {
        try (InputStream input = assets.open(name); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[16384];
            for (int count; (count = input.read(buffer)) >= 0;) output.write(buffer, 0, count);
            return output.toByteArray();
        }
    }
}
