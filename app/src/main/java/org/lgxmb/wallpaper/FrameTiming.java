// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

final class FrameTiming {
    private long periodNs = 1_000_000_000L / 60;
    private long refreshNs = 1_000_000_000L / 60;
    private long previousNs, nextFrameNs;
    private long lastRenderNs = Long.MIN_VALUE;

    void setFramesPerSecond(int fps) {
        long period = 1_000_000_000L / fps;
        if (period != periodNs) {
            periodNs = period;
            pause();
        }
    }

    void setRefreshRate(float hz) {
        refreshNs = Math.round(1_000_000_000d / (Float.isFinite(hz) && hz > 0 ? hz : 60));
    }

    void pause() {
        previousNs = 0;
        lastRenderNs = Long.MIN_VALUE;
    }

    boolean shouldRender(long frameTimeNs) {
        long toleranceNs = Math.min(periodNs, refreshNs) / 2;
        if (lastRenderNs != Long.MIN_VALUE && frameTimeNs + toleranceNs < nextFrameNs) return false;
        // Follow a steady display cadence within 3% of the request. Small clock differences
        // otherwise accumulate until we skip a refresh. Fractional rates keep their deadlines.
        if (lastRenderNs == Long.MIN_VALUE || Math.abs(frameTimeNs - lastRenderNs - periodNs) <= periodNs * 3 / 100
                || nextFrameNs + periodNs <= frameTimeNs - toleranceNs) {
            nextFrameNs = frameTimeNs;
        }
        lastRenderNs = frameTimeNs;
        nextFrameNs += periodNs;
        return true;
    }

    float deltaSeconds(long nowNs) {
        float seconds = previousNs == 0 ? 0
                : Math.max(0, Math.min(0.1f, (nowNs - previousNs) / 1_000_000_000f));
        previousNs = nowNs;
        return seconds;
    }

}
