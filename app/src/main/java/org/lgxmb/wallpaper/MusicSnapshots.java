// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.util.Arrays;

/** Keeps the audio updates between display frames, including the 100 ms a slow frame can span. */
final class MusicSnapshots {
    // At 1 ms per capture, retain a slow frame plus the preceding partial 60 Hz tick.
    private final long[] times = new long[128];
    private final float[][] levels = new float[times.length][MusicBands.SNAPSHOT_SIZE];
    private int next, count;

    synchronized void record(long timeNs, float[] spectrum) {
        times[next] = timeNs;
        System.arraycopy(spectrum, 0, levels[next], 0, spectrum.length);
        next = (next + 1) % times.length;
        count = Math.min(times.length, count + 1);
    }

    boolean read(long timeNs, int offset, float[] output) {
        return readPeaks(timeNs, timeNs, offset, output);
    }

    static long frameStart(long previousFrameNs, long frameNs) {
        // Start on the latest packet. A live stall still simulates the last 100 ms.
        return previousFrameNs == Long.MIN_VALUE ? frameNs : Math.max(previousFrameNs, frameNs - 100_000_000L);
    }

    boolean readFrame(long previousFrameNs, long frameNs, float[] output) {
        // Captures arriving during a late callback belong to the next frame.
        return readPeaks(frameStart(previousFrameNs, frameNs), frameNs, 0, output);
    }

    /** A native tick takes each band's peak over new samples. Between captures, hold the latest reading. */
    boolean readPeaks(long afterNs, long timeNs, int offset, float[] output) {
        return readPeakTime(afterNs, timeNs, offset, output) != Long.MIN_VALUE;
    }

    /** Timestamp of the latest contributing packet, including a held sample. */
    long readPeakTime(long afterNs, long timeNs, int offset, float[] output) {
        return readPeakTime(afterNs, timeNs, offset, output, false);
    }

    /** The first new packet marks when a held Filaments note can start releasing. */
    long readPeakStart(long afterNs, long timeNs, int offset, float[] output) {
        return readPeakTime(afterNs, timeNs, offset, output, true);
    }

    private synchronized long readPeakTime(long afterNs, long timeNs, int offset, float[] output, boolean first) {
        long stamp = Long.MIN_VALUE;
        for (int age = 1; age <= count; age++) {
            int index = (next + times.length - age) % times.length;
            long elapsed = timeNs - times[index];
            if (elapsed < 0) continue;
            if (elapsed > 250_000_000L) break;
            if (stamp != Long.MIN_VALUE && times[index] <= afterNs) break;
            if (stamp == Long.MIN_VALUE) {
                System.arraycopy(levels[index], offset, output, 0, output.length);
                stamp = times[index];
            } else {
                for (int i = 0; i < output.length; i++) output[i] = Math.max(output[i], levels[index][offset + i]);
                if (first) stamp = times[index];
            }
            if (times[index] <= afterNs) break;
        }
        if (stamp == Long.MIN_VALUE) Arrays.fill(output, 0);
        return stamp;
    }

    synchronized void clear() { count = 0; }
}
