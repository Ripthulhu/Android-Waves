// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.app.Activity;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.view.SurfaceView;
import android.view.ViewConfiguration;
import android.view.Window;
import android.view.WindowManager;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat;

public final class VisualizerActivity extends Activity {
    private WaveRenderHost host;
    private SurfaceView surface;
    private TwoFingerTap tap;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Window window = getWindow();
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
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

        host = new WaveRenderHost(this, getWindowManager().getDefaultDisplay(), WaveScene.Host.FULLSCREEN);
        surface.getHolder().addCallback(host);
        tap = new TwoFingerTap(ViewConfiguration.get(this).getScaledTouchSlop());
        surface.setContentDescription(getText(R.string.canyon_title));
        surface.setOnClickListener(view -> host.onWallpaperTap(false));
        surface.setOnTouchListener((view, event) -> {
            int fingers = tap.onTouchEvent(event);
            if (fingers == 1) view.performClick();
            else if (fingers == 2) host.onWallpaperTap(true);
            return true;
        });
        ViewCompat.replaceAccessibilityAction(surface, AccessibilityActionCompat.ACTION_CLICK,
                getText(R.string.next_canyon_preset), null);
        ViewCompat.addAccessibilityAction(surface, getText(R.string.next_canyon_group), (view, args) -> {
            host.onWallpaperTap(true);
            return true;
        });
    }

    @Override protected void onStart() {
        super.onStart();
        host.setVisible(true);
    }

    @Override protected void onResume() {
        super.onResume();
        boolean canyon = WallpaperSettings.read(WallpaperSettings.preferences(this)).musicVisualizer == WallpaperSettings.MUSIC_CANYON;
        surface.setEnabled(canyon);
        surface.setImportantForAccessibility(canyon ? SurfaceView.IMPORTANT_FOR_ACCESSIBILITY_YES
                : SurfaceView.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onStop() {
        host.setVisible(false);
        tap.reset();
        super.onStop();
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        host.configurationChanged();
    }

    @Override protected void onDestroy() {
        host.close();
        super.onDestroy();
    }
}
