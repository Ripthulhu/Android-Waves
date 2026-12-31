// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.view.Display;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Toast;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat;

public class VisualizerActivity extends Activity implements SharedPreferences.OnSharedPreferenceChangeListener {
    private BatterySaver batterySaver;
    private WaveRenderHost host;
    private ControllerInput controller;
    private boolean resumed;
    private SurfaceView surface;
    private MultiFingerTap tap;
    private SharedPreferences preferences;
    private int groupAction = View.NO_ID;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        batterySaver = new BatterySaver(this, this::updatePowerState);
        if (batterySaver.isOn()) {
            finishWithMessage(R.string.fullscreen_battery_saver);
            return;
        }
        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams layout = window.getAttributes();
            layout.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            window.setAttributes(layout);
        }
        WindowCompat.setDecorFitsSystemWindows(window, false);
        surface = new SurfaceView(this);
        setContentView(surface);
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(window, surface);
        bars.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        bars.hide(WindowInsetsCompat.Type.systemBars());

        host = createHost(getWindowManager().getDefaultDisplay());
        controller = new ControllerInput(this, host, command ->
                host.onControllerAction(command, this::updateGestureActions));
        if (fromHome(getIntent())) host.openFromHome(true, this::updateGestureActions);
        surface.getHolder().addCallback(host);
        preferences = WallpaperSettings.preferences(this);
        tap = new MultiFingerTap(ViewConfiguration.get(this).getScaledTouchSlop());
        surface.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        surface.setOnClickListener(view -> host.onTap(1));
        surface.setOnTouchListener((view, event) -> {
            int fingers = tap.onTouchEvent(event);
            if (fingers == 3) nextVisualizer();
            else if (fingers == 1 && view.isClickable()) view.performClick();
            else if (fingers > 0) host.onTap(fingers); // The new family's click label can arrive after its first tap.
            return true;
        });
        ViewCompat.addAccessibilityAction(surface, getText(R.string.next_visualizer), (view, args) -> {
            nextVisualizer();
            return true;
        });
    }

    WaveRenderHost createHost(Display display) {
        return new WaveRenderHost(this, display, WaveScene.Host.FULLSCREEN);
    }

    private void nextVisualizer() {
        host.onTap(3, this::updateGestureActions);
    }

    void finishWithMessage(int message) {
        if (isFinishing() || isDestroyed()) return;
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        finish();
    }

    @Override protected void onStart() {
        super.onStart();
        if (host == null) return;
        batterySaver.start();
        preferences.registerOnSharedPreferenceChangeListener(this);
        updateGestureActions();
        updatePowerState();
    }

    private static boolean fromHome(Intent intent) {
        return "org.lgxmb.wallpaper.OPEN_WAVES".equals(intent.getAction());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (host != null) host.openFromHome(fromHome(intent), this::updateGestureActions);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        updateController();
    }

    @Override protected void onPause() {
        resumed = false;
        updateController();
        super.onPause();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        updateController();
    }

    private void updateController() {
        if (controller != null) controller.focus(resumed && hasWindowFocus() && !isFinishing()
                && canShowScene() && !batterySaver.isOn());
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        return (controller != null && controller.key(event, false)) || super.dispatchKeyEvent(event);
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        return (controller != null && controller.motion(event, false)) || super.dispatchGenericMotionEvent(event);
    }

    boolean canShowScene() { return true; }

    final void updatePowerState() {
        if (host == null) return;
        boolean saving = batterySaver.isOn();
        boolean show = !isFinishing() && !saving && canShowScene();
        if (show) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        host.setVisible(show);
        updateController();
        if (saving) finishWithMessage(R.string.fullscreen_battery_saver);
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
        if (key == null || WallpaperSettings.MUSIC_VISUALIZER.equals(key)) updateGestureActions();
    }

    private void updateGestureActions() {
        if (isFinishing() || isDestroyed()) return;
        int mode = host.visualizerForGestures();
        controller.setMode(mode);
        surface.setContentDescription(mode == WallpaperSettings.MUSIC_OFF ? getText(R.string.fullscreen_visualizer)
                : getResources().getStringArray(R.array.music_visualizers)[mode]);
        boolean canyon = mode == WallpaperSettings.MUSIC_CANYON;
        int advanceLabel = 0;
        if (canyon) advanceLabel = R.string.next_canyon_preset;
        else if (mode == WallpaperSettings.MUSIC_GAIA) advanceLabel = R.string.next_gaia_angle;
        else if (WallpaperSettings.variantCount(mode) > 0) advanceLabel = R.string.next_visualizer_variation;
        surface.setClickable(advanceLabel != 0);
        if (advanceLabel != 0) {
            ViewCompat.replaceAccessibilityAction(surface, AccessibilityActionCompat.ACTION_CLICK,
                    getText(advanceLabel), null);
        } else {
            ViewCompat.removeAccessibilityAction(surface, AccessibilityActionCompat.ACTION_CLICK.getId());
        }
        if (canyon && groupAction == View.NO_ID) {
            groupAction = ViewCompat.addAccessibilityAction(surface, getText(R.string.next_canyon_group), (view, args) -> {
                host.onTap(2);
                return true;
            });
        } else if (!canyon && groupAction != View.NO_ID) {
            ViewCompat.removeAccessibilityAction(surface, groupAction);
            groupAction = View.NO_ID;
        }
    }

    @Override protected void onStop() {
        batterySaver.stop();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (host != null) {
            preferences.unregisterOnSharedPreferenceChangeListener(this);
            host.setVisible(false);
            tap.reset();
        }
        super.onStop();
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        if (host != null) host.configurationChanged();
    }

    @Override protected void onDestroy() {
        if (host != null) host.close();
        super.onDestroy();
    }
}
