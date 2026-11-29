// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.media.Image;
import android.media.ImageReader;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Display;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.InputStream;
import java.nio.ByteBuffer;
import org.junit.Assume;
import org.junit.Test;

/** Opt in on a test emulator with instrumentation argument "-e batterySaver true". */
public final class BatterySaverTest {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();

    @Test public void canyonPreviewPausesOnARealSurfaceAndRestarts() throws Exception {
        Assume.assumeTrue("Changes the test emulator's battery state",
                "true".equals(InstrumentationRegistry.getArguments().getString("batterySaver")));
        Assume.assumeTrue("Requires an emulator", "1".equals(shell("getprop ro.kernel.qemu").trim()));
        Assume.assumeFalse("Keep any pre-existing simulated battery state",
                shell("dumpsys battery").contains("UPDATES STOPPED"));
        Context app = instrumentation.getTargetContext();
        PowerManager power = app.getSystemService(PowerManager.class);
        boolean wasSaving = power.isPowerSaveMode();
        String file = "battery-saver-test";
        SharedPreferences prefs = app.getSharedPreferences(file, Context.MODE_PRIVATE);
        Context context = new ContextWrapper(app) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) { return prefs; }
        };
        prefs.edit().clear().putInt(WallpaperSettings.HDR, WallpaperSettings.HDR_OFF)
                .putInt(WallpaperSettings.MUSIC_VISUALIZER, WallpaperSettings.MUSIC_CANYON).commit();
        try (ImageReader reader = ImageReader.newInstance(240, 120, PixelFormat.RGBA_8888, 3)) {
            shell("cmd battery unplug");
            setSaver(power, true);
            Display display = app.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
            WaveRenderHost host = new WaveRenderHost(context, display, WaveScene.Host.PREVIEW);
            try {
                host.previewCanyon(true);
                host.surfaceCreated(reader.getSurface());
                host.surfaceChanged(reader.getWidth(), reader.getHeight());
                host.setVisible(true);
                try (Image still = awaitFrame(reader)) {
                    assertTrue("Missing visible wallpaper while starting in Battery Saver", hasColour(still));
                }
                assertQuiet(reader);

                setSaver(power, false);
                awaitAnimation(reader);
                setSaver(power, true);
                awaitQuietAfterSwitch(reader);
                assertEquals(WallpaperSettings.MUSIC_CANYON, WallpaperSettings.read(prefs).musicVisualizer);
                setSaver(power, false);
                awaitAnimation(reader);
            } finally {
                host.close();
            }
        } finally {
            try { setSaver(power, wasSaving); }
            finally {
                shell("cmd battery reset");
                app.deleteSharedPreferences(file);
            }
        }
    }

    private void setSaver(PowerManager power, boolean saving) throws Exception {
        long end = SystemClock.uptimeMillis() + 5000;
        do {
            // Unplugging is asynchronous. Android can reject the first request while still charging.
            shell("cmd power set-mode " + (saving ? "1" : "0"));
            SystemClock.sleep(200);
        } while (power.isPowerSaveMode() != saving && SystemClock.uptimeMillis() < end);
        assertEquals("Android power mode", saving, power.isPowerSaveMode());
    }

    private String shell(String command) throws Exception {
        try (InputStream stream = new ParcelFileDescriptor.AutoCloseInputStream(
                instrumentation.getUiAutomation().executeShellCommand(command));
             java.util.Scanner scanner = new java.util.Scanner(stream, "UTF-8").useDelimiter("\\A")) {
            return scanner.hasNext() ? scanner.next() : "";
        }
    }

    private static Image awaitFrame(ImageReader reader) {
        long end = SystemClock.uptimeMillis() + 30000;
        do {
            Image image = reader.acquireLatestImage();
            if (image != null) return image;
            SystemClock.sleep(15);
        } while (SystemClock.uptimeMillis() < end);
        return null;
    }

    private static boolean hasColour(Image image) {
        if (image == null) return false;
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer rgba = plane.getBuffer();
        for (int y = 0; y < image.getHeight(); y += 8) {
            for (int x = 0; x < image.getWidth(); x += 8) {
                int p = y * plane.getRowStride() + x * plane.getPixelStride();
                if ((rgba.get(p) | rgba.get(p + 1) | rgba.get(p + 2)) != 0) return true;
            }
        }
        return false;
    }

    private static void awaitAnimation(ImageReader reader) {
        long previous = Long.MIN_VALUE;
        for (int i = 0; i < 4; i++) {
            try (Image image = awaitFrame(reader)) {
                assertNotNull("Rendering did not resume at frame " + i, image);
                long now = image.getTimestamp();
                assertTrue("Repeated frame timestamp", now > previous);
                previous = now;
            }
        }
    }

    private static void assertQuiet(ImageReader reader) {
        long end = SystemClock.uptimeMillis() + 2000;
        while (SystemClock.uptimeMillis() < end) {
            try (Image unexpected = reader.acquireLatestImage()) {
                if (unexpected != null) throw new AssertionError("Still submitting frames in Battery Saver");
            }
            SystemClock.sleep(25);
        }
    }

    private static void awaitQuietAfterSwitch(ImageReader reader) {
        // A slow GPU can finish an in-flight Canyon frame before submitting the still wallpaper.
        long start = SystemClock.uptimeMillis();
        long lastFrame = start;
        do {
            try (Image frame = reader.acquireLatestImage()) {
                if (frame != null) lastFrame = SystemClock.uptimeMillis();
            }
            if (SystemClock.uptimeMillis() - lastFrame > 3000) return;
            SystemClock.sleep(25);
        } while (SystemClock.uptimeMillis() - start < 30000);
        throw new AssertionError("Rendering continued after enabling Battery Saver");
    }
}
