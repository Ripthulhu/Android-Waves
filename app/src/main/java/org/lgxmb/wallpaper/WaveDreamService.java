// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.service.dreams.DreamService;
import android.view.Choreographer;
import android.view.Display;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;

/** Android owns the idle/charging policy; the shared renderer owns the scene. */
public final class WaveDreamService extends DreamService {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable finishWake = () -> finishExit(true);
    private final Choreographer.FrameCallback finishAfterFrame = frameTime -> finishExit(false);
    private WaveRenderHost host;
    private TextureView surface;
    private Surface renderSurface;
    private boolean dreaming, waking, windowVisible, finishing;
    private int wakeGeneration;
    private long wakeStarted;

    @Override public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);
        setFullscreen(true);
        // Dim the rendered layers independently instead of dimming every sparkle with the screen.
        setScreenBright(true);
        Display display = getWindow().getWindowManager().getDefaultDisplay();
        if (display.isWideColorGamut()) getWindow().setColorMode(ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT);
        surface = new TextureView(this) {
            @Override protected void onWindowVisibilityChanged(int visibility) {
                super.onWindowVisibilityChanged(visibility);
                windowVisible = visibility == View.VISIBLE;
                if (host != null) host.setVisible(dreaming && windowVisible);
            }
        };
        host = new WaveRenderHost(this, display, WaveScene.Host.DREAM);
        surface.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
                renderSurface = new Surface(texture);
                host.surfaceCreated(renderSurface);
                host.surfaceChanged(width, height);
            }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {
                host.surfaceChanged(width, height);
            }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
                host.surfaceDestroyed();
                renderSurface.release();
                renderSurface = null;
                return true;
            }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {}
        });
        setContentView(surface);
    }

    @Override public void onDreamingStarted() {
        super.onDreamingStarted();
        handler.removeCallbacks(finishWake);
        Choreographer.getInstance().removeFrameCallback(finishAfterFrame);
        wakeGeneration++;
        dreaming = true;
        waking = false;
        finishing = false;
        if (host != null) {
            host.setScreensaver(true);
            host.setVisible(windowVisible);
        }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_UP) wakeUp();
        return true;
    }

    @Override public void onWakeUp() {
        if (waking) return;
        waking = true;
        wakeStarted = SystemClock.uptimeMillis();
        Log.d("XMBWallpaper", "Dream exit requested");
        if (!dreaming || !windowVisible || host == null) {
            finish();
            return;
        }
        final int generation = ++wakeGeneration;
        host.wakeScreensaver(() -> handler.post(() -> {
            if (generation != wakeGeneration || !dreaming || !waking || finishing) return;
            Log.d("XMBWallpaper", "Wallpaper exit frame ready after "
                    + (SystemClock.uptimeMillis() - wakeStarted) + " ms");
            // Give the compositor a refresh to latch the submitted wallpaper buffer.
            Choreographer.getInstance().postFrameCallback(finishAfterFrame);
        }));
        // Never trap the user if the wallpaper or its surface is unavailable.
        handler.postDelayed(finishWake, 500);
    }

    private void finishExit(boolean timedOut) {
        if (finishing) return;
        finishing = true;
        handler.removeCallbacks(finishWake);
        Choreographer.getInstance().removeFrameCallback(finishAfterFrame);
        // Android may keep both surfaces visible during its lock-screen transition.
        if (host != null) host.endScreensaverHandoff();
        Log.d("XMBWallpaper", "Dream finish after " + (SystemClock.uptimeMillis() - wakeStarted)
                + " ms, timedOut=" + timedOut);
        finish();
    }

    @Override public void onDreamingStopped() {
        Log.d("XMBWallpaper", "Dream stopped");
        dreaming = false;
        handler.removeCallbacks(finishWake);
        Choreographer.getInstance().removeFrameCallback(finishAfterFrame);
        wakeGeneration++;
        if (host != null) host.setVisible(false);
        super.onDreamingStopped();
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        if (host != null) host.configurationChanged();
    }

    @Override public void onDetachedFromWindow() {
        release();
        super.onDetachedFromWindow();
    }

    @Override public void onDestroy() {
        release();
        super.onDestroy();
    }

    private void release() {
        dreaming = false;
        handler.removeCallbacks(finishWake);
        Choreographer.getInstance().removeFrameCallback(finishAfterFrame);
        wakeGeneration++;
        if (host != null) {
            host.close();
            surface.setSurfaceTextureListener(null);
            if (renderSurface != null) {
                renderSurface.release();
                renderSurface = null;
            }
            host = null;
            surface = null;
        }
    }
}
