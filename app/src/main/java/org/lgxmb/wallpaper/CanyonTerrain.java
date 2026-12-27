// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.nio.FloatBuffer;

/** Spectrum rows travel from the horizon toward the viewer. Kept with the CPU scene across GL surfaces. */
final class CanyonTerrain {
    static final int SIZE = 128;
    final float[] rows = new float[SIZE * SIZE];
    private final float[] targets = new float[SIZE * SIZE];
    private final float[] valleyRows = new float[SIZE * SIZE], valleyTargets = new float[SIZE * SIZE];
    final float[] rowSlides = new float[SIZE];
    final long[] rowRevisions = new long[SIZE];
    final CanyonFlight flight = new CanyonFlight();
    // The spring advances on real rows. Startup can fill the visible grid independently.
    private final float[] height = new float[SIZE], velocity = new float[SIZE];
    private final float[] row = new float[SIZE], target = new float[SIZE];
    // Both springs are linear. Keeping the valley separate lets the music fade in
    // or reseed without fading or rewriting the terrain under it.
    private final float[] valley = new float[SIZE], valleyVelocity = new float[SIZE], valleyTarget = new float[SIZE];
    private final float[] lastValley = new float[4];
    private final float[] lift = new float[SIZE], response = new float[SIZE];
    private final float[] audio = new float[SIZE];
    private final float[] rowAudio = new float[SIZE];
    private MusicSnapshots capture;
    private long previousFrameNs, lastRowNs;
    double fraction;
    long committed, revision;
    double detailPhase, elapsedSeconds;
    private double lastDetailPosition;
    private float lastDetailScale = Float.NaN;
    private float lastSlide = Float.NaN;
    private float lastWidth;
    private float lastSpeed;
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

    void setCapture(MusicSnapshots source, long previousNs) {
        if (capture != source || previousNs != previousFrameNs) lastRowNs = previousNs;
        capture = source;
        previousFrameNs = previousNs;
    }

    void advance(float seconds, float speed, float width, float detailScale, float[] spectrum) {
        advance(seconds, speed, width, detailScale, 0, spectrum, 0);
    }

    void advance(float seconds, float speed, float width, float detailScale, float slide, float[] spectrum, long frameNs) {
        advance(seconds, speed, width, detailScale, slide, spectrum, frameNs, null);
    }

    void advance(float seconds, float[] preset, float[] spectrum, long frameNs) {
        advance(seconds, preset[6], preset[42], preset[41], .25f * preset[43], spectrum, frameNs, preset);
    }

    private void advance(float seconds, float speed, float width, float detailScale, float slide, float[] spectrum,
                         long frameNs, float[] preset) {
        float elapsed = Math.min(seconds, .1f);
        boolean live = capture != null && spectrum != null && audioBlendLeft <= 0;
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
        // The flight samples a changing speed at the end of the frame. Integrate the
        // ramp by its midpoint, retaining the stock 60 Hz half-tick lead.
        // Keep exact packet boundaries when a beat coincides with a row crossing.
        double step = capture != null && elapsed > 0 && frameNs > previousFrameNs
                ? Math.min(frameNs - previousFrameNs, 100_000_000L) * 1e-9 : elapsed;
        double distance = step * speed;
        if (elapsed > 0 && lastSpeed > 0 && speed > 0)
            distance += .5 * (1. / 60 - step) * (speed - lastSpeed);
        lastSpeed = speed;
        if (elapsed > 0) {
            previousFrameNs = frameNs;
            if (!live) lastRowNs = frameNs;
        }
        advanceRows(step, distance, width, slide, audio, live ? capture : null, preset);
        // A preset can change the texture scale mid-flight. Only new travel uses the new scale.
        double position = committed + fraction;
        double scale = Float.isNaN(lastDetailScale) ? detailScale : .5 * (lastDetailScale + (double) detailScale);
        // Both material axes span 127 intervals. Keep V continuous across the 128-row ring.
        detailPhase = (detailPhase + (position - lastDetailPosition) * scale / (SIZE - 1)) % 1.;
        lastDetailPosition = position;
        lastDetailScale = detailScale;
    }

    float audioHeightGain() {
        return seedFade * seedFade * (3 - 2 * seedFade);
    }

    void advance(float seconds, float speed, float width, float[] spectrum) {
        float elapsed = Math.min(seconds, .1f);
        advanceRows(elapsed, elapsed * speed, width, 0, spectrum, null, null);
    }

