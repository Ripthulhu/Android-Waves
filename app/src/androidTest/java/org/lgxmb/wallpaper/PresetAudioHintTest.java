// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import android.Manifest;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;
import androidx.test.platform.app.InstrumentationRegistry;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Map;
import org.junit.After;
import org.junit.Test;

public final class PresetAudioHintTest {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final Context context = instrumentation.getTargetContext();
    private final SharedPreferences preferences = WallpaperSettings.preferences(context);
    private final AudioManager audio = context.getSystemService(AudioManager.class);
    private final Map<String, ?> original = preferences.getAll();
    private MainActivity settings;
    private RoomVisualizerActivity room;

    private void requireIdleAudio() {
        assumeTrue("Requires idle device audio", !audio.isMusicActive() && audio.getActiveRecordingConfigurations().isEmpty());
    }

    @After public void restore() {
        if (room != null) instrumentation.runOnMainSync(room::finish);
        if (settings != null) instrumentation.runOnMainSync(settings::finish);
        SharedPreferences.Editor restore = preferences.edit();
        for (String key : new String[]{WallpaperSettings.MUSIC_VISUALIZER, WallpaperSettings.CANYON_GROUP,
                WallpaperSettings.CANYON_PRESET}) {
            if (original.containsKey(key)) restore.putInt(key, (int) original.get(key));
            else restore.remove(key);
        }
        assertTrue(restore.commit());
    }

    /** Also works when RECORD_AUDIO is denied. The playback track contains only zero samples. */
    @Test public void canyonHintFollowsPlaybackWithoutOpeningTheMicrophone() {
        requireIdleAudio();
        openMusic(WallpaperSettings.MUSIC_CANYON);
        awaitHint(true);
        clickLabel(R.string.canyon_browser);
        awaitHint(true);
        assertTrue(audio.getActiveRecordingConfigurations().isEmpty());

        short[] silence = new short[8192];
        AudioTrack track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder().setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(48000).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(silence.length * 2).build();
        try {
            assertEquals(silence.length, track.write(silence, 0, silence.length));
            assertEquals(AudioTrack.SUCCESS, track.setLoopPoints(0, silence.length, -1));
            track.play();
            awaitHint(false);
            assertTrue(audio.getActiveRecordingConfigurations().isEmpty());
            track.stop();
            awaitHint(true);
            assertTrue(audio.getActiveRecordingConfigurations().isEmpty());
        } finally {
            track.release();
        }
    }

    @Test public void gaiaHasNoIdleMusicPrompt() {
        requireIdleAudio();
        openMusic(WallpaperSettings.MUSIC_GAIA);
        instrumentation.runOnMainSync(() -> assertNull(settings.findViewById(R.id.preset_audio_hint)));
    }

    @Test public void rightStickChangesCanyonPresetAndGroupOncePerDeflection() {
        String group = WallpaperSettings.CANYON_GROUP, preset = WallpaperSettings.CANYON_PRESET;
        assertTrue(preferences.edit().putInt(group, CanyonPresets.VOYAGE).putInt(preset, 0).commit());
        openMusic(WallpaperSettings.MUSIC_CANYON);
        clickLabel(R.string.canyon_browser);

        stick(1, 0);
        assertEquals(1, preferences.getInt(preset, -1));
        stick(.9f, 0);
        assertEquals(1, preferences.getInt(preset, -1));
        stick(0, 0);
        stick(-1, 0);
        assertEquals(0, preferences.getInt(preset, -1));
        assertEquals(CanyonPresets.VOYAGE, preferences.getInt(group, -1));
        stick(0, 0);
        stick(0, -1);
        int nextGroup = preferences.getInt(group, -1);
        assertNotEquals(CanyonPresets.VOYAGE, nextGroup);
        stick(0, -.9f);
        assertEquals(nextGroup, preferences.getInt(group, -1));
        stick(0, 0);
        stick(0, 1);
        assertNotEquals(nextGroup, preferences.getInt(group, -1));
    }

    private void stick(float x, float y) {
        instrumentation.runOnMainSync(() -> {
            long now = SystemClock.uptimeMillis();
            MotionEvent.PointerProperties pointer = new MotionEvent.PointerProperties();
            pointer.id = 0;
            MotionEvent.PointerCoords axes = new MotionEvent.PointerCoords();
            axes.setAxisValue(MotionEvent.AXIS_Z, x);
            axes.setAxisValue(MotionEvent.AXIS_RZ, y);
            MotionEvent event = MotionEvent.obtain(now, now, MotionEvent.ACTION_MOVE, 1,
                    new MotionEvent.PointerProperties[]{pointer}, new MotionEvent.PointerCoords[]{axes},
                    0, 0, 1, 1, 0, 0, InputDevice.SOURCE_JOYSTICK, 0);
            try {
                assertTrue(settings.dispatchGenericMotionEvent(event));
            } finally {
                event.recycle();
            }
        });
    }

