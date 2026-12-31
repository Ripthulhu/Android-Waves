// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import static org.lgxmb.wallpaper.WallpaperSettings.*;
import static org.junit.Assert.*;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.SystemClock;
import android.util.SparseArray;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.test.platform.app.InstrumentationRegistry;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.Test;

public final class ControllerInputTest {
    private static final int PAD = 31719;
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private VisualizerActivity activity;
    private WaveRenderHost host;
    private Handler render;
    private WaveScene scene;

    @Test public void fullScreenControllerCyclesThroughWavesAndSteersCanyon() throws Exception {
        Context context = instrumentation.getTargetContext();
        SharedPreferences prefs = WallpaperSettings.preferences(context);
        Map<String, ?> original = prefs.getAll();
        // Force a new starting preset even if an active wallpaper shares this display's flight.
        int start = prefs.getInt(CANYON_PRESET, 0) == 4 ? 5 : 4;
        try {
            assertTrue(prefs.edit().putInt(MUSIC_VISUALIZER, MUSIC_WAVE)
                    .putInt(CANYON_GROUP, CanyonPresets.VOYAGE).putInt(CANYON_PRESET, start).commit());
            activity = (VisualizerActivity) instrumentation.startActivitySync(
                    new Intent(context, VisualizerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            // Android's first-use immersive tutorial takes focus away from the controller.
            instrumentation.runOnMainSync(() -> WindowCompat.getInsetsController(
                    activity.getWindow(), activity.getWindow().getDecorView())
                    .show(WindowInsetsCompat.Type.systemBars()));
            host = (WaveRenderHost) field(activity, "host");
            render = (Handler) field(host, "handler");
            scene = (WaveScene) field(host, "scene");
            ControllerInput controller = (ControllerInput) field(activity, "controller");
            awaitScene(MUSIC_WAVE, -1);

            dispatch(() -> key(KeyEvent.KEYCODE_BUTTON_X, InputDevice.SOURCE_KEYBOARD, 0));
            assertEquals(MUSIC_WAVE, host.visualizerForGestures());
            dispatch(() -> {
                controller.focus(false);
                press(KeyEvent.KEYCODE_BUTTON_R1);
                controller.focus(true);
            });
            assertEquals(MUSIC_WAVE, host.visualizerForGestures());

            dispatch(() -> press(KeyEvent.KEYCODE_BUTTON_L1));
            awaitScene(MUSIC_OFF, -1);
            assertEquals("Regular Waves is temporary", MUSIC_WAVE, prefs.getInt(MUSIC_VISUALIZER, -1));
            // Three-finger taps still wrap directly from the last visualizer to Purple.
            assertEquals(MUSIC_WAVE, nextVisualizer(MUSIC_FIBRE, new boolean[MUSIC_MODES.length]));
            dispatch(() -> press(KeyEvent.KEYCODE_BUTTON_X));
            awaitScene(MUSIC_WAVE, -1);
            dispatch(() -> press(KeyEvent.KEYCODE_BUTTON_R1));
            awaitScene(MUSIC_CANYON, start);
            dispatch(() -> {
                // A pad held when it appears must return to neutral before steering.
                joystick(PAD, 1, 0, 0, 0);
                assertLook(controller, 0, 0);
                joystick(PAD, 0, 0, 0, 0);
                joystick(PAD, 1, 0, 0, 0);
                joystick(PAD + 1, 0, 0, 0, 0);
                joystick(PAD + 1, 0, -.7f, 0, 0);
                assertLook(controller, 1, 0);
                controller.onInputDeviceRemoved(PAD);
                assertLook(controller, 0, 1);
                controller.focus(false);
                assertLook(controller, 0, 0);
                controller.focus(true);
            });

            dispatch(() -> {
                // A focused picker must receive both the press and release despite stick drift.
                assertFalse(hat(controller, .01f, 1, true));
                assertFalse(hat(controller, -.01f, 0, true));
                assertLook(controller, 0, 0);
                // Synthetic input has no hardware descriptor. Recreate a physical pad's
                // initial waiting state before sending a direction held across refocus.
                try {
                    Object pad = ((SparseArray<?>) field(controller, "pads")).get(PAD);
                    Field armed = pad.getClass().getDeclaredField("hatArmed");
                    armed.setAccessible(true);
                    armed.setBoolean(pad, false);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
                assertTrue(hat(controller, .3f, 1, false));
                assertTrue(hat(controller, 0, 1, false));
            });
            assertPreset(start);
            dispatch(() -> {
                hat(controller, 0, 0, false);
                hat(controller, 0, 1, false);
                hat(controller, 0, 1, false);
            });
            assertPreset(start + 1);
            dispatch(() -> {
                hat(controller, 0, -1, false);
                hat(controller, 0, 0, false);
            });
            assertPreset(start);

            dispatch(() -> {
                press(KeyEvent.KEYCODE_BUTTON_A);
                key(KeyEvent.KEYCODE_BUTTON_A, InputDevice.SOURCE_GAMEPAD, 1);
                stick(0, 0);
                stick(69, 0);
            });
            assertPreset(start + 1);
            dispatch(() -> {
                stick(70, 0);
                stick(66, 0);
                stick(96, 0);
            });
            assertPreset(start + 2);
            dispatch(() -> stick(-70, 0)); // Direct reversal, without crossing neutral.
            assertPreset(start + 1);
            dispatch(() -> {
                stick(-65, 0);
                stick(-70, 0);
            });
            assertPreset(start);
            dispatch(() -> press(KeyEvent.KEYCODE_DPAD_RIGHT));
            assertPreset(start + 1);
            dispatch(() -> stick(0, -80));
            synchronized (scene) {
                assertNotEquals(CanyonPresets.VOYAGE, field(scene.canyonTerrain.flight, "group"));
            }
            assertEquals(start, prefs.getInt(CANYON_PRESET, -1));
            assertEquals(CanyonPresets.VOYAGE, prefs.getInt(CANYON_GROUP, -1));
        } finally {
            if (activity != null) instrumentation.runOnMainSync(activity::finish);
            SharedPreferences.Editor restore = prefs.edit();
            for (String key : new String[]{MUSIC_VISUALIZER, CANYON_GROUP, CANYON_PRESET}) {
                if (original.get(key) instanceof Integer value) restore.putInt(key, value);
                else restore.remove(key);
            }
            assertTrue(restore.commit());
        }
    }

    private void awaitScene(int mode, int preset) {
        long deadline = SystemClock.uptimeMillis() + 60_000;
        boolean[] focused = {false};
        do {
            instrumentation.runOnMainSync(() -> focused[0] = activity.hasWindowFocus());
            synchronized (scene) {
                if (focused[0] && scene.isOwner(host) && scene.visualizer == mode
                        && (preset < 0 || atPreset(preset))) return;
            }
            SystemClock.sleep(16);
        } while (SystemClock.uptimeMillis() < deadline);
        fail("Full-screen scene did not reach mode " + mode + ", preset " + preset);
    }

    // These Voyage presets have distinct audio offsets, exposing the actual flight target even mid-fade.
    private boolean atPreset(int index) {
        return scene.canyonTerrain != null && scene.canyonTerrain.flight.audioLeadMs(0)
                == CanyonPresets.audioLeadMs(CanyonPresets.VOYAGE, index);
    }

    private void assertPreset(int index) {
        synchronized (scene) {
            assertTrue("Expected Voyage index " + index, atPreset(index));
        }
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private void dispatch(Runnable input) throws InterruptedException {
        instrumentation.runOnMainSync(input);
        // Wait for all commands, including any accidental repeats, before checking their effect.
        CountDownLatch drained = new CountDownLatch(1);
        assertTrue(render.post(drained::countDown));
        assertTrue("Controller commands did not drain", drained.await(60, TimeUnit.SECONDS));
    }

    private void press(int code) {
        key(code, InputDevice.SOURCE_GAMEPAD, 0);
    }

    private void key(int code, int source, int repeat) {
        long now = SystemClock.uptimeMillis();
        activity.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, repeat, 0, PAD, 0, 0, source));
        activity.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, 0, PAD, 0, 0, source));
    }