    private void advanceRows(double elapsed, double distance, float width, float slide, float[] spectrum,
                             MusicSnapshots history, float[] preset) {
        if (Float.isNaN(lastSlide)) {
            // The first pose covers the entire grid, even before any music arrives.
            java.util.Arrays.fill(rowSlides, slide);
            lastSlide = slide;
            lastWidth = width;
            if (preset != null) {
                System.arraycopy(preset, 20, lastValley, 0, 4);
                initializeValley(preset);
            }
        }
        if (!(elapsed > 0 && distance > 0)) return;
        // The startup fill follows the live preview, even between widely spaced rows.
        float peak = shape(spectrum, width);
        boolean audible = peak > 0;
        boolean start = audible && committed - lastSignal >= SIZE;
        if (audible) lastSignal = committed;
        seedFade = start ? 0 : Math.min(1, seedFade + 3 * (float) elapsed);
        peak = Math.max(peak, 1);
        double startingFraction = fraction;
        if (start) seedStart = committed;
        fraction += distance;
        while (fraction >= 1 - 1e-10) {
            fraction = Math.max(0, fraction - 1);
            double remaining = fraction / distance;
            float rowWidth = (float) (width + remaining * (lastWidth - width));
            if (history != null) {
                // Split a long draw at each crossing. Fast draws leave the audio
                // window open until the row is due. Very slow flights take only
                // recent peaks so a new ridge never replays a second of old music.
                long endNs = previousFrameNs - Math.round(remaining * elapsed * 1e9);
                history.readPeaks(Math.max(lastRowNs, endNs - 100_000_000L), endNs, 0, rowAudio);
                lastRowNs = endNs;
                peak = Math.max(1, shape(rowAudio, rowWidth));
            } else if (rowWidth != spectrumWidth) {
                peak = Math.max(1, shape(spectrum, rowWidth));
            }
            if (preset != null) {
                shapeValley(preset, remaining);
                spring(valley, valleyVelocity, valleyTarget);
            }
            commit(1 / peak, (float) (slide + remaining * (lastSlide - slide)));
        }
        // Fill only the missing rows. A long frame may cross a live row before the first note.
        if (start || seedPosition < SIZE)
            seedHistory(elapsed, distance, startingFraction, start, history, width, spectrum);
        lastSlide = slide;
        lastWidth = width;
        if (preset != null) System.arraycopy(preset, 20, lastValley, 0, 4);
    }

    private float shape(float[] spectrum, float width) {
        if (width != spectrumWidth) {
            spectrumWidth = width;
            for (int x = 0; x < SIZE; x++) {
                float centre = 1 - Math.abs(x - 64) / 64f;
                lift[x] = (float) Math.exp(width * centre);
            }
        }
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
        return audible ? peak : 0;
    }

    private void initializeValley(float[] preset) {
        if (preset[20] == 0 || preset[23] == 0) return;
        shapeValley(preset, 0);
        // Start on a settled floor even for a slow flight. Two grid lengths
        // settle the outermost spring (0.995 lag) below the texture precision.
        System.arraycopy(valleyTarget, 0, valley, 0, SIZE);
        for (int i = 0; i < 2 * SIZE; i++) spring(valley, valleyVelocity, valleyTarget);
        for (int slot = 0; slot < SIZE; slot++) storeValley(slot);
    }

    private void shapeValley(float[] preset, double remaining) {
        float h = (float) (preset[20] + remaining * (lastValley[0] - preset[20]));
        float centre = (float) (preset[21] + remaining * (lastValley[1] - preset[21]));
        float width = (float) (preset[22] + remaining * (lastValley[2] - preset[22]));
        float sharp = (float) (preset[23] + remaining * (lastValley[3] - preset[23]));
        for (int x = 0; x < SIZE; x++) {
            float edge = Math.abs(x / 64f - 1 - centre);
            float t = Math.max(0, Math.min(1, (edge - width) * sharp));
            valleyTarget[x] = h * t * t * (3 - 2 * t);
        }
    }

    private void spring(float[] values, float[] speed, float[] goal) {
        for (int x = 0; x < SIZE; x++) {
            float step = speed[x] + (goal[x] - values[x]) * response[x];
            values[x] += step;
            speed[x] = step * (.5f * (1 - response[x]));
        }
        filter(values);
    }

