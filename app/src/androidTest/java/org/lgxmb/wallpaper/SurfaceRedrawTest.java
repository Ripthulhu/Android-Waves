// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.media.Image;
import android.media.ImageReader;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceHolder;
import androidx.test.platform.app.InstrumentationRegistry;
import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.Test;

public final class SurfaceRedrawTest {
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
            SurfaceHolder holder = holder(reader.getSurface());
            host.surfaceCreated(holder);
            host.surfaceChanged(holder, PixelFormat.RGBA_8888, 480, 240);
            host.surfaceRedrawNeeded(holder);
            expectFrame(reader);

            CountDownLatch finished = new CountDownLatch(1);
            host.surfaceRedrawNeededAsync(holder, finished::countDown);
            if (!finished.await(2, TimeUnit.SECONDS)) throw new AssertionError("Missing redraw completion");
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
            host.close();
            CountDownLatch closed = new CountDownLatch(1);
            host.surfaceRedrawNeededAsync(holder, closed::countDown);
            if (closed.getCount() != 0) throw new AssertionError("Redraw after close didn't complete");
            expectNoFrame(reader);
        } finally {
            host.close();
        }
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
        }
    }

    private static void expectNoFrame(ImageReader reader) {
        try (Image image = reader.acquireNextImage()) {
            if (image != null) throw new AssertionError("Unexpected redraw");
        }
    }
}