    private void stick(int x, int y) {
        joystick(PAD, 0, 0, x, y);
    }

    private static void assertLook(ControllerInput controller, int right, int up) {
        ControllerMotion motion = new ControllerMotion();
        controller.readStick(motion);
        WaveScene probe = new WaveScene();
        probe.visualizer = MUSIC_CANYON;
        probe.musicWeights[MUSIC_CANYON] = 1;
        probe.visualizerDelta = 1f / 60;
        motion.applyCanyon(probe, 0, 0);
        assertEquals(right, (int) Math.signum(probe.canyonTiltX));
        assertEquals(up, (int) Math.signum(probe.canyonPitch()));
    }

    private void joystick(int id, float leftX, float leftY, int x, int y) {
        MotionEvent event = axesEvent(id, leftX, leftY, x, y, 0);
        try {
            activity.dispatchGenericMotionEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static boolean hat(ControllerInput controller, float drift, int hatX, boolean navigating) {
        MotionEvent event = axesEvent(PAD, drift, 0, 0, 0, hatX);
        try {
            return controller.motion(event, navigating);
        } finally {
            event.recycle();
        }
    }

    private static MotionEvent axesEvent(int id, float leftX, float leftY, int x, int y, int hatX) {
        long now = SystemClock.uptimeMillis();
        MotionEvent.PointerProperties pointer = new MotionEvent.PointerProperties();
        pointer.id = 0;
        MotionEvent.PointerCoords axes = new MotionEvent.PointerCoords();
        axes.x = leftX;
        axes.y = leftY;
        axes.setAxisValue(MotionEvent.AXIS_Z, x / 128f);
        axes.setAxisValue(MotionEvent.AXIS_RZ, y / 128f);
        axes.setAxisValue(MotionEvent.AXIS_HAT_X, hatX);
        return MotionEvent.obtain(now, now, MotionEvent.ACTION_MOVE, 1,
                new MotionEvent.PointerProperties[]{pointer}, new MotionEvent.PointerCoords[]{axes},
                0, 0, 1, 1, id, 0, InputDevice.SOURCE_JOYSTICK, 0);
    }
}