    private void commit(float scale, float slide) {
        for (int x = 0; x < SIZE; x++) target[x] = row[x] * scale;
        spring(height, velocity, target);
        committed++;
        int slot = (int) committed & (SIZE - 1);
        rowSlides[slot] = slide;
        storeValley(slot);
        storeRow(height, slot);
    }

    private void storeValley(int slot) {
        System.arraycopy(valley, 0, valleyRows, slot * SIZE, SIZE);
        System.arraycopy(valleyTarget, 0, valleyTargets, slot * SIZE, SIZE);
    }

    private void storeRow(float[] values, int slot) {
        System.arraycopy(values, 0, rows, slot * SIZE, SIZE);
        System.arraycopy(target, 0, targets, slot * SIZE, SIZE);
        rowRevisions[slot] = ++revision;
    }

    // Each pair carries the mesh height and undamped target used by the scan line.
    void writeRows(FloatBuffer out, int first, int count) {
        for (int i = first * SIZE, end = (first + count) * SIZE; i < end; i++)
            out.put(rows[i]).put(targets[i]).put(valleyRows[i]).put(valleyTargets[i]);
    }

    private final float[] rowWork = new float[SIZE];

    // A slow preset can take two minutes to cross an empty grid. Give those missing rows
    // the first two seconds of actual music. Normal rows always win as they arrive.
    private void seedHistory(double elapsed, double distance, double startingFraction, boolean start,
                             MusicSnapshots history, float width, float[] spectrum) {
        final long period = 2_000_000_000L / SIZE;
        double step = elapsed * (SIZE / 2.);
        if (start) {
            seedPosition = 0;
            float peak = 0;
            if (history != null) {
                // Begin at the first audible packet, even if this draw includes earlier silence.
                long begin = previousFrameNs - Math.round(elapsed * 1e9);
                long after = begin - 1;
                while (after < previousFrameNs) {
                    long first = history.readPeakStart(after, previousFrameNs, 0, rowAudio);
                    if (first <= after || !history.read(first, 0, rowAudio)) break;
                    double age = (previousFrameNs - first) / (double) period;
                    float firstPeak = shape(rowAudio, (float) (width + age / step * (lastWidth - width)));
                    if (firstPeak > 0) {
                        peak = firstPeak;
                        seedStart += (long) (startingFraction + distance * (1 - age / step) - 1e-10);
                        step = age;
                        break;
                    }
                    after = first;
                }
            }
            seedShape(peak > 0 ? peak : shape(spectrum, width));
            for (long i = committed + 1; i <= seedStart + SIZE; i++) storeRow(rowWork, (int) i & (SIZE - 1));
        }
        int from = (int) (seedPosition + 1e-10);
        double cursor = seedPosition + step;
        seedPosition = cursor + 1e-10 >= SIZE ? SIZE : cursor;
        int to = (int) (seedPosition + 1e-10);
        if (from == to) return;
        // Hold the preview through silence. Each replacement takes its own 1/64 s of history.
        if (history == null && !start) {
            float peak = shape(spectrum, width);
            if (!(peak > 0)) return;
            seedShape(peak);
        }
        for (int i = from + 1; i <= to; i++) {
            long slot = seedStart + i;
            if (slot <= committed) continue;
            if (history != null) {
                long endNs = previousFrameNs - Math.round((cursor - i) * period);
                if (!history.readPeaks(endNs - period, endNs, 0, rowAudio)) continue;
                double remaining = (cursor - i) / (elapsed * (SIZE / 2.));
                float rowPeak = shape(rowAudio, (float) (width + remaining * (lastWidth - width)));
                if (!(rowPeak > 0)) continue;
                seedShape(rowPeak);
            }
            storeRow(rowWork, (int) slot & (SIZE - 1));
        }
    }

    private void seedShape(float peak) {
        peak = Math.max(1, peak);
        for (int x = 0; x < SIZE; x++) rowWork[x] = target[x] = row[x] / peak;
        filter(rowWork);
    }

    private static void filter(float[] values) {
        // The left neighbour has already been updated during this pass.
        for (int pass = 0; pass < 5; pass++) {
            for (int x = 0; x < SIZE; x++) {
                float left = values[Math.max(0, x - 1)], right = values[Math.min(SIZE - 1, x + 1)];
                values[x] = .5f * values[x] + .25f * (left + right);
            }
        }
    }
}
