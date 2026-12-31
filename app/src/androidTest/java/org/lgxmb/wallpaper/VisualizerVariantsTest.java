// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.Context;
import android.content.SharedPreferences;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.util.Log;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.GregorianCalendar;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import static android.opengl.EGL14.*;
import static android.opengl.GLES30.*;
import static org.junit.Assert.*;

/** Exercise the packaged shader, assets, scene dispatch and output stage for each numbered visualizer. */
public final class VisualizerVariantsTest {
    private static final int SHORT = 144, LONG = 256;
    private static final int CANYON_WIDTH = 1024; // Exercise downsampling at both focus qualities.

    private static final String FILE = "numbered-visualizer-test";
    private final Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final SharedPreferences prefs = app.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    private EGLDisplay display;
    private EGLContext context;
    private EGLSurface surface;

    @Before public void createSurface() {
        display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
        int[] result = new int[2];
        assertTrue(eglInitialize(display, result, 0, result, 1));
        EGLConfig[] config = new EGLConfig[1];
        int[] attributes = {EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE, 0x40,
                EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8, EGL_NONE};
        assertTrue(eglChooseConfig(display, attributes, 0, config, 0, 1, result, 0));
        assertEquals(1, result[0]);
        context = eglCreateContext(display, config[0], EGL_NO_CONTEXT,
                new int[]{EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE}, 0);
        surface = eglCreatePbufferSurface(display, config[0],
                new int[]{EGL_WIDTH, CANYON_WIDTH, EGL_HEIGHT, LONG, EGL_NONE}, 0);
        assertTrue(eglMakeCurrent(display, surface, surface, context));
    }

    @After public void closeSurface() {
        eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        eglDestroySurface(display, surface);
        eglDestroyContext(display, context);
        eglTerminate(display);
        app.deleteSharedPreferences(FILE);
    }

    @Test public void wideWavesShowTheStockCentreAndBothStockEdges() throws Exception {
        int stockWidth = 288, wideWidth = 352, height = 162;
        // A zero frame delta doesn't stop the wall clock from changing the wave geometry.
        prefs.edit().putInt(WallpaperSettings.TIME_MODE, 1).apply();
        WaveScene scene = new WaveScene();
        WaveRenderer renderer = new WaveRenderer(app, scene, WaveRenderer.Output.SRGB, true);
        try {
            scene.activate(renderer, WaveScene.Host.FULLSCREEN);
            long time = 0;
            float[] levels = new float[MusicBands.SNAPSHOT_SIZE];
            for (int mode : new int[]{WallpaperSettings.MUSIC_OFF, WallpaperSettings.MUSIC_WAVE}) {
                select(renderer, scene, mode, 0);
                for (int i = 0; i < 100; i++) scene.advance(renderer, time += 16_666_667L, null, time, levels);
                byte[] stock = ribbonPixels(renderer, stockWidth, height, levels);
                byte[] wider = ribbonPixels(renderer, wideWidth, height, levels);
                for (int band = 0; band < 3; band++) {
                    long error = 0, energy = 0;
                    for (int x = 0; x < stockWidth; x++) {
                        int wideX;
                        if (band == 1) {
                            if (Math.abs(x + .5 - stockWidth / 2) > stockWidth * .10) continue;
                            wideX = x + (wideWidth - stockWidth) / 2;
                        } else {
                            int edgeX = band == 0 ? x : stockWidth - 1 - x;
                            // At 11:9 width expansion, each 9 outer source pixels span 13 output pixels.
                            // These pixel centres coincide exactly, including samples near both endpoints.
                            if (edgeX >= stockWidth / 8 || edgeX % 9 != 4) continue;
                            int wideEdgeX = edgeX / 9 * 13 + 6;
                            wideX = band == 0 ? wideEdgeX : wideWidth - 1 - wideEdgeX;
                        }
                        for (int y = 0; y < height; y++) {
                            for (int c = 0; c < 4; c++) {
                                int expected = stock[4 * (y * stockWidth + x) + c] & 255;
                                int actual = wider[4 * (y * wideWidth + wideX) + c] & 255;
                                energy += expected;
                                error += Math.abs(expected - actual);
                            }
                        }
                    }
                    assertTrue("Stock ribbon in mode " + mode + ", band " + band + ", error " + error
                            + " over " + energy, energy > 255 && error < energy * .04);
                }
            }
        } finally {
            renderer.release();
        }
    }

    @Test public void oversizedWindowFitsCompositionAndWaveTextures() throws Exception {
        int[] limit = new int[1];
        glGetIntegerv(GL_MAX_TEXTURE_SIZE, limit, 0);
        int width = limit[0] + limit[0] / 2;
        WaveRenderer renderer = new WaveRenderer(app, new WaveScene(), WaveRenderer.Output.SRGB, true);
        try {
            // A shallow surface exercises the hardware limit with small allocations.
            renderer.surfaceChanged(width, 24);
            Field composition = WaveRenderer.class.getDeclaredField("displayScene");
            Field wave = WaveRenderer.class.getDeclaredField("waveTarget");
            composition.setAccessible(true);
            wave.setAccessible(true);
            WaveRenderer.Target scene = (WaveRenderer.Target) composition.get(renderer);
            assertEquals(limit[0], scene.width);
            assertEquals(16, scene.height);
            WaveRenderer.Target full = (WaveRenderer.Target) wave.get(renderer);
            assertEquals(scene.width, full.width);
            assertEquals(scene.height, full.height);
            prefs.edit().putInt(WallpaperSettings.RESOLUTION, 50).apply();
            renderer.applySettings(WallpaperSettings.read(prefs));
            assertSame(scene, composition.get(renderer));
            WaveRenderer.Target half = (WaveRenderer.Target) wave.get(renderer);
            assertEquals(width / 2, half.width);
            assertEquals(12, half.height);
        } finally {
            renderer.release();
        }
    }

    @Test public void movingTheWaveCannotRevealRowsOutsideTheStockFrame() throws Exception {
        int width = 320, height = 180;
        prefs.edit().putInt(WallpaperSettings.TIME_MODE, 1).apply();
        WaveScene scene = new WaveScene();
        WaveRenderer renderer = new WaveRenderer(app, scene, WaveRenderer.Output.SRGB, true);
        try {
            select(renderer, scene, WallpaperSettings.MUSIC_OFF, 0);
            // Apply the lighting profile before placing the fold so it can't rebuild the controls.
            renderer.surfaceChanged(width, height);
            renderer.syncSceneInputs();
            float[] controls = scene.wave.controls, original = controls.clone();
            for (int direction : new int[]{-1, 1}) {
                // Place a real fold across the source viewport boundary before moving the camera.
                for (int i = 0; i < controls.length; i += 4) {
                    controls[i + 1] = original[i + 1] + direction * original[i + 3];
                }
                prefs.edit().putInt(WallpaperSettings.WAVE_POSITION, 50).apply();
                renderer.applySettings(WallpaperSettings.read(prefs));
                byte[] stock = ribbonPixels(renderer, width, height, null);
                int shift = -direction * 54;
                prefs.edit().putInt(WallpaperSettings.WAVE_POSITION, direction > 0 ? 80 : 20).apply();
                renderer.applySettings(WallpaperSettings.read(prefs));
                byte[] moved = ribbonPixels(renderer, width, height, null);
                long error = 0, energy = 0;
                for (int y = 0; y < height; y++) {
                    int sourceY = y - shift;
                    for (int x = 0; x < width; x++) {
                        int actual = moved[4 * (y * width + x) + 3] & 255;
                        if (sourceY < 0 || sourceY >= height) {
                            assertEquals("Outside the stock frame", 0, actual);
                        } else {
                            int expected = stock[4 * (sourceY * width + x) + 3] & 255;
                            error += Math.abs(expected - actual);
                            energy += expected;
                        }
                    }
                }
                assertTrue("Stock wave shift " + shift + ", error " + error + " over " + energy,
                        energy > 255 && error < energy * .01);
            }
        } finally {
            renderer.release();
        }
    }

    private static byte[] ribbonPixels(WaveRenderer renderer, int width, int height, float[] levels) throws Exception {
        renderer.surfaceChanged(width, height);
        renderer.drawFrame(0, 0, levels);
        Field field = WaveRenderer.class.getDeclaredField("waveTarget");
        field.setAccessible(true);
        return targetPixels((WaveRenderer.Target) field.get(renderer), width, height);
    }

