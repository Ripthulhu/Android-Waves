// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.util.Arrays;

/** Keeps the audio updates between display frames, including the 100 ms a slow frame can span. */
final class MusicSnapshots {
    private final long[] times = new long[32];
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

    /** A native tick takes each band's peak over new samples. Between captures, hold the latest reading. */
    synchronized boolean readPeaks(long afterNs, long timeNs, int offset, float[] output) {
        boolean found = false;
        for (int age = 1; age <= count; age++) {
            int index = (next + times.length - age) % times.length;
            long elapsed = timeNs - times[index];
            if (elapsed < 0) continue;
            if (elapsed > 250_000_000L) break;
            if (found && times[index] <= afterNs) break;
            if (!found) {
                System.arraycopy(levels[index], offset, output, 0, output.length);
                found = true;
            } else {
                for (int i = 0; i < output.length; i++) output[i] = Math.max(output[i], levels[index][offset + i]);
            }
            if (times[index] <= afterNs) break;
        }
        if (!found) Arrays.fill(output, 0);
        return found;
    }

    synchronized void clear() { count = 0; }
}
