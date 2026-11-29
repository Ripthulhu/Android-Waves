// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.ViewGroup;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.Test;

public final class VisualizerGestureTest {
    @Test public void threeFingerTapsAdvanceFromGaiaAndSaveEachSelection() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        SharedPreferences prefs = WallpaperSettings.preferences(context);
        String key = WallpaperSettings.MUSIC_VISUALIZER;
        boolean hadSelection = prefs.contains(key);
        int original = prefs.getInt(key, WallpaperSettings.MUSIC_CANYON);
        VisualizerActivity activity = null;
        try {
            assertTrue(prefs.edit().putInt(key, WallpaperSettings.MUSIC_GAIA).commit());
            Intent intent = new Intent(context, VisualizerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity = (VisualizerActivity) instrumentation.startActivitySync(intent);
            awaitSurface(instrumentation, activity);
            tapAndExpect(instrumentation, activity, prefs, WallpaperSettings.MUSIC_FILAMENTS);
            tapAndExpect(instrumentation, activity, prefs, WallpaperSettings.MUSIC_ALIEN_CONTACT);
        } finally {
            if (activity != null) instrumentation.runOnMainSync(activity::finish);
            SharedPreferences.Editor restore = prefs.edit();
            if (hadSelection) restore.putInt(key, original);
            else restore.remove(key);
            assertTrue(restore.commit());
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

    private static void tapAndExpect(Instrumentation instrumentation, VisualizerActivity activity,
                                     SharedPreferences prefs, int expected) throws Exception {
        CountDownLatch changed = new CountDownLatch(1);
        String key = WallpaperSettings.MUSIC_VISUALIZER;
        SharedPreferences.OnSharedPreferenceChangeListener listener = (p, k) -> {
            if (key.equals(k)) changed.countDown();
        };
        prefs.registerOnSharedPreferenceChangeListener(listener);
        try {
            instrumentation.runOnMainSync(() -> threeFingerTap(activity));
            // A cold software GPU compiles the first scene before the render thread handles input.
            assertTrue("Three-finger tap did not change visualizer", changed.await(60, TimeUnit.SECONDS));
            assertEquals(expected, prefs.getInt(key, -1));
        } finally {
            prefs.unregisterOnSharedPreferenceChangeListener(listener);
        }
    }

    private static void threeFingerTap(VisualizerActivity activity) {
        ViewGroup content = activity.findViewById(android.R.id.content);
        MotionEvent.PointerProperties[] fingers = new MotionEvent.PointerProperties[3];
        MotionEvent.PointerCoords[] points = new MotionEvent.PointerCoords[3];
        for (int i = 0; i < 3; i++) {
            fingers[i] = new MotionEvent.PointerProperties();
            fingers[i].id = 10 + i;
            fingers[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            points[i] = new MotionEvent.PointerCoords();
            points[i].x = content.getWidth() * (0.4f + i * 0.1f);
            points[i].y = content.getHeight() * 0.5f;
            points[i].pressure = 1;
        }
        long downTime = SystemClock.uptimeMillis();
        int[] actions = {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_DOWN,
                MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP};
        int[] counts = {1, 2, 3, 3, 2, 1};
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