    private static byte[] targetPixels(WaveRenderer.Target target, int width, int height) {
        glBindFramebuffer(GL_READ_FRAMEBUFFER, target.framebuffer);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, 0);
        glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GL_COLOR_BUFFER_BIT, GL_NEAREST);
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        return pixels(width, height);
    }

    @Test public void paletteBackdropRedrawsOnlyWhenItsInputsChange() {
        WaveRenderer renderer = new WaveRenderer(app, new WaveScene(), WaveRenderer.Output.SRGB, true);
        long noon = new GregorianCalendar(2026, Calendar.JANUARY, 15, 12, 0).getTimeInMillis() / 1000;
        long dusk = noon + 7 * 3600;
        int[] query = new int[1];
        glGenQueries(1, query, 0);
        try {
            for (int mode : new int[]{WallpaperSettings.COLOUR_SYSTEM, WallpaperSettings.COLOUR_CUSTOM}) {
                prefs.edit().putInt(WallpaperSettings.COLOUR_MONTH, mode).apply();
                renderer.applySettings(WallpaperSettings.read(prefs));
                assertTrue("First frame", backdropDrawn(renderer, noon, query[0]));
                assertFalse("Steady daylight", backdropDrawn(renderer, noon + 1, query[0]));
                if (mode == WallpaperSettings.COLOUR_SYSTEM) {
                    renderer.setSystemColours(0xffcc3355, 0xff225588, 0xff445566);
                } else {
                    prefs.edit().putInt(WallpaperSettings.CUSTOM_PRIMARY, 0xffcc3355).apply();
                    renderer.applySettings(WallpaperSettings.read(prefs));
                }
                assertTrue("Palette edit in the same second", backdropDrawn(renderer, noon + 1, query[0]));
                assertFalse("Recolored backdrop is cached", backdropDrawn(renderer, noon + 2, query[0]));
                assertTrue("Dusk", backdropDrawn(renderer, dusk, query[0]));
                assertTrue("Dusk fade advances each second", backdropDrawn(renderer, dusk + 1, query[0]));
            }
        } finally {
            glDeleteQueries(1, query, 0);
            renderer.release();
        }
    }

    @Test public void seasonalFadeBlendsFromTheSameSnapshotEveryFrame() throws Exception {
        long midnight = new GregorianCalendar(2026, Calendar.AUGUST, 10, 0, 0).getTimeInMillis();
        WaveRenderer renderer = new WaveRenderer(app, new WaveScene(), WaveRenderer.Output.SRGB, true);
        try {
            prefs.edit().putInt(WallpaperSettings.COLOUR_MONTH, 0).putInt(WallpaperSettings.TIME_MODE, 1).apply();
            renderer.applySettings(WallpaperSettings.read(prefs));
            Field field = WaveRenderer.class.getDeclaredField("monthlyTarget");
            field.setAccessible(true);
            byte[][] frames = new byte[5][];
            for (int i = 0; i <= 4; i++) {
                renderer.updateBackgroundMillis(midnight + (i == 0 ? -1 : i * 250));
                frames[i] = targetPixels((WaveRenderer.Target) field.get(renderer), 64, 32);
            }
            int contrast = 0;
            float error = 0;
            for (int p = 0; p < frames[0].length; p++) {
                if (p % 4 == 3) continue;
                int start = frames[0][p] & 255, delta = (frames[4][p] & 255) - start;
                contrast = Math.max(contrast, Math.abs(delta));
                for (int i = 1; i < 4; i++) {
                    float t = i * .25f;
                    float expected = start + delta * t * t * (3 - 2 * t);
                    error = Math.max(error, Math.abs((frames[i][p] & 255) - expected));
                }
            }
            assertTrue("Expected a visible seasonal change, got " + contrast, contrast > 4);
            assertTrue("Largest channel error during fade: " + error, error <= 2);
        } finally {
            renderer.release();
        }
    }

    @Test public void fixedLightingCachesSeasonalAndPurpleBackdrops() {
        WaveRenderer renderer = new WaveRenderer(app, new WaveScene(), WaveRenderer.Output.SRGB, true);
        long january = new GregorianCalendar(2026, Calendar.JANUARY, 31, 23, 59, 58).getTimeInMillis() / 1000;
        long march = new GregorianCalendar(2026, Calendar.MARCH, 1, 0, 0).getTimeInMillis() / 1000;
        int[] query = new int[1];
        glGenQueries(1, query, 0);
        try {
            prefs.edit().putInt(WallpaperSettings.COLOUR_MONTH, 0).putInt(WallpaperSettings.TIME_MODE, 1).apply();
            renderer.applySettings(WallpaperSettings.read(prefs));
            assertTrue(backdropDrawn(renderer, january, query[0]));
            assertTrue(drewSamples(query[0], renderer::updateMusicBackground));
            assertFalse(backdropDrawn(renderer, january + 1, query[0]));
            assertFalse(drewSamples(query[0], renderer::updateMusicBackground));
            assertTrue("New month", backdropDrawn(renderer, january + 2, query[0]));
            assertTrue("Snapshot blends for one second", drewSamples(query[0],
                    () -> renderer.updateBackgroundMillis((january + 2) * 1000 + 400)));
            assertTrue("Complete the fade", backdropDrawn(renderer, january + 3, query[0]));
            assertFalse("Fixed light returns to cached colour", backdropDrawn(renderer, january + 4, query[0]));
            assertTrue("Same blend, different month after resume", backdropDrawn(renderer, march, query[0]));
            assertTrue("Next day's blend", backdropDrawn(renderer, march + 86400, query[0]));
            assertFalse("Purple only follows the light", drewSamples(query[0], renderer::updateMusicBackground));
            prefs.edit().putInt(WallpaperSettings.TIME_MODE, 0).apply();
            renderer.applySettings(WallpaperSettings.read(prefs));
            assertTrue(backdropDrawn(renderer, march, query[0]));
            assertTrue(drewSamples(query[0], renderer::updateMusicBackground));
            assertTrue(backdropDrawn(renderer, march + 1, query[0]));
            assertTrue(drewSamples(query[0], renderer::updateMusicBackground));
        } finally {
            glDeleteQueries(1, query, 0);
            renderer.release();
        }
    }

    private static boolean backdropDrawn(WaveRenderer renderer, long second, int query) {
        return drewSamples(query, () -> renderer.updateBackground(second));
    }

    private static boolean drewSamples(int query, Runnable draw) {
        glBeginQuery(GL_ANY_SAMPLES_PASSED, query);
        draw.run();
        glEndQuery(GL_ANY_SAMPLES_PASSED);
        int[] result = new int[1];
        glGetQueryObjectuiv(query, GL_QUERY_RESULT, result, 0);
        assertEquals(GL_NO_ERROR, glGetError());
        return result[0] != 0;
    }

    @Test public void consciousPaintSurvivesRedrawGainsAndRotation() throws Exception {
        WaveScene scene = new WaveScene();
        WaveRenderer renderer = new WaveRenderer(app, scene, WaveRenderer.Output.SRGB, true);
        ConsciousThoughtRenderer everyTick = new ConsciousThoughtRenderer(renderer,app.getAssets());
        ConsciousThoughtRenderer batched = new ConsciousThoughtRenderer(renderer,app.getAssets());
        WaveRenderer.Target landscape = new WaveRenderer.Target(LONG,SHORT,GL_RGBA8);
        WaveRenderer.Target portrait = new WaveRenderer.Target(SHORT,LONG,GL_RGBA8);
        int width = LONG, height = SHORT;
        try {
            select(renderer,scene,WallpaperSettings.MUSIC_CONSCIOUS_THOUGHT,0);
            scene.consciousFlock = new ConsciousFlock();
            for (int t=1; t<=300; t++) {
                scene.consciousFlock.advance(1f/60,scene.musicBands);
                everyTick.draw(scene,1,1,SHORT,landscape);
                if (t%2==0) batched.draw(scene,1,1,SHORT,landscape);
            }
            byte[] once = pixels(width,height);
            int painted = 0;
            for (int i=3; i<once.length; i+=4) if ((once[i]&255)>64) painted++;
            assertTrue("Visible accumulated Conscious Thought strokes",painted>100);
            glClearColor(0,1,0,1);
            glClear(GL_COLOR_BUFFER_BIT);
            everyTick.draw(scene,1,1,SHORT,landscape);
            assertArrayEquals("30 and 60 Hz create the same painting",once,pixels(width,height));
            everyTick.draw(scene,.5f,.5f,SHORT,landscape);
            byte[] dim = pixels(width,height);
            for (int i=0; i<dim.length; i++) {
                int expected = (once[i]&255) / (i%4==3 ? 1 : 2);
                assertTrue("Dimming retains paint coverage",Math.abs((dim[i]&255)-expected)<=1);
            }
            everyTick.draw(scene,.5f,0,SHORT,landscape);
            assertEquals("A hidden canvas has no bloom coverage",0,pixels(width,height)[3]);
            everyTick.draw(scene,1,1,SHORT,portrait);
            byte[] turned = pixels(height,width);
            for (int y=0; y<height; y++) for (int x=0; x<width; x++) {
                int oldPixel = 4*(y*width+x), rotated = 4*(x*height+height-1-y);
                for (int c=0; c<4; c++) assertEquals(once[oldPixel+c]&255,turned[rotated+c]&255,1);
            }
            batched.discardHistory();
            batched.draw(scene,1,1,SHORT,landscape);
            byte[] restored = pixels(width,height);
            for (int i=0; i<restored.length; i++)
                assertTrue("Surface handoff replays recent paint",Math.abs((restored[i]&255)-(once[i]&255))<=2);
        } finally {
            everyTick.release();
            batched.release();
            WaveRenderer.dispose(landscape);
            WaveRenderer.dispose(portrait);
            renderer.release();
        }
    }

    @Test public void filamentsCrossingsDimWithTheScene() throws Exception {
        WaveScene scene = new WaveScene();
        WaveRenderer renderer = new WaveRenderer(app, scene, WaveRenderer.Output.SRGB, true);
        FilamentsRenderer strands = new FilamentsRenderer(renderer, app.getAssets());
        WaveRenderer.Target output = new WaveRenderer.Target(LONG, SHORT, GL_RGBA8);
        try {
            strands.draw(scene, 1, 1, SHORT, output);
            byte[] full = pixels(LONG, SHORT);
            strands.draw(scene, .5f, .5f, SHORT, output);
            byte[] half = pixels(LONG, SHORT);
            int bright = 0;
            for (int i = 0; i < full.length; i++) {
                if (i % 4 == 3 || (full[i] & 255) < 70) continue;
                assertEquals("Dimmed strand", .5f * (full[i] & 255), half[i] & 255, 3);
                bright++;
            }
            assertTrue("Visible strands", bright > 100);
        } finally {
            WaveRenderer.dispose(output);
            renderer.release();
        }
    }

    @Test public void modularTrailsDecayOncePerSceneTick() throws Exception {
        WaveScene scene = new WaveScene();
        WaveRenderer renderer = new WaveRenderer(app, scene, WaveRenderer.Output.SRGB, true);
        PatternRenderer modular = PatternRenderer.modular(renderer, app.getAssets());
        WaveRenderer.Target output = new WaveRenderer.Target(LONG, SHORT, GL_RGBA8);
        MusicBands silence = new MusicBands();
        try {
            Field stencil = PatternRenderer.class.getDeclaredField("stencil");
            stencil.setAccessible(true);
            for (int variant : new int[]{1, 5, 0}) {
                select(renderer, scene, WallpaperSettings.MUSIC_MODULAR, variant);
                scene.modularMotion = new ModularMotion();
                scene.modularMotion.layers[4].opacity = 1;
                modular.draw(scene, 1, 1, SHORT, output);
                byte[] bars = pixels(LONG, SHORT);
                scene.modularMotion.layers[4].opacity = 0;
                float[] bg = PatternPalette.unpack(PatternPalette.MODULAR[variant]);
                int channel = 0, contrast = 0;
                for (int i = 0; i < bars.length; i++) {
                    int delta = Math.abs((bars[i] & 255) - Math.round(255 * bg[i % 4]));
                    if (delta > contrast) { contrast = delta; channel = i; }
                }
                assertTrue("Visible Modular bar", contrast > 32);
                float base = Math.round(255 * bg[channel % 4]);
                float keep = 1 - scene.modularMotion.clearAlpha(variant);
                float[] gains = {1, .5f, .75f};
                int[] frames = {1, 1, 3};
                for (int i = 0; i < frames.length; i++) {
                    // Simulate glare or another scene overwriting the shared output.
                    glClearColor(0, 1, 0, 1);
                    glClear(GL_COLOR_BUFFER_BIT);
                    // Store every intervening pose and decay, including the tick
                    // skipped by the last draw. Only the first tick paints a bar.
                    while (scene.modularMotion.frame < frames[i]) {
                        scene.modularMotion.advance(1.0 / 60, silence);
                        scene.modularMotion.layers[4].opacity = 0;
                    }
                    modular.draw(scene, gains[i], gains[i], SHORT, output);
                    float expected = base + ((bars[channel] & 255) - base) * (float) Math.pow(keep, frames[i]);
                    assertEquals("Preset " + variant + " at tick " + frames[i], expected * gains[i],
                            pixels(LONG, SHORT)[channel] & 255, 2);
                }

                // At 30 Hz a bar can appear and disappear between two draws.
                // Its trail should still contribute exactly one tick later.
                scene.modularMotion = new ModularMotion();
                scene.modularMotion.layers[4].opacity = 0;
                modular.draw(scene, 1, 1, SHORT, output);
                scene.modularMotion.advance(2.0 / 60, silence);
                scene.modularMotion.layers[4].opacity = 0;
                modular.draw(scene, 1, 1, SHORT, output);
                assertEquals("Preset " + variant + " missed an intermediate bar",
                        base + ((bars[channel] & 255) - base) * keep, pixels(LONG, SHORT)[channel] & 255, 2);

                // A later visit at the same size still needs a fresh stencil.
                int id = ((int[]) stencil.get(modular))[0];
                assertTrue(glIsRenderbuffer(id));
                modular.discardStencil();
                assertFalse(glIsRenderbuffer(id));
                assertEquals(GL_NO_ERROR, glGetError());
            }
        } finally {
            modular.release();
            WaveRenderer.dispose(output);
            renderer.release();
        }
    }

    @Test public void gaiaGlareFollowsItsSourceAcrossShotChanges() throws Exception {
        WaveRenderer renderer = new WaveRenderer(app, new WaveScene(), WaveRenderer.Output.SRGB, true);
        WaveRenderer.Program copy = renderer.program(app.getAssets(), "fullscreenVertex.vert", "sceneBlend.frag");
        AddonGlare glare = new AddonGlare(renderer, app.getAssets(), copy, GL_RGBA16F);
        WaveRenderer.Target scene = new WaveRenderer.Target(LONG, SHORT, GL_RGBA8);
        WaveRenderer.Target output = new WaveRenderer.Target(LONG, SHORT, GL_RGBA8);
        try {
            for (int shot : new int[]{22, 26, 15, 7, 14, 20}) {
                AddonGlare.Profile profile = GaiaGlare.SHOTS[shot];
                int previous = 0;
                for (float gain : new float[]{1f, .25f, 0f}) {
                    scene.bind();
                    glClearColor(0, 0, 0, 0);
                    glClear(GL_COLOR_BUFFER_BIT);
                    glEnable(GL_SCISSOR_TEST);
                    glScissor(LONG / 2 - 8, SHORT / 2 - 8, 16, 16);
                    // Leave enough headroom to measure the stronger 6b solar halo in RGBA8.
                    glClearColor(.0625f*gain, .0625f*gain, .0625f*gain, 1);
                    glClear(GL_COLOR_BUFFER_BIT);
                    glDisable(GL_SCISSOR_TEST);
                    glare.add(scene, output, profile, profile.level(), profile.threshold(), gain, AddonGlare.Source.GAIA);
                    int edge = pixels(LONG, SHORT)[4 * ((SHORT / 2) * LONG + LONG / 2 + 8)] & 255;
                    if (gain == 1) assertTrue("Glare outside the disc, shot " + shot, edge > 0);
                    else assertEquals("Halo follows shot gain", Math.round(previous * gain), edge, 2);
                    if (gain == 1) previous = edge;
                }
            }
            // A black sky must stay clear in 4b, 6b and after the next cut.
            for (int shot : new int[]{14, 20, 22}) {
                scene.bind();
                glClearColor(0, 0, 0, 0);
                glClear(GL_COLOR_BUFFER_BIT);
                AddonGlare.Profile profile = GaiaGlare.SHOTS[shot];
                glare.add(scene, output, profile, profile.level(), profile.threshold(), 1f, AddonGlare.Source.GAIA);
                for (byte value : pixels(LONG, SHORT)) assertEquals(0, value);
            }
        } finally {
            WaveRenderer.dispose(output);
            WaveRenderer.dispose(scene);
            glare.release();
            renderer.release();
        }
    }

    @Test public void gaiaStarsUseMaximumAfterGlareAndStayBehindEarth() throws Exception {
        WaveRenderer renderer = new WaveRenderer(app, new WaveScene(), WaveRenderer.Output.SRGB, true);
        WaveRenderer.Program copy = renderer.program(app.getAssets(), "fullscreenVertex.vert", "sceneBlend.frag");
        AddonGlare glare = new AddonGlare(renderer, app.getAssets(), copy, GL_RGBA16F);
        WaveRenderer.Target scene = new WaveRenderer.Target(LONG, SHORT, GL_RGBA8);
        WaveRenderer.Target output = new WaveRenderer.Target(LONG, SHORT, GL_RGBA8);
        try {
            WaveRenderer.Program compose = glare.gaiaCompose;
            compose.use();
            compose.f3("uEyeDirection", 0, 0, 1);
            compose.f3("uForward", 0, 0, -1);
            compose.f3("uCameraUp", 0, 1, 0);
            compose.f3("uProjection", .48f, .27f, .48f);
            compose.f3("uStarLight", .000302f, 2.1493f, .217f);
            AddonGlare.Profile shot = GaiaGlare.SHOTS[7]; // 2a admits even faint colours into glare.
            byte[][] frames = new byte[4][];
            for (int pass = 0; pass < frames.length; pass++) {
                compose.use();
                compose.f("uDistance", pass == 3 ? 9f : 6f);
                compose.f("uStarGain", pass == 1 ? 0f : 1f);
                scene.bind();
                if (pass == 1 || pass == 2) glClearColor(.03f, .004f, .015f, 0);
                else glClearColor(0, 0, 0, 0);
                glClear(GL_COLOR_BUFFER_BIT);
                glare.add(scene, output, shot, shot.level(), shot.threshold(), 1f, AddonGlare.Source.GAIA);
                frames[pass] = pixels(LONG, SHORT);
            }
            int revealed = 0, visible = 0;
            for (int y = 0; y < SHORT; y++) for (int x = 0; x < LONG; x++) {
                double r = .54 / SHORT * Math.hypot(x + .5 - LONG / 2, y + .5 - SHORT / 2);
                boolean solid = 6 * r / Math.hypot(1, r) < .96;
                for (int c = 0; c < 3; c++) {
                    int i = 4 * (y * LONG + x) + c;
                    int star = frames[0][i] & 255, haze = frames[1][i] & 255;
                    assertEquals(Math.max(star, haze), frames[2][i] & 255, 1);
                    if (star > haze) visible++;
                    if (solid) {
                        assertEquals(0, star);
                        if ((frames[3][i] & 255) > 1) revealed++;
                    }
                }
            }
            assertTrue("The sky should remain visible above faint glare", visible > 10);
            assertTrue("Stars should emerge as Earth recedes", revealed > 10);
        } finally {
            WaveRenderer.dispose(output);
            WaveRenderer.dispose(scene);
            glare.release();
            renderer.release();
        }
    }

    @Test public void gaiaFixedPointGlareKeepsPartialSunlight() throws Exception {
        WaveRenderer renderer = new WaveRenderer(app, new WaveScene(), WaveRenderer.Output.SRGB, true);
        WaveRenderer.Program copy = renderer.program(app.getAssets(), "fullscreenVertex.vert", "sceneBlend.frag");
        AddonGlare glare = new AddonGlare(renderer, app.getAssets(), copy, GL_RGB10_A2);
        WaveRenderer.Target scene = new WaveRenderer.Target(LONG, SHORT, GL_RGBA8);
        WaveRenderer.Target output = new WaveRenderer.Target(LONG, SHORT, GL_RGBA8);
        AddonGlare.Profile uniform = new AddonGlare.Profile(.4f, 0, 1, 1f, 1f);
        try {
            for (float share : new float[]{0f, .08f, .12f, .16f, .5f, 1f}) {
                scene.bind();
                glClearColor(.8f, .4f, .2f, share);
                glClear(GL_COLOR_BUFFER_BIT);
                glare.add(scene, output, uniform, uniform.level(), 0, 1, AddonGlare.Source.GAIA);
                float coverage = Math.round(share * 255) / 255f;
                float ground = .8f * .25f * .8f * .8f;
                float solar = .8f * 5.5f;
                float seed = Math.min(1f, ground + (solar - ground) * coverage);
                float expected = .8f + uniform.level() * uniform.level() * seed;
                byte[] result = pixels(LONG, SHORT);
                for (int channel = 0; channel < 3; channel++) {
                    // Fixed-point saturation must retain the source's 4:2:1 colour ratio.
                    assertEquals("Solar share " + share + ", channel " + channel,
                            255 * expected / (1 << channel), result[4 * ((SHORT / 2) * LONG + LONG / 2) + channel] & 255, 2);
                }
            }
        } finally {
            WaveRenderer.dispose(output);
            WaveRenderer.dispose(scene);
            glare.release();
            renderer.release();
        }
    }

    @Test public void glareConservesLightAcrossOddLevelsAndTheScreenEdge() throws Exception {
        WaveRenderer renderer = new WaveRenderer(app, new WaveScene(), WaveRenderer.Output.SRGB, true);
        WaveRenderer.Program copy = renderer.program(app.getAssets(), "fullscreenVertex.vert", "sceneBlend.frag");
        AddonGlare glare = new AddonGlare(renderer, app.getAssets(), copy, GL_RGBA16F);
        int width = 48, height = 27;
        WaveRenderer.Target scene = new WaveRenderer.Target(width, height, GL_RGBA16F);
        WaveRenderer.Target output = new WaveRenderer.Target(width, height, GL_RGBA16F);
        FloatBuffer frame = ByteBuffer.allocateDirect(width * height * 16).order(ByteOrder.nativeOrder()).asFloatBuffer();
        try {
            // A zero-radius filter leaves only the area reductions, including 3 -> 1.
            AddonGlare.Profile coarse = new AddonGlare.Profile(1, 0, 6, 16, .25f);
            AddonGlare.Profile fine = new AddonGlare.Profile(1, 0, 1, 1, 2);
            float[] kernel = new float[24];
            AddonGlare.kernel(kernel, 0, fine.redRadius());
            for (AddonGlare.Source source : new AddonGlare.Source[]{AddonGlare.Source.GAIA, AddonGlare.Source.FRAME}) {
                boolean gaia = source == AddonGlare.Source.GAIA;
                for (AddonGlare.Profile profile : new AddonGlare.Profile[]{coarse, fine}) {
                    if (!gaia && profile == fine) continue; // Only Gaia bounds the kernel at the screen edge.
                    for (int x : new int[]{0, width / 2}) {
                        scene.bind();
                        glClearColor(0, 0, 0, 0);
                        glClear(GL_COLOR_BUFFER_BIT);
                        glEnable(GL_SCISSOR_TEST);
                        glScissor(x, height / 2, 1, 1);
                        glClearColor(.125f, 0, 0, 1);
                        glClear(GL_COLOR_BUFFER_BIT);
                        glDisable(GL_SCISSOR_TEST);
                        glare.add(scene, output, profile, 1, 0, 1, source);
                        glReadPixels(0, 0, width, height, GL_RGBA, GL_FLOAT, frame);
                        double energy = -.125; // Remove the original point from the additive result.
                        for (int i = 0; i < frame.capacity(); i += 4) energy += frame.get(i);
                        // At the left edge only the centre and the positive half of the kernel are visible.
                        double visible = profile == fine && x == 0 ? (1 + kernel[0]) * .5 : 1;
                        assertEquals(source + " glare energy at x=" + x + " across " + profile.count() + " scales",
                                .125 * (gaia ? 3.8 : 1) * visible, energy, .025);
                    }
                }
            }
        } finally {
            WaveRenderer.dispose(output);
            WaveRenderer.dispose(scene);
            glare.release();
            renderer.release();
        }
    }

    @Test public void gaiaHdrSunKeepsAWhiteCore() throws Exception {
        WaveRenderer renderer = new WaveRenderer(app, new WaveScene(), WaveRenderer.Output.SRGB, true);
        WaveRenderer.Program copy = renderer.program(app.getAssets(), "fullscreenVertex.vert", "sceneBlend.frag");
        AddonGlare glare = new AddonGlare(renderer, app.getAssets(), copy, GL_RGBA16F);
        WaveRenderer.Target scene = new WaveRenderer.Target(LONG, SHORT, GL_RGBA16F);
        WaveRenderer.Target output = new WaveRenderer.Target(LONG, SHORT, GL_RGBA16F);
        try {
            scene.bind();
            glClearColor(0, 0, 0, 0);
            glClear(GL_COLOR_BUFFER_BIT);
            glEnable(GL_SCISSOR_TEST);
            glScissor(LONG / 2 - 2, SHORT / 2 - 2, 5, 5);
            glClearColor(1f, 1f, 1f, 1f);
            glClear(GL_COLOR_BUFFER_BIT);
            glDisable(GL_SCISSOR_TEST);
            AddonGlare.Profile shot6a = GaiaGlare.SHOTS[19];
            glare.gaiaCompose.use();
            glare.gaiaCompose.f3("uEyeDirection", 0, 0, 1);
            glare.gaiaCompose.f3("uForward", 0, 0, -1);
            glare.gaiaCompose.f3("uCameraUp", 0, 1, 0);
            glare.gaiaCompose.f3("uProjection", .25f, .14f, .25f);
            glare.gaiaCompose.f("uDistance", 4);
            glare.add(scene, output, shot6a, shot6a.level(), shot6a.threshold(), 1f, AddonGlare.Source.GAIA_HDR);
            FloatBuffer core = ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder()).asFloatBuffer();
            glReadPixels(LONG / 2, SHORT / 2, 1, 1, GL_RGBA, GL_FLOAT, core);
            assertEquals(GL_NO_ERROR, glGetError());
            assertTrue("The sun should exceed diffuse white in HDR", core.get(0) > 1f);
            assertEquals(core.get(0), core.get(1), .01f);
            assertEquals(core.get(0), core.get(2), .01f);
        } finally {
            WaveRenderer.dispose(output);
            WaveRenderer.dispose(scene);
            glare.release();
            renderer.release();
        }
    }

    @Test public void numberedPresetsDrawDistinctFramesInBothOrientations() throws Exception {
        int total = 0;
        ArrayList<String> failures = new ArrayList<>();
        for (int mode : WallpaperSettings.MUSIC_MODES) {
            ArrayList<byte[][]> earlier = new ArrayList<>();
            for (int variant = 0; variant < WallpaperSettings.variantCount(mode); variant++) {
                prefs.edit().clear().putInt(WallpaperSettings.MUSIC_VISUALIZER, mode)
                        .putInt(WallpaperSettings.variantKey(mode), variant)
                        .putInt(WallpaperSettings.PARTICLES, 0).apply();
                String label = "mode " + mode + " preset " + (variant + 1);
                byte[][] frames = render(app, WallpaperSettings.read(prefs), label);
                for (int orientation = 0; orientation < 2; orientation++) {
                    byte[] frame = frames[orientation];
                    int range = channelRange(frame);
                    Log.i("WaveVariantTest", label + " orientation=" + orientation + " range=" + range);
                    if (range < 10) failures.add(label + " flat in orientation " + orientation + " (range " + range + ")");
                    for (int other = 0; other < earlier.size(); other++) {
                        int changed = differentPixels(frame, earlier.get(other)[orientation]);
                        if (changed <= 32) failures.add(label + " duplicates preset " + (other + 1)
                                + " in orientation " + orientation + " (" + changed + " different pixels)");
                    }
                }
                if ("true".equals(InstrumentationRegistry.getArguments().getString("capture"))) {
                    File capture = new File(app.getCacheDir(), "preset-" + mode + "-" + (variant + 1) + ".rgba");
                    Files.write(capture.toPath(), frames[0]);
                }
                earlier.add(frames);
                total++;
            }
        }
        assertEquals(33, total);
        assertTrue(failures.toString(), failures.isEmpty());
    }

    @Test public void canyonStripPairsPreserveEveryTriangleAndDiagonal() {
        for (int width : new int[]{128, 255}) {
            ShortBuffer mesh = CanyonRenderer.terrainStrips(width);
            int stride = CanyonRenderer.stripIndices(width);
            assertEquals(254 * stride, mesh.remaining());
            boolean[] seen = new boolean[2 * (width - 1) * 254];
            int a = 0, b = 0, count = 0;
            for (int i = 0; mesh.hasRemaining(); i++) {
                int c = mesh.get() & 0xffff;
                if (a != b && b != c && a != c) {
                    boolean upper = (i & 1) != 0;
                    int corner = upper ? a : a - width;
                    int x = corner % width, z = corner / width;
                    if (x >= width - 1 || z / 2 != i / (2 * stride)
                            || b != corner + (upper ? width : 1)
                            || c != corner + (upper ? 1 : width + 1))
                        throw new AssertionError("Unexpected triangle at index " + i);
                    int face = 2 * (z * (width - 1) + x) + (upper ? 0 : 1);
                    if (seen[face]) throw new AssertionError("Duplicate face " + face);
                    seen[face] = true;
                    count++;
                }
                a = b;
                b = c;
            }
            assertEquals(seen.length, count);
        }
    }

    @Test public void canyonRotatingTrailsAndSkyKeepTheirLandscapeFraming() throws Exception {
        int height = 252, nativeWidth = 448, pixelWidth = 561;
        WaveRenderer renderer = new WaveRenderer(app, new WaveScene(), WaveRenderer.Output.SRGB, true);
        float[] spectrum = new float[128];
        String[] transforms = {"feedbackTransform", "skyTransform"};
        float[][] stock = new float[transforms.length][4];
        try {
            for (int width : new int[]{nativeWidth, pixelWidth}) {
                CanyonRenderer canyon = new CanyonRenderer(renderer, app.getAssets(), new CanyonTerrain(),
                        GL_RGBA8, WaveRenderer.Output.SRGB, true);
                try {
                    canyon.resize(width, height);
                    canyon.setPreset(6, 0); // Blue 01 has rotating trails and reflected sky.
                    canyon.setQuality(true, 4);
                    canyon.draw(1, 1f/60, width, height, 1, 1, spectrum, 0, 0, null);
                    canyon.draw(2, 1f/120, width, height, 1, 1, spectrum, 0, 0, null);
                    int[] program = new int[1];
                    glGetIntegerv(GL_CURRENT_PROGRAM, program, 0);
                    for (int i = 0; i < transforms.length; i++) {
                        String name = transforms[i];
                        float[] m = new float[4];
                        glGetUniformfv(program[0], glGetUniformLocation(program[0], name), m, 0);
                        assertEquals(name, GL_NO_ERROR, glGetError());
                        if (width == nativeWidth) {
                            assertTrue(name + " rotates", Math.abs(m[1]) > .01f && Math.abs(m[2]) > .01f);
                            stock[i] = m;
                        } else {
                            // Compare the same horizontal and vertical offsets in pixels on both surfaces.
                            assertEquals(name, stock[i][0], m[0], .00001f);
                            assertEquals(name, stock[i][1] / nativeWidth * height, m[1] / width * height, .00001f);
                            assertEquals(name, stock[i][2] * nativeWidth / height, m[2] * width / height, .00001f);
                            assertEquals(name, stock[i][3], m[3], .00001f);
                        }
                    }
                } finally {
                    canyon.release();
                }
            }
        } finally {
            renderer.release();
        }
    }

    @Test public void canyonPresetSelectionKeepsTheOutgoingTrail() throws Exception {
        WaveRenderer renderer = new WaveRenderer(app, new WaveScene(), WaveRenderer.Output.SRGB, true);
        CanyonRenderer canyon = new CanyonRenderer(renderer, app.getAssets(), new CanyonTerrain(), GL_RGBA8,
                WaveRenderer.Output.SRGB, true);
        try {
            canyon.resize(LONG, SHORT);
            canyon.setQuality(true, 4);
            canyon.setPreset(4, 2);
            canyon.draw(1, 1f/60, LONG, SHORT, 1, 1, new float[128], 0, 0, null);
            Field latest = CanyonRenderer.class.getDeclaredField("latest");
            latest.setAccessible(true);
            int outgoing = latest.getInt(canyon);
            assertTrue("Volcano keeps a trail buffer", outgoing >= 0);
            canyon.setPreset(6, 0);
            assertEquals("Changing groups keeps the outgoing trail until the view blends", outgoing, latest.getInt(canyon));
            assertEquals(GL_NO_ERROR, glGetError());
        } finally {
            canyon.release();
            renderer.release();
        }
    }

    @Test public void canyonReusesTrailTexturesDuringTheVoyageCycle() throws Exception {
        int group = CanyonPresets.VOYAGE, start = 1; // Voyage 02, 03 and 04 alternate trails on/off/on.
        CanyonTerrain terrain = new CanyonTerrain();
        WaveRenderer renderer = new WaveRenderer(app, new WaveScene(), WaveRenderer.Output.SRGB, true);
        CanyonRenderer canyon = new CanyonRenderer(renderer, app.getAssets(), terrain, GL_RGBA8,
                WaveRenderer.Output.SRGB, true);
        try {
            float[][] presets = CanyonPresets.read(new String(WaveRenderer.read(app.getAssets(), "canyon-presets.csv"),
                    java.nio.charset.StandardCharsets.UTF_8));
            float[] levels = new float[CanyonTerrain.SIZE];
            canyon.resize(LONG, SHORT);
            canyon.setQuality(true, 1);
            canyon.setPreset(group, start);
            int trail = canyon.draw(1, .016f, LONG, SHORT, 1, 1, levels, 0, 0, null);
            assertTrue(glIsTexture(trail));

            // Advance the actual automatic flight between draws, including the complete fade out.
            for (int i = 0; i < 145; i++) terrain.flight.sample(presets, group, start, .1f);
            int dry = canyon.draw(2, .016f, LONG, SHORT, 1, 1, levels, 0, 0, null);
            assertNotEquals("Voyage 03 shows the current terrain directly", trail, dry);
            assertTrue("Voyage 03 keeps the trail textures", glIsTexture(trail));
            for (int i = 0; i < 42; i++) terrain.flight.sample(presets, group, start, .1f);
            assertEquals("Voyage 04 reuses the first texture", trail,
                    canyon.draw(3, .016f, LONG, SHORT, 1, 1, levels, 0, 0, null));
            int[] program = new int[1];
            float[] retention = new float[1];
            glGetIntegerv(GL_CURRENT_PROGRAM, program, 0);
            glGetUniformfv(program[0], glGetUniformLocation(program[0], "retention"), retention, 0);
            assertEquals("The new trail starts clean", 0f, retention[0], 0f);

            canyon.setPreset(0, 0);
            for (int i = 0; i < 185; i++) terrain.flight.sample(presets, 0, 0, .1f);
            canyon.draw(4, .016f, LONG, SHORT, 1, 1, levels, 0, 0, null);
            assertFalse("Bir A has no trails and releases their textures", glIsTexture(trail));
            assertEquals(GL_NO_ERROR, glGetError());
        } finally {
            canyon.release();
            renderer.release();
        }
    }

    @Test public void canyonFocusPreservesVoyageLight() {
        WaveScene scene = new WaveScene();
        WaveRenderer renderer = new WaveRenderer(app, scene, WaveRenderer.Output.SRGB, true);
        try {
            prefs.edit().putInt(WallpaperSettings.CANYON_GROUP, CanyonPresets.VOYAGE)
                    .putInt(WallpaperSettings.CANYON_PRESET, 9).apply();
            scene.activate(renderer, WaveScene.Host.FULLSCREEN);
            select(renderer, scene, WallpaperSettings.MUSIC_CANYON, 0);
            renderer.surfaceChanged(CANYON_WIDTH, LONG);
            float[] spectrum = new float[MusicBands.SNAPSHOT_SIZE];
            Arrays.fill(spectrum, .5f);
            long time = 0;
            for (int i = 0; i < 60; i++) scene.advance(renderer, time += 16_666_667L, null, time, spectrum);
            assertEquals(1f, scene.musicWeights[WallpaperSettings.MUSIC_CANYON], 0);
            for (int focus : new int[]{1, 4, 12}) {
                prefs.edit().putInt(WallpaperSettings.CANYON_FOCUS_SAMPLES, focus).apply();
                renderer.applySettings(WallpaperSettings.read(prefs));
                for (int i = 0; i < 3; i++) {
                    scene.advance(renderer, time += 16_666_667L, null, time, spectrum);
                    renderer.drawFrame(1f/60, scene.visualizerDelta, spectrum);
                }
                byte[] frame = pixels(CANYON_WIDTH, LONG);
                long green = 0;
                for (int i = 1; i < frame.length; i += 4) green += frame[i] & 255;
                // Voyage 10's bright teal sky survives every lens setting and feedback pass.
                assertTrue("Dark Voyage 10 at focus " + focus, green > 100L * CANYON_WIDTH * LONG);
                assertTrue("Flat Voyage 10 at focus " + focus, channelRange(frame) > 10);
            }
        } finally {
            renderer.release();
        }
    }

    @Test public void changePresetAndCrossfadeOnTheSameSurface() {
        int modular = WallpaperSettings.MUSIC_MODULAR;
        int fibre = WallpaperSettings.MUSIC_FIBRE;
        WaveScene scene = new WaveScene();
        WaveRenderer renderer = new WaveRenderer(app, scene, WaveRenderer.Output.SRGB, true);
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        Arrays.fill(signal, .85f);
        long time = 0;
        try {
            scene.activate(renderer, WaveScene.Host.FULLSCREEN);
            select(renderer, scene, modular, 0);
            renderer.surfaceChanged(LONG, SHORT);
            for (int i = 0; i < 90; i++) scene.advance(renderer, time += 16_666_667L, null, time, signal);
            renderer.drawFrame(1f/60, scene.visualizerDelta, signal);
            byte[] first = pixels(LONG, SHORT);
            select(renderer, scene, modular, 1);
            renderer.drawFrame(1f/60, 0, signal);
            byte[] second = pixels(LONG, SHORT);
            assertTrue("Preset should change while the scene is running", differentPixels(first, second) > 32);
            select(renderer, scene, fibre, 2);
            for (int i = 1; i <= 35; i++) {
                scene.advance(renderer, time += 16_666_667L, null, time, signal);
                if (i == 1 || i == 15 || i == 35) renderer.drawFrame(1f/60, scene.visualizerDelta, signal);
                if (i == 15) {
                    assertEquals(1, scene.musicVariant(modular));
                    assertTrue(scene.musicWeights[modular] > .4f && scene.musicWeights[fibre] > .4f);
                    assertTrue("Mid-fade should include incoming ink", differentPixels(second, pixels(LONG, SHORT)) > 32);
                }
            }
            assertEquals(1f, scene.musicWeights[fibre], 0);
            assertEquals(0f, scene.musicWeights[modular], 0);
            assertTrue("Incoming preset should fill the framebuffer", channelRange(pixels(LONG, SHORT)) >= 10);
        } finally {
            renderer.release();
        }
    }

    @Test public void halfFadeKeepsBothScenesAndReleasesSpareTargetInCanyon() throws Exception {
        int red = WallpaperSettings.MUSIC_FILAMENTS, blue = WallpaperSettings.MUSIC_ALIEN_CONTACT;
        int canyon = WallpaperSettings.MUSIC_CANYON;
        WaveScene scene = new WaveScene();
        boolean[] disabled = new boolean[WallpaperSettings.MUSIC_MODES.length];
        WaveRenderer renderer = new WaveRenderer(app, scene, WaveRenderer.Output.SRGB, true, disabled);
        try {
            Field spare = WaveRenderer.class.getDeclaredField("transitionTarget");
            spare.setAccessible(true);
            Field field = WaveRenderer.class.getDeclaredField("effects");
            field.setAccessible(true);
            MusicEffect[] effects = (MusicEffect[]) field.get(renderer);
            // These two families have no post-processing that would tint the test colours.
            effects[red] = solid(1, 0);
            effects[blue] = solid(0, 1);
            float[] levels = new float[MusicBands.SNAPSHOT_SIZE];
            scene.activate(renderer, WaveScene.Host.FULLSCREEN);
            for (int percent : new int[]{100, 75}) {
                prefs.edit().putInt(WallpaperSettings.RESOLUTION, percent).apply();
                select(renderer, scene, red, 0);
                renderer.surfaceChanged(LONG, SHORT);
                Arrays.fill(scene.musicWeights, 0);
                scene.musicWeights[red] = scene.musicWeights[blue] = .5f;
                // Native resolution swaps targets on each frame. A smaller source needs a copy.
                for (int frame = 0; frame < 2; frame++) {
                    renderer.drawFrame(0, 0, levels);
                    byte[] pixel = pixels(1, 1);
                    String context = percent + "% frame " + frame + " RGBA " + Arrays.toString(pixel);
                    assertEquals(context, 128, pixel[0] & 255, 1);
                    assertEquals(0, pixel[1] & 255);
                    assertEquals(context, 128, pixel[2] & 255, 1);
                }
                WaveRenderer.Target previous = (WaveRenderer.Target) spare.get(renderer);
                assertNotNull(previous);
                scene.musicWeights[red] = scene.musicWeights[blue] = 0;
                scene.musicWeights[canyon] = 1;
                renderer.drawFrame(0, 0, levels);
                assertFalse(disabled[canyon]);
                if (previous.format == GL_RGBA16F) {
                    assertNull(spare.get(renderer));
                    assertEquals(0, previous.texture);
                }
                scene.musicWeights[WallpaperSettings.MUSIC_OFF] = scene.musicWeights[canyon] = .5f;
                renderer.drawFrame(0, 0, levels);
                assertFalse(disabled[canyon]);
                if (previous.format == GL_RGBA16F) assertNull(spare.get(renderer));
                else assertSame(previous, spare.get(renderer));
                assertEquals(GL_NO_ERROR, glGetError());
            }
        } finally {
            renderer.release();
        }
    }

    private static MusicEffect solid(float red, float blue) {
        return (scene, background, light, shortSide, target) -> {
            target.bind();
            glClearColor(red, 0, blue, 1);
            glClear(GL_COLOR_BUFFER_BIT);
        };
    }

    @Test public void failedEffectLeavesWavesOnTheSameOutput() throws Exception {
        WaveScene scene = new WaveScene();
        boolean[] disabled = new boolean[WallpaperSettings.MUSIC_MODES.length];
        WaveRenderer renderer = new WaveRenderer(app, scene, WaveRenderer.Output.DISPLAY_P3, true, disabled);
        try {
            int mode = WallpaperSettings.MUSIC_MODULAR;
            // Compare identical wave frames even if the wall clock ticks during effect startup.
            prefs.edit().putInt(WallpaperSettings.TIME_MODE, 1).apply();
            scene.activate(renderer, WaveScene.Host.FULLSCREEN);
            select(renderer, scene, mode, 0);
            renderer.surfaceChanged(LONG, SHORT);
            float[] spectrum = new float[MusicBands.SNAPSHOT_SIZE];
            renderer.drawFrame(0, 0, spectrum);
            byte[] waves = pixels(LONG, SHORT);

            Field effectsField = WaveRenderer.class.getDeclaredField("effects");
            effectsField.setAccessible(true);
            ((MusicEffect[]) effectsField.get(renderer))[mode] = (state, background, light, shortSide, target) -> {
                throw new IllegalStateException("Test effect failure");
            };
            scene.musicWeights[WallpaperSettings.MUSIC_OFF] = 0;
            scene.musicWeights[mode] = 1;
            renderer.drawFrame(0, 0, spectrum);
            assertTrue(disabled[mode]);
            assertArrayEquals(waves, pixels(LONG, SHORT));
            renderer.drawFrame(0, 0, spectrum);
            assertArrayEquals(waves, pixels(LONG, SHORT));
        } finally {
            renderer.release();
        }
    }

    @Test public void prewarmedGaiaFollowsOutputChangesWithoutRelinking() throws Exception {
        WaveRenderer renderer = new WaveRenderer(app, new WaveScene(), WaveRenderer.Output.DISPLAY_P3, false);
        try {
            Field target = WaveRenderer.class.getDeclaredField("monthlyTarget");
            target.setAccessible(true);
            org.junit.Assume.assumeTrue(((WaveRenderer.Target) target.get(renderer)).format == GL_RGBA16F);
            renderer.warmGaia(false);
            Field gaia = WaveRenderer.class.getDeclaredField("gaia");
            gaia.setAccessible(true);
            WaveRenderer.Program warmed = gaiaProgram((GaiaRenderer) gaia.get(renderer));
            int[] hdr = new int[1];
            for (WaveRenderer.Output output : new WaveRenderer.Output[] {
                    WaveRenderer.Output.DISPLAY_P3, WaveRenderer.Output.HDR10,
                    WaveRenderer.Output.SRGB, WaveRenderer.Output.HDR10, WaveRenderer.Output.DISPLAY_P3}) {
                renderer.setOutput(output);
                assertSame(warmed, gaiaProgram((GaiaRenderer) gaia.get(renderer)));
                glGetUniformiv(warmed.id, warmed.location("uHdr"), hdr, 0);
                assertEquals(output.name(), output == WaveRenderer.Output.HDR10 ? 1 : 0, hdr[0]);
                assertEquals(GL_NO_ERROR, glGetError());
            }
        } finally {
            renderer.release();
        }
    }

    @Test public void gaiaKeepsMapsUntilTheOutgoingFadeFinishes() throws Exception {
        int gaia = WallpaperSettings.MUSIC_GAIA, canyon = WallpaperSettings.MUSIC_CANYON;
        WaveScene scene = new WaveScene();
        WaveRenderer renderer = new WaveRenderer(app, scene, WaveRenderer.Output.SRGB, true);
        try {
            Field earth = WaveRenderer.class.getDeclaredField("gaia");
            Field maps = GaiaRenderer.class.getDeclaredField("maps");
            earth.setAccessible(true);
            maps.setAccessible(true);
            int[] limit = new int[1];
            glGetIntegerv(GL_MAX_TEXTURE_SIZE, limit, 0);
            GaiaMaps.request(app.getAssets(), limit[0]).join();
            renderer.warmGaia(false, 1, 1 << 16);
            GaiaRenderer loaded = (GaiaRenderer) earth.get(renderer);
            WaveRenderer.Program program = gaiaProgram(loaded);
            int first = ((int[]) maps.get(loaded))[0];
            assertTrue(glIsTexture(first));
            renderer.trimInactiveVisualizers(gaia);
            assertTrue("An upload can span several Home frames", glIsTexture(first));
            renderer.trimInactiveVisualizers(canyon);
            assertFalse("A cancelled partial upload should be reclaimed", glIsTexture(first));
            renderer.warmGaia(true);
            assertTrue(loaded.ready());
            int[] original = ((int[]) maps.get(loaded)).clone();

            // While playback is paused, Home is visible but Gaia is still selected.
            renderer.trimInactiveVisualizers(gaia);
            assertFalse(renderer.needsGaiaWarmup());
            for (int id : original) assertTrue(glIsTexture(id));
            renderer.surfaceChanged(LONG, SHORT);
            scene.visualizer = gaia;
            scene.musicWeights[WallpaperSettings.MUSIC_OFF] = 0;
            scene.musicWeights[gaia] = 1;
            renderer.drawFrame(0, 0, null);
            Field glare = WaveRenderer.class.getDeclaredField("addonGlare");
            glare.setAccessible(true);
            AddonGlare glow = (AddonGlare) glare.get(renderer);
            assertTrue(glow.hasTargets());

            scene.visualizer = canyon;
            scene.musicWeights[gaia] = scene.musicWeights[canyon] = .5f;
            renderer.trimInactiveVisualizers(canyon);
            assertTrue(glow.hasTargets());
            for (int id : original) assertTrue("Outgoing Gaia still needs all four maps", glIsTexture(id));

            scene.musicWeights[gaia] = 0;
            scene.musicWeights[canyon] = 1;
            renderer.trimInactiveVisualizers(canyon);
            assertFalse(glow.hasTargets());
            assertTrue(renderer.needsGaiaWarmup());
            for (int id : original) assertFalse("The inactive GPU maps should be freed", glIsTexture(id));
            renderer.warmGaia(true);
            GaiaRenderer resumed = (GaiaRenderer) earth.get(renderer);
            assertTrue(resumed.ready());
            assertSame(program, gaiaProgram(resumed));
            for (int id : (int[]) maps.get(resumed)) assertTrue(glIsTexture(id));
            scene.visualizer = gaia;
            scene.musicWeights[canyon] = 0;
            scene.musicWeights[gaia] = 1;
            renderer.drawFrame(0, 0, null);
            assertTrue("A new visit at the same size must rebuild glare", glow.hasTargets());
            assertEquals(GL_NO_ERROR, glGetError());
        } finally {
            renderer.release();
        }
    }

    @Test public void gaiaRejectedDriverBinaryCompilesFromSource() throws Exception {
        WaveRenderer renderer = new WaveRenderer(app, new WaveScene(), WaveRenderer.Output.SRGB, true);
        Field cache = WaveRenderer.class.getDeclaredField("gaiaBinary");
        cache.setAccessible(true);
        Object previous = cache.get(null);
        try {
            var constructor = cache.getType().getDeclaredConstructor(int.class, ByteBuffer.class);
            constructor.setAccessible(true);
            cache.set(null, constructor.newInstance(-1, ByteBuffer.allocateDirect(4)));
            WaveRenderer.Program recovered = renderer.gaiaProgram();
            int[] linked = new int[1];
            glGetProgramiv(recovered.id, GL_LINK_STATUS, linked, 0);
            assertEquals(GL_TRUE, linked[0]);
            assertEquals(GL_NO_ERROR, glGetError());
        } finally {
            cache.set(null, previous);
            renderer.release();
        }
    }

    @Test public void gaiaSmallGpuMapsOnlyTheSupportedMipChain() throws Exception {
        GaiaMaps limited = new GaiaMaps(app.getAssets(), 256);
        for (GaiaMaps.Map map : limited.maps) {
            assertEquals(256, map.width());
            assertEquals(128, map.height());
            assertEquals(9, map.levels().length);
            assertEquals(256 * 128 / 2, map.levels()[0].remaining());
            for (ByteBuffer mip : map.levels()) {
                assertTrue(mip.isDirect());
                assertTrue(mip.isReadOnly());
            }
        }
    }

    @Test public void tinyGaiaUploadBudgetMakesProgressAcrossFrames() throws Exception {
        WaveRenderer renderer = new WaveRenderer(app, new WaveScene(), WaveRenderer.Output.SRGB, true);
        GaiaRenderer gaia = null;
        try {
            int[] limit = new int[1];
            glGetIntegerv(GL_MAX_TEXTURE_SIZE, limit, 0);
            GaiaMaps.request(app.getAssets(), limit[0]).join();
            gaia = new GaiaRenderer(renderer, app.getAssets(), WaveRenderer.Output.SRGB);
            for (int i = 0; i < 4; i++) gaia.prepare(false, 1, 1 << 20);
            assertFalse("A tiny budget should split large maps across frames", gaia.ready());
            for (int i = 0; i < 512 && !gaia.ready(); i++) gaia.prepare(false, 1, 1 << 20);
            assertTrue("Every budgeted upload must make progress", gaia.ready());
            assertEquals(GL_NO_ERROR, glGetError());
        } finally {
            if (gaia != null) gaia.release();
            renderer.release();
        }
    }

    @Test public void gaiaMapsShowDaylightTwilightAndCityLights() throws Exception {
        WaveRenderer renderer = new WaveRenderer(app, new WaveScene(), WaveRenderer.Output.SRGB, true);
        GaiaRenderer gaia = null;
        WaveRenderer.Target target = null;
        try {
            gaia = new GaiaRenderer(renderer, app.getAssets(), WaveRenderer.Output.SRGB);
            gaia.prepare(false);
            assertFalse("One warmup frame must leave time to draw the outgoing scene", gaia.ready());
            gaia.prepare(true);
            assertTrue("A new surface must be able to present the inherited Gaia frame", gaia.ready());
            target = new WaveRenderer.Target(LONG, SHORT, GL_RGBA8);
            gaia.draw(new GaiaFlight(), 0, 1, target);
            // The emulator can lose the GL_CURRENT_PROGRAM query after a binary cache hit.
            int p = gaiaProgram(gaia).id;
            // Look straight down at 40.72 N, 74.00 W on the production globe.
            glUniform3f(glGetUniformLocation(p, "uEyeDirection"), -.66288f, .65236f, -.36744f);
            glUniform3f(glGetUniformLocation(p, "uForward"), .66288f, -.65236f, .36744f);
            glUniform3f(glGetUniformLocation(p, "uCameraUp"), 0, 1, 0);
            glUniform1f(glGetUniformLocation(p, "uDistance"), 1.08f);
            glUniform3f(glGetUniformLocation(p, "uProjection"), .18f, .1f, .18f);
            glUniform1i(glGetUniformLocation(p, "uFollowSun"), 0);
            int lighting = glGetUniformLocation(p, "uEarthLighting");
            glUniform4f(lighting, .038f, 2.176f, .058f, .036f);
            glUniform2f(glGetUniformLocation(p, "uEarthTone"), 1.16f, 3.289f);
            glUniform2f(glGetUniformLocation(p, "uCloudLighting"), .305f, .353f);
            glUniform2f(glGetUniformLocation(p, "uGlintPower"), 10, 20);
            fixtureSun(p, -2.63545f, .71070f);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            byte[] day = pixels(LONG, SHORT);
            fixtureSun(p, .50615f, -.71070f);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            byte[] night = pixels(LONG, SHORT);
            assertTrue("Daylight must resolve surface detail", channelRange(day) > 30);
            assertTrue("Night must change the mapped surface", differentPixels(day, night) > LONG * SHORT / 2);
            int lamps = 0, dimmerThanDaylight = 0;
            for (int i = 0; i < night.length; i += 4) {
                int red = night[i] & 255, blue = night[i+2] & 255;
                if (red > 32 && red > blue + 12) {
                    lamps++;
                    if (2 * red < (day[i] & 255)) dimmerThanDaylight++;
                }
            }
            assertTrue("New York's warm city lights should stand out in full night", lamps > LONG * SHORT / 20);
            assertTrue("City lights should be dimmer than the same ground in daylight at equal exposure",
                    dimmerThanDaylight > .95 * lamps);
            // At dusk in the Sahara, isolate light reflected by the ground from the sky and clouds.
            glUniform3f(glGetUniformLocation(p, "uEyeDirection"), -.47410f, .39073f, .78903f);
            glUniform3f(glGetUniformLocation(p, "uForward"), .47410f, -.39073f, -.78903f);
            fixtureSun(p, .51343f, -.01172f);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            byte[] twilight = pixels(LONG, SHORT);
            glUniform4f(lighting, 0, 2.176f, .058f, .036f);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            assertTrue("Twilight must retain mapped terrain",
                    differentPixels(twilight, pixels(LONG, SHORT)) > LONG * SHORT / 4);
            // Pull back until the sky is visible. Varying the stars must leave the entire
            // input to the glare chain unchanged, including the solar share in alpha.
            glUniform1f(glGetUniformLocation(p, "uDistance"), 12);
            glUniform3f(glGetUniformLocation(p, "uStarLight"), .000302f, 2.1493f, .217f);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            byte[] withoutStars = pixels(LONG, SHORT);
            glUniform2f(glGetUniformLocation(p, "uGain"), 1, 1);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            assertArrayEquals(withoutStars, pixels(LONG, SHORT));
            glUniform2f(glGetUniformLocation(p, "uGain"), 1, 0);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            assertTrue("Disabling Earth bypasses glare but keeps the stars", channelRange(pixels(LONG, SHORT)) > 2);
        } finally {
            WaveRenderer.dispose(target);
            if (gaia != null) gaia.release();
            renderer.release();
        }
    }

    // The recorded fixture places world +Z at 45 degrees east, independent of the test clock.
    private static WaveRenderer.Program gaiaProgram(GaiaRenderer gaia) throws ReflectiveOperationException {
        Field program = GaiaRenderer.class.getDeclaredField("program");
        program.setAccessible(true);
        return (WaveRenderer.Program) program.get(gaia);
    }

    private static void fixtureSun(int program, float yaw, float latitude) {
        glUniform2f(glGetUniformLocation(program, "uSunAngles"), yaw, latitude);
        glUniform2f(glGetUniformLocation(program, "uSubsolar"), (float) (Math.PI * .75) - yaw, latitude);
    }

    private void select(WaveRenderer renderer, WaveScene scene, int mode, int variant) {
        prefs.edit().putInt(WallpaperSettings.MUSIC_VISUALIZER, mode)
                .putInt(WallpaperSettings.variantKey(mode), variant).putInt(WallpaperSettings.PARTICLES, 0).apply();
        WallpaperSettings settings = WallpaperSettings.read(prefs);
        renderer.applySettings(settings);
        scene.configure(settings);
        scene.setVisualizer(renderer, mode);
    }

    private static byte[][] render(Context app, WallpaperSettings settings, String label) {
        WaveScene scene = new WaveScene();
        WaveRenderer renderer = new WaveRenderer(app, scene, WaveRenderer.Output.SRGB, true);
        try {
            renderer.applySettings(settings);
            scene.configure(settings);
            renderer.surfaceChanged(LONG, SHORT);
            scene.activate(renderer, WaveScene.Host.FULLSCREEN);
            scene.setVisualizer(renderer, settings.musicVisualizer);
            float[] spectrum = new float[MusicBands.SNAPSHOT_SIZE];
            MusicSnapshots history = new MusicSnapshots();
            byte[][] frames = new byte[2][];
            int[] ranges = {-1, -1};
            for (int tick = 0; tick <= 469; tick++) {
                Arrays.fill(spectrum, 0, MusicBands.CANYON_LEVELS, .5f);
                for (int band = 0; band < MusicBands.INPUTS; band++) {
                    spectrum[MusicBands.CANYON_LEVELS + band] = (tick + band * 3) % 48 < 16 ? .9f : .04f;
                }
                long timestamp = (tick + 1) * 16_666_667L;
                history.record(timestamp, spectrum);
                scene.advance(renderer, timestamp, null, timestamp, spectrum, history);
                // Submit a transition frame before checking the fully visible visualizer.
                if (tick == 2) renderer.drawFrame(1f/60, scene.visualizerDelta, spectrum);
                if (tick == 151 || tick == 240 || tick == 469) {
                    assertEquals(label, 1f, scene.musicWeights[settings.musicVisualizer], 0);
                    for (int i = 0; i < frames.length; i++) {
                        int width = i == 0 ? LONG : SHORT, height = i == 0 ? SHORT : LONG;
                        renderer.surfaceChanged(width, height);
                        renderer.drawFrame(1f/60, scene.visualizerDelta, spectrum);
                        byte[] image = pixels(width, height);
                        int range = channelRange(image);
                        if (range > ranges[i]) {
                            frames[i] = image;
                            ranges[i] = range;
                        }
                    }
                }
            }
            return frames;
        } finally {
            renderer.release();
        }
    }

    private static byte[] pixels(int width, int height) {
        ByteBuffer pixels = ByteBuffer.allocateDirect(4 * width * height);
        glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
        assertEquals(GL_NO_ERROR, glGetError());
        byte[] image = new byte[pixels.capacity()];
        pixels.get(image);
        return image;
    }

    private static int differentPixels(byte[] frame, byte[] previous) {
        int changed = 0;
        for (int i = 0; i < frame.length; i += 4) {
            for (int channel = 0; channel < 3; channel++) {
                if (Math.abs((frame[i+channel] & 255) - (previous[i+channel] & 255)) > 4) {
                    changed++;
                    break;
                }
            }
        }
        return changed;
    }

    // Each channel must vary spatially. A flat background can still have three very different components.
    private static int channelRange(byte[] frame) {
        int range = 0;
        for (int channel = 0; channel < 3; channel++) {
            int min = 255, max = 0;
            for (int i = channel; i < frame.length; i += 4) {
                min = Math.min(min, frame[i] & 255);
                max = Math.max(max, frame[i] & 255);
            }
            range = Math.max(range, max - min);
        }
        return range;
    }
}
