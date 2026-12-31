// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeFalse;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.SystemClock;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceHolder;
import androidx.test.platform.app.InstrumentationRegistry;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.Test;

public final class SurfaceRedrawTest {
    @Test public void onlyTheLastQueuedShowStartsAnimation() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Display display = app.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        WaveRenderHost host = new WaveRenderHost(app, display, WaveScene.Host.PREVIEW);
        CountDownLatch resume = new CountDownLatch(1);
        try (ImageReader reader = ImageReader.newInstance(480, 240, PixelFormat.RGBA_8888, 3)) {
            host.surfaceCreated(reader.getSurface());
            host.surfaceChanged(480, 240);
            Handler queue = (Handler) hostField("handler").get(host);
            Field posted = hostField("framePosted");
            FutureTask<Boolean> first = new FutureTask<>(() -> posted.getBoolean(host));
            FutureTask<Boolean> hidden = new FutureTask<>(() -> posted.getBoolean(host));
            FutureTask<Boolean> last = new FutureTask<>(() -> posted.getBoolean(host));
            // Hold the queue as a slow swap would while the launcher changes visibility.
            queue.post(() -> {
                try {
                    resume.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            host.setVisible(true);
            queue.post(first);
            host.setVisible(false);
            queue.post(hidden);
            host.setVisible(true);
            queue.post(last);
            resume.countDown();
            assertEquals(false, first.get(5, TimeUnit.SECONDS));
            assertEquals(false, hidden.get(5, TimeUnit.SECONDS));
            assertEquals(true, last.get(5, TimeUnit.SECONDS));
            host.setVisible(false);
            host.surfaceDestroyed();
        } finally {
            resume.countDown();
            host.close();
        }
    }

    @Test public void onlySceneOwnerObservesPlayback() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Display display = app.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        // A preview gives this test a private scene on which to simulate the fullscreen handoff.
        WaveRenderHost host = new WaveRenderHost(app, display, WaveScene.Host.PREVIEW);
        try (ImageReader reader = ImageReader.newInstance(240, 120, PixelFormat.RGBA_8888, 3)) {
            WaveScene scene = (WaveScene) hostField("scene").get(host);
            Handler queue = (Handler) hostField("handler").get(host);
            Object playback = hostField("playback").get(host);
            Field listening = MusicPlayback.class.getDeclaredField("listening");
            listening.setAccessible(true);
            Object fullscreen = new Object();
            host.previewCanyon(true);
            host.surfaceCreated(reader.getSurface());
            host.surfaceChanged(reader.getWidth(), reader.getHeight());
            for (boolean covered : new boolean[]{true, false}) {
                synchronized (scene) {
                    if (covered) scene.activate(fullscreen, WaveScene.Host.FULLSCREEN);
                    else scene.deactivate(fullscreen);
                }
                host.setVisible(true);
                FutureTask<Boolean> check = new FutureTask<>(() -> listening.getBoolean(playback));
                queue.post(check);
                assertEquals(!covered, check.get(5, TimeUnit.SECONDS));
                host.setVisible(false);
            }
        } finally {
            host.close();
        }
    }

    @SuppressWarnings("deprecation")
    @Test public void canyonPreviewTiltFollowsDisplayWhenSurfaceHasTheOppositeAspect() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Display display = app.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        Point size = new Point();
        display.getRealSize(size);
        boolean portrait = size.x < size.y;
        WaveRenderHost host = new WaveRenderHost(app, display, WaveScene.Host.PREVIEW);
        try {
            host.surfaceChanged(portrait ? 480 : 240, portrait ? 240 : 480);
            FutureTask<Float> pitch = new FutureTask<>(() -> {
                WaveScene scene = (WaveScene) hostField("scene").get(host);
                Field tilt = WaveScene.class.getDeclaredField("canyonTiltY");
                tilt.setAccessible(true);
                tilt.setFloat(scene, .4f);
                return scene.canyonPitch();
            });
            ((Handler) hostField("handler").get(host)).post(pitch);
            assertEquals(portrait ? -.4f : .4f, pitch.get(5, TimeUnit.SECONDS), 0);
        } finally {
            host.close();
        }
    }

