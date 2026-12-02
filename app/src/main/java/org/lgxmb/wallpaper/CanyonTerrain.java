// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** Spectrum rows travel from the horizon toward the viewer. Kept with the CPU scene across GL surfaces. */
final class CanyonTerrain {
    static final int SIZE = 128;
    final float[] rows = new float[SIZE * SIZE];
    final long[] rowRevisions = new long[SIZE];
    final CanyonFlight flight = new CanyonFlight();
    // The spring advances on real rows. Startup can fill the visible grid independently.
    private final float[] height = new float[SIZE], velocity = new float[SIZE];
    private final float[] row = new float[SIZE], smoothed = new float[SIZE];
    private final float[] lift = new float[SIZE], response = new float[SIZE];
    private final float[] audio = new float[SIZE];
    float fraction;
    long committed, revision;
    double detailPhase, elapsedSeconds;
    private double lastDetailPosition;
    private float lastDetailScale = Float.NaN;
    private float spectrumWidth = Float.NaN;
    private long lastSignal = -SIZE, seedStart;
    private double seedPosition = SIZE;
    private float audioBlendLeft, seedFade = 1;

    CanyonTerrain() {
        for (int x = 0; x < SIZE; x++) {
            float edge = Math.abs(x - 64) / 64f;
            response[x] = 1 - (.7f + .295f * edge);
        }
    }

    void advance(float seconds, float speed, float width, float detailScale, float[] spectrum) {
        float elapsed = Math.min(seconds, .1f);
        if (elapsed > 0) {
            elapsedSeconds += elapsed;
            if (spectrum == null) {
                // Keep moving through the last live levels while the input reconnects.
                float decay = (float) Math.exp(-elapsed / .75f);
                for (int i = 0; i < SIZE; i++) audio[i] *= decay;
                audioBlendLeft = .5f;
            } else if (audioBlendLeft > elapsed) {
                float blend = elapsed / audioBlendLeft;
                for (int i = 0; i < SIZE; i++) audio[i] += (spectrum[i] - audio[i]) * blend;
                audioBlendLeft -= elapsed;
            } else {
                audioBlendLeft = 0;
                System.arraycopy(spectrum, 0, audio, 0, SIZE);
            }
        }
        advance(seconds, speed, width, audio);
        // A preset can change the texture scale mid-flight. Only new travel uses the new scale.
        double position = committed + (double) fraction;
        double scale = Float.isNaN(lastDetailScale) ? detailScale : .5 * (lastDetailScale + (double) detailScale);
        detailPhase = (detailPhase + (position - lastDetailPosition) * scale / SIZE) % 1.;
        lastDetailPosition = position;
        lastDetailScale = detailScale;
    }

    float audioHeightGain() {
        return seedFade * seedFade * (3 - 2 * seedFade);
    }

    void advance(float seconds, float speed, float width, float[] spectrum) {
        if (!(seconds > 0 && speed > 0)) return;
        if (width != spectrumWidth) {
            spectrumWidth = width;
            for (int x = 0; x < SIZE; x++) {
                float centre = 1 - Math.abs(x - 64) / 64f;
                lift[x] = (float) Math.exp(width * centre);
            }
        }
        float elapsed = Math.min(seconds, .1f);
        float distance = elapsed * speed;
        float peak = 0;
        boolean audible = false;
        for (int x = 0; x < SIZE; x++) {
            int bin = x < 64 ? x : 191 - x;
            float sample = spectrum != null && spectrum.length >= SIZE ? spectrum[bin] : 0;
            if (!Float.isFinite(sample) || sample < 0) sample = 0;
            audible |= sample > 1e-5f;
            row[x] = sample * lift[x];
            peak = Math.max(peak, row[x]);
        }
        boolean start = audible && committed - lastSignal >= SIZE;
        if (audible) lastSignal = committed;
        seedFade = start ? 0 : Math.min(1, seedFade + 3 * elapsed);
        peak = Math.max(peak, 1);
        if (start || seedPosition < SIZE) seedHistory(elapsed, peak, start, audible);
        fraction += distance;
        while (fraction >= 1) {
            commit(1 / peak);
            fraction--;
        }
    }

    private void commit(float scale) {
        for (int x = 0; x < SIZE; x++) {
            float step = velocity[x] + (row[x] * scale - height[x]) * response[x];
            height[x] += step;
            velocity[x] = step * (.5f * (1 - response[x]));
        }
        filter(height);
        committed++;
        storeRow(height, (int) committed & (SIZE - 1));
    }

    private void storeRow(float[] values, int slot) {
        System.arraycopy(values, 0, rows, slot * SIZE, SIZE);
        rowRevisions[slot] = ++revision;
    }

    private final float[] rowWork = new float[SIZE];

    // A slow preset can take two minutes to cross an empty grid. Give those missing rows
    // the first two seconds of actual music. Normal rows always win as they arrive.
    private void seedHistory(float elapsed, float peak, boolean start, boolean audible) {
        if (start) {
            seedStart = committed;
            seedPosition = 0;
        }
        int from = (int) seedPosition;
        seedPosition = Math.min(SIZE, seedPosition + elapsed * (SIZE / 2f));
        int to = (int) seedPosition;
        // Let the window expire during silence without flattening ridges already seeded by music.
        if (!audible || (!start && from == to)) return;
        for (int x = 0; x < SIZE; x++) rowWork[x] = row[x] / peak;
        filter(rowWork);
        if (start) {
            for (int i = 0; i < SIZE; i++) storeRow(rowWork, i);
        }
        for (int i = from + 1; i <= to; i++) {
            long slot = seedStart + i;
            if (slot <= committed) continue;
            storeRow(rowWork, (int) slot & (SIZE - 1));
        }
    }

    private void filter(float[] values) {
        smooth(values, smoothed);
        smooth(smoothed, values);
        smooth(values, smoothed);
        smooth(smoothed, values);
    }

    private static void smooth(float[] source, float[] result) {
        for (int x = 0; x < SIZE; x++) {
            float left = source[Math.max(0, x - 1)], right = source[Math.min(SIZE - 1, x + 1)];
            result[x] = .5f * source[x] + .25f * (left + right);
        }
    }
}
