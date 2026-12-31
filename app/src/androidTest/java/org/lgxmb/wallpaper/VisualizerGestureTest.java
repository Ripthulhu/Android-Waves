// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.ViewGroup;
import androidx.test.platform.app.InstrumentationRegistry;
import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.Test;

public final class VisualizerGestureTest {
    @Test public void threeFingersSwitchFamiliesAndOneFingerCyclesVariations() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        SharedPreferences prefs = WallpaperSettings.preferences(context);
        String key = WallpaperSettings.MUSIC_VISUALIZER;
        int alien = WallpaperSettings.MUSIC_ALIEN_CONTACT;
        String variationKey = WallpaperSettings.variantKey(alien);
        boolean hadSelection = prefs.contains(key);
        int original = prefs.getInt(key, WallpaperSettings.MUSIC_CANYON);
        boolean hadVariation = prefs.contains(variationKey);
        int originalVariation = prefs.getInt(variationKey, 0);
        VisualizerActivity activity = null;
        try {
            assertTrue(prefs.edit().putInt(key, WallpaperSettings.MUSIC_GAIA)
                    .putInt(variationKey, WallpaperSettings.variantCount(alien) - 1).commit());
            Intent intent = new Intent(context, VisualizerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity = (VisualizerActivity) instrumentation.startActivitySync(intent);
            awaitSurface(instrumentation, activity);
            tapAndExpect(instrumentation, activity, prefs, key, WallpaperSettings.MUSIC_FILAMENTS, 3);
            awaitVisualizer(activity, WallpaperSettings.MUSIC_FILAMENTS);
            // Tap the incoming Alien variation before Filaments has finished fading.
            tapAndExpect(instrumentation, activity, prefs, variationKey, 0, 3, 1);
            tapAndExpect(instrumentation, activity, prefs, variationKey, 1, 1);
            assertEquals(alien, prefs.getInt(key, -1));
        } finally {
            if (activity != null) instrumentation.runOnMainSync(activity::finish);
            SharedPreferences.Editor restore = prefs.edit();
            if (hadSelection) restore.putInt(key, original);
            else restore.remove(key);
            if (hadVariation) restore.putInt(variationKey, originalVariation);
            else restore.remove(variationKey);
            assertTrue(restore.commit());
        }
    }