    @Test public void unsupportedWideOutputFallsBackToSrgb() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Display display = app.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        assumeFalse(display.isWideColorGamut() || WaveRenderHost.supportsHdr10(display));
        String file = "output-fallback-test";
        SharedPreferences prefs = app.getSharedPreferences(file, Context.MODE_PRIVATE);
        prefs.edit().clear().putInt(WallpaperSettings.HDR, WallpaperSettings.HDR_ALWAYS).commit();
        Context context = new ContextWrapper(app) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) { return prefs; }
        };
        try (ImageReader reader = ImageReader.newInstance(480, 240, PixelFormat.RGBA_8888, 3)) {
            WaveRenderHost host = new WaveRenderHost(context, display, WaveScene.Host.PREVIEW);
            try {
                // Report wide support on the test display while its EGL window still rejects these formats.
                Field hdr = hostField("displayHdr"), p3 = hostField("displayP3");
                FutureTask<Void> reportWide = new FutureTask<>(() -> {
                    hdr.setBoolean(host, true);
                    p3.setBoolean(host, true);
                    return null;
                });
                ((Handler) hostField("handler").get(host)).post(reportWide);
                reportWide.get(5, TimeUnit.SECONDS);
                SurfaceHolder holder = holder(reader.getSurface());
                host.surfaceCreated(holder);
                host.surfaceChanged(holder, PixelFormat.RGBA_8888, 480, 240);
                CountDownLatch finished = new CountDownLatch(1);
                host.surfaceRedrawNeededAsync(holder, finished::countDown);
                if (!finished.await(20, TimeUnit.SECONDS)) throw new AssertionError("Missing redraw after fallback");
                expectFrame(reader);
                assertEquals(WaveRenderer.Output.SRGB, hostField("output").get(host));
                assertEquals(WallpaperSettings.HDR_ALWAYS, WallpaperSettings.read(prefs).hdrMode);
            } finally {
                host.close();
            }
        } finally {
            app.deleteSharedPreferences(file);
        }
    }

    @Test public void hiddenRedrawSubmitsBeforeCompletionAndRecoversFromAStall() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context app = instrumentation.getTargetContext();
        String preferenceFile = "surface-redraw-test";
        SharedPreferences preferences = app.getSharedPreferences(preferenceFile, Context.MODE_PRIVATE);
        Context context = new ContextWrapper(app) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) { return preferences; }
        };
        preferences.edit().clear().putInt(WallpaperSettings.HDR, WallpaperSettings.HDR_OFF).apply();
        try {
            FutureTask<Void> check = new FutureTask<>(() -> {
                checkRedraw(context);
                return null;
            });
            instrumentation.runOnMainSync(check);
            check.get();
        } finally {
            app.deleteSharedPreferences(preferenceFile);
        }
    }

    private static void checkRedraw(Context context) throws Exception {
        Display display = context.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        WaveRenderHost host = new WaveRenderHost(context, display, WaveScene.Host.WALLPAPER);
        try (ImageReader reader = ImageReader.newInstance(480, 240, PixelFormat.RGBA_8888, 3)) {
            // The default display retains the last full-screen test's visualizer.
            // Exercise the cold Waves redraw without inheriting a Canyon or Gaia fade.
            WaveScene scene = (WaveScene) hostField("scene").get(host);
            synchronized (scene) { scene.pauseForBatterySaver(); }
            SurfaceHolder holder = holder(reader.getSurface());
            host.surfaceCreated(holder);
            host.surfaceChanged(holder, PixelFormat.RGBA_8888, 480, 240);
            host.surfaceRedrawNeeded(holder);
            expectFrame(reader);

            CountDownLatch finished = new CountDownLatch(1);
            host.surfaceRedrawNeededAsync(holder, finished::countDown);
            if (!finished.await(20, TimeUnit.SECONDS)) throw new AssertionError("Missing full redraw completion");
            expectFrame(reader);

            // Hold the render queue after its next swap. A legacy redraw must return on timeout
            // and must not submit the abandoned request once the queue resumes.
            CountDownLatch blocked = new CountDownLatch(1);
            CountDownLatch resume = new CountDownLatch(1);
            host.surfaceRedrawNeededAsync(holder, () -> {
                blocked.countDown();
                try {
                    if (!resume.await(5, TimeUnit.SECONDS)) throw new AssertionError("Render queue still blocked");
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            });
            try {
                if (!blocked.await(2, TimeUnit.SECONDS)) throw new AssertionError("Render queue didn't start");
                expectFrame(reader);
                host.surfaceRedrawNeeded(holder);
                expectNoFrame(reader);
            } finally {
                resume.countDown();
            }
            host.surfaceRedrawNeeded(holder);
            expectFrame(reader);
            expectNoFrame(reader);

            host.surfaceDestroyed(holder);
            host.surfaceRedrawNeeded(holder);
            try (ImageReader replacement = ImageReader.newInstance(480, 240, PixelFormat.RGBA_8888, 3)) {
                SurfaceHolder resumed = holder(replacement.getSurface());
                host.surfaceCreated(resumed);
                host.surfaceChanged(resumed, PixelFormat.RGBA_8888, 480, 240);
                CountDownLatch redraw = new CountDownLatch(1);
                host.surfaceRedrawNeededAsync(resumed, redraw::countDown);
                if (!redraw.await(20, TimeUnit.SECONDS)) throw new AssertionError("Missing redraw after EGL recreation");
                expectFrame(replacement);
                host.surfaceDestroyed(resumed);
            }
            closeWhileSceneIsBusy(host);
            CountDownLatch closed = new CountDownLatch(1);
            host.surfaceRedrawNeededAsync(holder, closed::countDown);
            if (closed.getCount() != 0) throw new AssertionError("Redraw after close didn't complete");
            expectNoFrame(reader);
        } finally {
            host.close();
        }
    }

    private static void closeWhileSceneIsBusy(WaveRenderHost host) throws Exception {
        Object scene = hostField("scene").get(host);
        CountDownLatch locked = new CountDownLatch(1), release = new CountDownLatch(1);
        Thread render = new Thread(() -> {
            synchronized (scene) {
                locked.countDown();
                try {
                    release.await(4, TimeUnit.SECONDS);
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                }
            }
        });
        render.start();
        try {
            if (!locked.await(2, TimeUnit.SECONDS)) throw new AssertionError("Could not hold scene lock");
            long start = SystemClock.uptimeMillis();
            host.close();
            if (SystemClock.uptimeMillis() - start >= 1000)
                throw new AssertionError("Closing the wallpaper waited for the scene lock");
        } finally {
            release.countDown();
            render.join();
        }
    }

    private static Field hostField(String name) throws ReflectiveOperationException {
        Field field = WaveRenderHost.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static SurfaceHolder holder(Surface surface) {
        return (SurfaceHolder) Proxy.newProxyInstance(SurfaceHolder.class.getClassLoader(),
                new Class<?>[]{SurfaceHolder.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getSurface")) return surface;
                    throw new AssertionError(method.getName());
                });
    }

    private static void expectFrame(ImageReader reader) {
        try (Image image = reader.acquireNextImage()) {
            if (image == null || image.getWidth() != 480 || image.getHeight() != 240)
                throw new AssertionError("Redraw completed before the buffer was submitted");
            ByteBuffer pixels = image.getPlanes()[0].getBuffer();
            if ((pixels.get(0) | pixels.get(1) | pixels.get(2)) == 0)
                throw new AssertionError("Redraw submitted an empty backdrop");
        }
    }

    private static void expectNoFrame(ImageReader reader) {
        try (Image image = reader.acquireNextImage()) {
            if (image != null) throw new AssertionError("Unexpected redraw");
        }
    }
}