    /** Opt in with -e presetRoom true on an emulator with RECORD_AUDIO granted and a virtual mic. */
    @Test public void explicitRoomActionOpensTheBrowsedCanyonPreset() throws Exception {
        assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("presetRoom")));
        requireIdleAudio();
        assertEquals(PackageManager.PERMISSION_GRANTED, context.checkSelfPermission(Manifest.permission.RECORD_AUDIO));
        assumeTrue(!context.getSystemService(PowerManager.class).isPowerSaveMode());
        int group = 2, preset = 3;
        assertTrue(preferences.edit().putInt(WallpaperSettings.CANYON_GROUP, group)
                .putInt(WallpaperSettings.CANYON_PRESET, preset).commit());
        openMusic(WallpaperSettings.MUSIC_CANYON);
        clickLabel(R.string.canyon_browser);
        awaitHint(true);
        // Another surface can switch the preferred family while the Canyon browser is open.
        assertTrue(preferences.edit().putInt(WallpaperSettings.MUSIC_VISUALIZER, WallpaperSettings.MUSIC_ALIEN_CONTACT).commit());
        Instrumentation.ActivityMonitor opened = instrumentation.addMonitor(RoomVisualizerActivity.class.getName(), null, false);
        try {
            instrumentation.runOnMainSync(() -> {
                View hint = settings.findViewById(R.id.preset_audio_hint);
                assertTrue(hint.findViewById(R.id.room_visualizer).performClick());
            });
            room = (RoomVisualizerActivity) instrumentation.waitForMonitorWithTimeout(opened, 10_000);
            assertNotNull("The microphone action should open the full-screen room visualizer", room);
            instrumentation.waitForIdleSync();
            WaveRenderHost host = (WaveRenderHost) field(VisualizerActivity.class, "host").get(room);
            WaveScene scene = (WaveScene) field(WaveRenderHost.class, "scene").get(host);
            Field savedGroup = field(CanyonFlight.class, "savedGroup"), savedPreset = field(CanyonFlight.class, "savedPreset");
            long deadline = SystemClock.uptimeMillis() + 60_000;
            while (true) {
                synchronized (scene) {
                    if (scene.visualizer == WallpaperSettings.MUSIC_CANYON && scene.canyonTerrain != null
                            && savedGroup.getInt(scene.canyonTerrain.flight) == group
                            && savedPreset.getInt(scene.canyonTerrain.flight) == preset) break;
                }
                assertTrue("The room scene should render the browsed preset", SystemClock.uptimeMillis() < deadline);
                SystemClock.sleep(32);
            }
            assertEquals(WallpaperSettings.MUSIC_ALIEN_CONTACT, preferences.getInt(WallpaperSettings.MUSIC_VISUALIZER, -1));
        } finally {
            instrumentation.removeMonitor(opened);
        }
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private void openMusic(int family) {
        assertTrue(preferences.edit().putInt(WallpaperSettings.MUSIC_VISUALIZER, family).commit());
        Intent settingsIntent = new Intent().setClassName(context, context.getPackageName() + ".WallpaperOptions")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        settings = (MainActivity) instrumentation.startActivitySync(settingsIntent);
        clickLabel(R.string.music_playback);
    }

    private void clickLabel(int label) {
        instrumentation.runOnMainSync(() -> {
            String title = settings.getString(label);
            ArrayList<View> matches = new ArrayList<>();
            settings.getWindow().getDecorView().findViewsWithText(matches, title, View.FIND_VIEWS_WITH_TEXT);
            for (View match : matches) {
                if (!(match instanceof TextView text) || !title.contentEquals(text.getText())) continue;
                View view = match;
                while (!view.isClickable() && view.getParent() instanceof View parent) view = parent;
                if (view.isShown() && view.performClick()) return;
            }
            fail("Missing settings action " + title);
        });
    }

    private void awaitHint(boolean visible) {
        long deadline = SystemClock.uptimeMillis() + 10_000;
        boolean[] matches = {false};
        do {
            instrumentation.runOnMainSync(() -> {
                View hint = settings.findViewById(R.id.preset_audio_hint);
                matches[0] = hint != null && hint.isShown() == visible;
            });
            if (matches[0]) return;
            SystemClock.sleep(32);
        } while (SystemClock.uptimeMillis() < deadline);
        fail("Expected the preset audio hint to be " + (visible ? "visible" : "hidden"));
    }
}