    /** Run with -e roomTone true while feeding a test tone into the emulator's virtual mic. */
    @Test public void roomAudioMovesCanyonAndStopsWhenTheNormalVisualizerOpens() throws Exception {
        assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("roomTone")));
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        AudioManager audio = context.getSystemService(AudioManager.class);
        SharedPreferences prefs = WallpaperSettings.preferences(context);
        String key = WallpaperSettings.MUSIC_VISUALIZER;
        boolean hadMode = prefs.contains(key);
        int original = prefs.getInt(key, WallpaperSettings.MUSIC_CANYON);
        VisualizerActivity room = null, normal = null;
        try {
            assertTrue(prefs.edit().putInt(key, WallpaperSettings.MUSIC_OFF).commit());
            room = (RoomVisualizerActivity) instrumentation.startActivitySync(
                    new Intent(context, RoomVisualizerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            awaitSurface(instrumentation, room);
            awaitVisualizer(room, WallpaperSettings.MUSIC_CANYON);
            WaveScene scene = sceneOf(room);
            long deadline = SystemClock.uptimeMillis() + 10_000;
            while (audio.getActiveRecordingConfigurations().isEmpty() && SystemClock.uptimeMillis() < deadline)
                SystemClock.sleep(20);
            assertTrue("The phone's own mic should be active", audio.getActiveRecordingConfigurations().stream()
                    .map(recording -> recording.getAudioDevice())
                    .anyMatch(device -> device != null && device.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC));
            android.util.Log.i("RoomVisualizerTest", "Ready for the test tone");
            float peak = 0;
            deadline = SystemClock.uptimeMillis() + 10_000;
            do {
                synchronized (scene) {
                    if (scene.canyonTerrain != null) {
                        for (float height : scene.canyonTerrain.rows) peak = Math.max(peak, height);
                    }
                }
                if (peak > .05f) break;
                SystemClock.sleep(32);
            } while (SystemClock.uptimeMillis() < deadline);
            assertTrue("Room sound should lift the terrain, peak " + peak, peak > .05f);

            normal = (VisualizerActivity) instrumentation.startActivitySync(
                    new Intent(context, VisualizerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            awaitSurface(instrumentation, normal);
            deadline = SystemClock.uptimeMillis() + 3000;
            while (!audio.getActiveRecordingConfigurations().isEmpty() && SystemClock.uptimeMillis() < deadline)
                SystemClock.sleep(20);
            assertTrue("Opening the ordinary visualizer must release the mic", audio.getActiveRecordingConfigurations().isEmpty());
            assertEquals(WallpaperSettings.MUSIC_OFF, prefs.getInt(key, -1));
        } finally {
            if (normal != null) instrumentation.runOnMainSync(normal::finish);
            if (room != null) instrumentation.runOnMainSync(room::finish);
            SharedPreferences.Editor restore = prefs.edit();
            if (hadMode) restore.putInt(key, original);
            else restore.remove(key);
            assertTrue(restore.commit());
        }
    }

    /** Run with -e roomMute true on an otherwise silent emulator with RECORD_AUDIO granted. */
    @Test public void systemMuteEndsAnActiveRoomSession() throws Exception {
        assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("roomMute")));
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        AudioManager audio = context.getSystemService(AudioManager.class);
        assumeTrue("Start with the virtual microphone unmuted", !audio.isMicrophoneMute());
        RoomVisualizerActivity room = (RoomVisualizerActivity) instrumentation.startActivitySync(
                new Intent(context, RoomVisualizerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra(RoomVisualizerActivity.FROM_CANYON_BROWSER, true));
        try {
            // The mic only starts on a focused render frame. Allow cold shader startup first.
            awaitSurface(instrumentation, room);
            awaitVisualizer(room, WallpaperSettings.MUSIC_CANYON);
            long deadline = SystemClock.uptimeMillis() + 10_000;
            while (audio.getActiveRecordingConfigurations().isEmpty() && SystemClock.uptimeMillis() < deadline)
                SystemClock.sleep(20);
            assertTrue("A quiet room should keep listening", !audio.getActiveRecordingConfigurations().isEmpty());
            SystemClock.sleep(1250);
            assertTrue("Silence by itself must leave room mode running", !room.isFinishing());
            audio.setMicrophoneMute(true);
            assertTrue("Emulator must apply the system mute", audio.isMicrophoneMute());
            deadline = SystemClock.uptimeMillis() + 5000;
            while ((!room.isFinishing() || !audio.getActiveRecordingConfigurations().isEmpty())
                    && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(20);
            assertTrue("System mute should close the silenced room session", room.isFinishing());
            assertTrue("Closing the room should release the muted recorder", audio.getActiveRecordingConfigurations().isEmpty());
        } finally {
            audio.setMicrophoneMute(false);
            instrumentation.runOnMainSync(room::finish);
        }
    }

    private static void awaitSurface(Instrumentation instrumentation, VisualizerActivity activity) throws Exception {
        CountDownLatch ready = new CountDownLatch(1);
        instrumentation.runOnMainSync(() -> {
            ViewGroup content = activity.findViewById(android.R.id.content);
            SurfaceHolder holder = ((SurfaceView) content.getChildAt(0)).getHolder();
            if (holder.getSurface().isValid() && !holder.getSurfaceFrame().isEmpty()) {
                ready.countDown();
                return;
            }
            holder.addCallback(new SurfaceHolder.Callback() {
                @Override public void surfaceCreated(SurfaceHolder surface) {}
                @Override public void surfaceChanged(SurfaceHolder surface, int format, int width, int height) {
                    surface.removeCallback(this);
                    ready.countDown();
                }
                @Override public void surfaceDestroyed(SurfaceHolder surface) {}
            });
        });
        assertTrue("Visualizer surface was never ready", ready.await(10, TimeUnit.SECONDS));
    }

    private static WaveScene sceneOf(VisualizerActivity activity) throws Exception {
        Field hostField = VisualizerActivity.class.getDeclaredField("host");
        hostField.setAccessible(true);
        Field sceneField = WaveRenderHost.class.getDeclaredField("scene");
        sceneField.setAccessible(true);
        return (WaveScene) sceneField.get(hostField.get(activity));
    }

    private static void awaitVisualizer(VisualizerActivity activity, int mode) throws Exception {
        WaveScene scene = sceneOf(activity);
        long deadline = SystemClock.uptimeMillis() + 60_000;
        do {
            synchronized (scene) {
                // A selected scene can still be warming. Wait until it has drawn
                // before injecting a short tone or testing the next gesture.
                if (scene.visualizer == mode && scene.musicWeights[mode] > 0) return;
            }
            SystemClock.sleep(16);
        } while (SystemClock.uptimeMillis() < deadline);
        throw new AssertionError("Visualizer did not reach mode " + mode);
    }

    private static void tapAndExpect(Instrumentation instrumentation, VisualizerActivity activity,
                                     SharedPreferences prefs, String key, int expected, int... gestures) throws Exception {
        CountDownLatch changed = new CountDownLatch(1);
        SharedPreferences.OnSharedPreferenceChangeListener listener = (p, k) -> {
            if (key.equals(k)) changed.countDown();
        };
        prefs.registerOnSharedPreferenceChangeListener(listener);
        try {
            instrumentation.runOnMainSync(() -> {
                for (int fingers : gestures) tap(activity, fingers);
            });
            // A cold software GPU compiles the first scene before the render thread handles input.
            assertTrue("Tap did not update " + key, changed.await(60, TimeUnit.SECONDS));
            assertEquals(expected, prefs.getInt(key, -1));
        } finally {
            prefs.unregisterOnSharedPreferenceChangeListener(listener);
        }
    }

    private static void tap(VisualizerActivity activity, int fingerCount) {
        ViewGroup content = activity.findViewById(android.R.id.content);
        MotionEvent.PointerProperties[] fingers = new MotionEvent.PointerProperties[fingerCount];
        MotionEvent.PointerCoords[] points = new MotionEvent.PointerCoords[fingerCount];
        for (int i = 0; i < fingerCount; i++) {
            fingers[i] = new MotionEvent.PointerProperties();
            fingers[i].id = 10 + i;
            fingers[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            points[i] = new MotionEvent.PointerCoords();
            points[i].x = content.getWidth() * (0.4f + i * 0.1f);
            points[i].y = content.getHeight() * 0.5f;
            points[i].pressure = 1;
        }
        long downTime = SystemClock.uptimeMillis();
        int[] actions = fingerCount == 1
                ? new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}
                : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_DOWN,
                        MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP};
        int[] counts = fingerCount == 1 ? new int[]{1, 1} : new int[]{1, 2, 3, 3, 2, 1};
        for (int i = 0; i < actions.length; i++) {
            int action = actions[i] | ((counts[i] - 1) << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
            MotionEvent event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, counts[i],
                    fingers, points, 0, 0, 1, 1, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
            try {
                activity.dispatchTouchEvent(event);
            } finally {
                event.recycle();
            }
        }
    }
}
