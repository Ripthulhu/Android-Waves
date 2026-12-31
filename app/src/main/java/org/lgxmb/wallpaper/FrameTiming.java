// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

final class FrameTiming {
    private long periodNs = 1_000_000_000L / 60;
    private long refreshNs = 1_000_000_000L / 60;
    private long previousNs = Long.MIN_VALUE, nextFrameNs;
    private long lastCallbackNs = Long.MIN_VALUE, lastGapNs = Long.MIN_VALUE, lastRenderNs = Long.MIN_VALUE;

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
        previousNs = lastCallbackNs = lastGapNs = lastRenderNs = Long.MIN_VALUE;
    }

    boolean shouldRender(long frameTimeNs) {
        if (frameTimeNs <= lastCallbackNs) return false;
        // Android can deliver fewer callbacks than the reported refresh rate.
        // Treat recurring gaps within the 100 ms simulation window as normal cadence.
        long callbackNs = lastCallbackNs == Long.MIN_VALUE ? refreshNs : frameTimeNs - lastCallbackNs;
        boolean gap = callbackNs > refreshNs * 3 / 2;
        boolean isolatedMiss = gap && (lastGapNs == Long.MIN_VALUE || frameTimeNs - lastGapNs > 100_000_000L);
        if (gap) lastGapNs = frameTimeNs;
        lastCallbackNs = frameTimeNs;
        // A refresh-rate change can reach Choreographer before the display listener.
        long toleranceNs = Math.min(periodNs, Math.min(refreshNs, callbackNs)) / 2;
        if (lastRenderNs != Long.MIN_VALUE && frameTimeNs + toleranceNs < nextFrameNs) return false;
        // Follow a steady display cadence within 3% of the request. Small clock differences
        // otherwise accumulate until we skip a refresh. Fractional rates keep their deadlines.
        long driftNs = periodNs * 3 / 100;
        // A 2,1,2 sequence of 120 Hz pulses also contains perfect 60 Hz
        // intervals. Re-anchoring to a late one keeps us stuck at 48 fps.
        boolean onCadence = lastRenderNs != Long.MIN_VALUE
                && Math.abs(frameTimeNs - lastRenderNs - periodNs) <= driftNs
                && (!gap || frameTimeNs - nextFrameNs <= toleranceNs);
        // Reset only the deadline after a miss. Animation and audio keep the actual timestamp.
        if (lastRenderNs == Long.MIN_VALUE || onCadence
                || nextFrameNs + periodNs <= frameTimeNs + driftNs
                || (isolatedMiss && frameTimeNs - nextFrameNs > toleranceNs + driftNs)) {
            nextFrameNs = frameTimeNs;
        }
        lastRenderNs = frameTimeNs;
        nextFrameNs += periodNs;
        return true;
    }

    float deltaSeconds(long nowNs) {
        if (nowNs <= previousNs) return 0;
        float seconds = previousNs == Long.MIN_VALUE ? 0
                : Math.min(0.1f, (nowNs - previousNs) / 1_000_000_000f);
        previousNs = nowNs;
        return seconds;
    }

}
