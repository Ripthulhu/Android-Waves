// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.app.KeyguardManager;
import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.wallpaper.WallpaperService;
import android.view.Display;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import androidx.core.content.ContextCompat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;

public class WaveWallpaperService extends WallpaperService {
    private final Handler main = new Handler(Looper.getMainLooper());
    final ArrayList<WaveEngine> engines = new ArrayList<>();
    private final HashSet<String> commandLaunchers = new HashSet<>();
    private int colourSeed;
    private boolean watchingCalendar;
    private final BroadcastReceiver calendarChanged = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            updatePalette();
        }
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener paletteChanged = (prefs, key) -> {
        if (key == null || WallpaperSettings.COLOUR_MONTH.equals(key)
                || WallpaperSettings.MATCH_ANDROID_COLOURS.equals(key)) updatePalette();
    };
    private final Runnable publishColours = () -> {
        if (Build.VERSION.SDK_INT >= 31)
            for (WaveEngine engine : engines) engine.notifyColorsChanged();
    };

    @Override public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 31) {
            WallpaperSettings.preferences(this).registerOnSharedPreferenceChangeListener(paletteChanged);
            updatePalette();
        }
    }

    Calendar paletteDate() { return Calendar.getInstance(); }

    private void updatePalette() {
        WallpaperSettings settings = WallpaperSettings.read(WallpaperSettings.preferences(this));
        boolean seasonal = settings.matchAndroidColours && settings.colourMonth == 0;
        if (seasonal && !watchingCalendar) {
            IntentFilter filter = new IntentFilter(Intent.ACTION_DATE_CHANGED);
            filter.addAction(Intent.ACTION_TIME_CHANGED);
            filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
            ContextCompat.registerReceiver(this, calendarChanged, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
        } else if (!seasonal && watchingCalendar) {
            unregisterReceiver(calendarChanged);
        }
        watchingCalendar = seasonal;
        int next = settings.matchAndroidColours ? MonthlyPalette.seed(settings.colourMonth, paletteDate()) : 0;
        if (next == colourSeed) return;
        colourSeed = next;
        // Android asks for initial colours on attach. Coalesce subsequent choices while browsing.
        main.removeCallbacks(publishColours);
        if (!engines.isEmpty()) main.postDelayed(publishColours, 1000);
    }

    @Override public void onDestroy() {
        main.removeCallbacks(publishColours);
        if (watchingCalendar) unregisterReceiver(calendarChanged);
        if (Build.VERSION.SDK_INT >= 31)
            WallpaperSettings.preferences(this).unregisterOnSharedPreferenceChangeListener(paletteChanged);
        super.onDestroy();
    }

    @Override public Engine onCreateEngine() {
        return new WaveEngine();
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        for (WaveEngine engine : engines) engine.host.configurationChanged();
    }

    class WaveEngine extends Engine {
        @Override public WallpaperColors onComputeColors() {
            if (Build.VERSION.SDK_INT < 31 || colourSeed == 0) return null;
            // Let Android derive tones and contrast from a single seed. Animated scenes
            // can be light or dark regardless of the month's representative colour.
            return new WallpaperColors(Color.valueOf(colourSeed), null, null, 0);
        }

        private WaveRenderHost host;
        private MultiFingerTap tap;
        private String launcher;
        private final WallpaperTaps gestures = new WallpaperTaps(fingers -> {
            if (canTapWallpaper()) host.onTap(fingers);
        });
        private final Runnable rawSingleTap = () -> gestures.flush(SystemClock.uptimeMillis());

        @Override public void onCreate(SurfaceHolder holder) {
            super.onCreate(holder);
            holder.setFormat(PixelFormat.OPAQUE);
            setOffsetNotificationsEnabled(true);
            tap = new MultiFingerTap(ViewConfiguration.get(WaveWallpaperService.this).getScaledTouchSlop());
            setTouchEventsEnabled(!isPreview());
            Context displayContext = Build.VERSION.SDK_INT >= 29 ? getDisplayContext() : WaveWallpaperService.this;
            Display screen = ((WindowManager) displayContext.getSystemService(WINDOW_SERVICE)).getDefaultDisplay();
            host = new WaveRenderHost(WaveWallpaperService.this, screen,
                    isPreview() ? WaveScene.Host.PREVIEW : WaveScene.Host.WALLPAPER);
            engines.add(this);
        }

        @Override public void onVisibilityChanged(boolean visible) {
            // The renderer can resume while we identify the launcher's tap protocol.
            host.setVisible(visible);
            if (visible && !isPreview()) {
                ResolveInfo home = getPackageManager().resolveActivity(
                        new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
                launcher = home == null ? null : home.activityInfo.packageName;
            }
            resetTaps();
        }

        private void resetTaps() {
            main.removeCallbacks(rawSingleTap);
            tap.reset();
            gestures.reset(commandLaunchers.contains(launcher));
        }

        @Override public void onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (!canTapWallpaper()) {
                    resetTaps();
                    return;
                }
                gestures.down();
            }
            int fingers = tap.onTouchEvent(event);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (gestures.finish(fingers != 0 && canTapWallpaper() ? fingers : 0, tap.multiple(), SystemClock.uptimeMillis())) {
                    // Raw touches do not identify launcher items. App launches can hide the wallpaper in this interval.
                    main.removeCallbacks(rawSingleTap);
                    main.postDelayed(rawSingleTap, WallpaperTaps.GRACE_MS);
                }
            }
        }

        @Override public Bundle onCommand(String action, int x, int y, int z, Bundle extras,
                                          boolean resultRequested) {
            if (WallpaperManager.COMMAND_TAP.equals(action) && canTapWallpaper()
                    && gestures.command(tap.multiple(), SystemClock.uptimeMillis())) {
                if (launcher != null) commandLaunchers.add(launcher);
                main.removeCallbacks(rawSingleTap);
            }
            return super.onCommand(action, x, y, z, extras, resultRequested);
        }

        private boolean canTapWallpaper() {
            if (isPreview() || !isVisible()) return false;
            if (Build.VERSION.SDK_INT >= 34 && WallpaperTaps.lockScreenOnly(getWallpaperFlags())) return false;
            return !getSystemService(KeyguardManager.class).isKeyguardLocked();
        }

        @Override public void onOffsetsChanged(float xOffset, float yOffset, float xStep, float yStep,
                                               int xPixels, int yPixels) {
            host.setOffsets(xOffset, yOffset, xStep, yStep);
        }

        @Override public void onSurfaceCreated(SurfaceHolder holder) {
            super.onSurfaceCreated(holder);
            host.surfaceCreated(holder);
        }

        @Override public void onSurfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            super.onSurfaceChanged(holder, format, width, height);
            host.surfaceChanged(holder, format, width, height);
        }

        @Override public void onSurfaceRedrawNeeded(SurfaceHolder holder) {
            host.surfaceRedrawNeeded(holder);
        }

        @Override public void onSurfaceDestroyed(SurfaceHolder holder) {
            resetTaps();
            host.surfaceDestroyed(holder);
            super.onSurfaceDestroyed(holder);
        }

        @Override public void onDestroy() {
            main.removeCallbacks(rawSingleTap);
            engines.remove(this);
            host.close();
            super.onDestroy();
        }
    }
}
