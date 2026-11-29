// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.app.KeyguardManager;
import android.app.WallpaperManager;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Bundle;
import android.service.wallpaper.WallpaperService;
import android.view.Display;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import java.util.ArrayList;

public final class WaveWallpaperService extends WallpaperService {
    private final ArrayList<WaveEngine> engines = new ArrayList<>();

    @Override public Engine onCreateEngine() {
        return new WaveEngine();
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        for (WaveEngine engine : engines) engine.host.configurationChanged();
    }

    private final class WaveEngine extends Engine {
        private WaveRenderHost host;
        private MultiFingerTap tap;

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
            if (!visible) tap.reset();
            host.setVisible(visible);
        }

        @Override public void onTouchEvent(MotionEvent event) {
            int fingers = tap.onTouchEvent(event);
            if (fingers >= 2 && canTapWallpaper()) host.onTap(fingers);
        }

        @Override public Bundle onCommand(String action, int x, int y, int z, Bundle extras,
                                          boolean resultRequested) {
            // Some launchers send a primary tap as the final finger of a multi-touch gesture lifts.
            if (WallpaperManager.COMMAND_TAP.equals(action) && !tap.multiple() && canTapWallpaper()) {
                host.onTap(1);
            }
            return super.onCommand(action, x, y, z, extras, resultRequested);
        }

        private boolean canTapWallpaper() {
            return !isPreview() && isVisible() && !getSystemService(KeyguardManager.class).isKeyguardLocked();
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
            host.surfaceDestroyed(holder);
            super.onSurfaceDestroyed(holder);
        }

        @Override public void onDestroy() {
            engines.remove(this);
            host.close();
            super.onDestroy();
        }
    }
}
