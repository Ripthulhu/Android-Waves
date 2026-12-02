// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.util.Arrays;

/** Stock music analyzer, fed Android's unsigned eight-bit mono output samples. */
final class CanyonSpectrum {
    private static final int N = 512;
    private static final int MIN_CAPTURE_SIZE = 128; // Android Visualizer's minimum, in source samples.
    private static final int RESAMPLE_PHASES = 32;
    private final float[] window = new float[N], kernel = new float[17];
    private final float[] real = new float[N], imaginary = new float[N];
    private final float[] cos = new float[N / 2], sin = new float[N / 2];
    private final float[] magnitude = new float[N / 2], smooth = new float[N / 2];
    private final float[] boundaries = new float[65], levels = new float[65];
    private final float[] earlier = new float[MusicBands.SNAPSHOT_SIZE];
    private final boolean[] needed = new boolean[N / 2];
    private final int[] reverse = new int[N];
    private static final float LEVEL = (float) (3 / Math.log(513));
    private float[][] lowPass;
    private int filterRate;
    private float playbackPeak;
    private long playbackTimeMs;

    CanyonSpectrum() {
        for (int i = 0; i < N; i++) {
            window[i] = gaussian(i, N / 2);
            reverse[i] = Integer.reverse(i) >>> 23;
        }
        for (int i = 0; i < cos.length; i++) {
            double phase = -2 * Math.PI * i / N;
            cos[i] = (float) Math.cos(phase);
            sin[i] = (float) Math.sin(phase);
        }
        float total = 0;
        for (int i = 0; i < kernel.length; i++) total += kernel[i] = gaussian(i, 8);
        for (int i = 0; i < kernel.length; i++) kernel[i] /= total;
        double scale = 255 / (Math.pow(2, 3.984619140625) - 1);
        for (int i = 0; i < boundaries.length; i++) {
            int bin = i * 255 / 64;
            float at = (float) (scale * (Math.pow(2, (bin + 1 / 64.0) / 64) - 1));
            boundaries[i] = Math.min(255, at);
            int index = (int) boundaries[i];
            needed[index] = needed[Math.min(255, index + 1)] = true;
        }
    }

    private static float gaussian(int i, int half) {
        double x = (i - half) * 2.355 / half;
        return (float) ((Math.pow(2.7, -x * x / .56) - Math.pow(2.7, -2.355 * 2.355 / .56))
                * 2.5 / Math.sqrt(6.36159));
    }

    static int captureIntervalMs(int samples, int rate) {
        // Keep the 60 Hz update on normal routes and leave headroom on shorter captures.
        return Math.max(4, Math.min(16, 1000 * samples / rate - 1));
    }

    void analyze(byte[] input, int rate, float[] output) {
        analyze(input, rate, output, false);
    }

    void analyze(byte[] input, int rate, float[] output, boolean recoverPeaks) {
        analyze(input, rate, output, recoverPeaks, 1);
    }

    void resetPlaybackLevel() {
        playbackPeak = 0;
        playbackTimeMs = 0;
    }

    void analyzePlayback(byte[] input, int rate, float[] output, long timeMs, int boostDb) {
        int low = 255, high = 0;
        for (byte sample : input) {
            int value = sample & 255;
            low = Math.min(low, value);
            high = Math.max(high, value);
        }
        // Some output effects still return attenuated samples. Normalize usable signal and
        // hold recent peaks through short dips to preserve the shape of the beat.
        int span = high - low;
        if (span <= 2) {
            Arrays.fill(output, 0);
            return;
        }
        int peak = Math.max(128 - low, high - 128);
        float previous = playbackPeak * (float) Math.exp(-(timeMs - playbackTimeMs) / 350.0);
        playbackPeak = Math.max(peak, previous);
        playbackTimeMs = timeMs;
        // Samples that span only a few codes carry mostly quantization error.
        float gain = Math.min(126 / playbackPeak, Math.max(1, (span - 2) * .5f));
        if (boostDb != 0) gain *= (float) Math.pow(10, boostDb / 20.0);
        analyze(input, rate, output, true, gain);
    }

    private void analyze(byte[] input, int rate, float[] output, boolean recoverPeaks, float gain) {
        if (rate <= 0 || input.length < MIN_CAPTURE_SIZE) {
            Arrays.fill(output, 0);
            return;
        }
        double step = rate / 48_000.0;
        if (rate > 48_000 && rate != filterRate) prepareLowPass(rate, step);
        boolean hasAddonBands = output.length >= MusicBands.SNAPSHOT_SIZE;
        int earlierEnd = Math.max((int) Math.ceil(1 + (N - 1) * step), input.length - rate / 125);
        boolean useEarlier = recoverPeaks && earlierEnd < input.length;
        if (useEarlier) {
            // Short accents can land between the latest 512-sample windows of consecutive reads.
            transform(input, earlierEnd, step, gain);
            writeCanyonLevels(earlier);
            if (hasAddonBands) MusicBands.measure(magnitude, earlier);
        }
        transform(input, input.length, step, gain);
        writeCanyonLevels(output);
        if (hasAddonBands) MusicBands.measure(magnitude, output);
        if (useEarlier) {
            int count = hasAddonBands ? MusicBands.SNAPSHOT_SIZE : MusicBands.CANYON_LEVELS;
            for (int i = 0; i < count; i++) {
                output[i] = Math.max(output[i], earlier[i]);
            }
        }
    }

    // Resample to the firmware's 48 kHz. Centre a short capture in the FFT window.
    private void transform(byte[] input, int end, double step, float gain) {
        int count = (int) Math.min(N, 1 + Math.floor((end - 1) / step));
        int padding = (N - count) / 2;
        double start = Math.max(0, end - 1 - (count - 1) * step);
        if (count < N) Arrays.fill(real, 0);
        for (int i = 0; i < count; i++) {
            double at = Math.min(end - 1, start + i * step);
            int index = (int) at;
            int b = input[index] & 255;
            float sample = b - 128;
            if (step > 1) {
                sample = filteredSample(input, end, index, at - index);
            } else if (at != index) {
                int a = input[Math.max(0, index - 1)] & 255;
                int c = input[Math.min(index + 1, end - 1)] & 255;
                int d = input[Math.min(index + 2, end - 1)] & 255;
                float f = (float) (at - index);
                sample += .5f * f * ((c - a) + f * ((2*a - 5*b + 4*c - d) + f * (3*(b - c) - a + d)));
            }
            int position = padding + i;
            real[reverse[position]] = sample * window[position] / 128;
        }
        Arrays.fill(imaginary, 0);
        for (int span = 2; span <= N; span *= 2) {
            int half = span / 2, stride = N / span;
            for (int base = 0; base < N; base += span) {
                for (int j = 0; j < half; j++) {
                    int a = base + j, b = a + half, k = j * stride;
                    float r = real[b] * cos[k] - imaginary[b] * sin[k];
                    float im = real[b] * sin[k] + imaginary[b] * cos[k];
                    real[b] = real[a] - r;
                    imaginary[b] = imaginary[a] - im;
                    real[a] += r;
                    imaginary[a] += im;
                }
            }
        }
        float scale = gain / N;
        for (int i = 0; i < magnitude.length; i++)
            magnitude[i] = (float) Math.sqrt(real[i] * real[i] + imaginary[i] * imaginary[i]) * scale;
    }

    private void prepareLowPass(int rate, double step) {
        // Limit the input to the 48 kHz analyzer's passband before discarding samples.
        int radius = (int) Math.ceil(12 * step);
        double cutoff = 22_000.0 / rate;
        lowPass = new float[RESAMPLE_PHASES][2 * radius + 1];
        for (int phase = 0; phase < RESAMPLE_PHASES; phase++) {
            float[] taps = lowPass[phase];
            double fraction = (double) phase / RESAMPLE_PHASES;
            double sum = 0;
            for (int i = 0; i < taps.length; i++) {
                double x = i - radius - fraction;
                double sinc = x == 0 ? 2 * cutoff : Math.sin(2 * Math.PI * cutoff * x) / (Math.PI * x);
                double taper = Math.abs(x) < radius ? .5 + .5 * Math.cos(Math.PI * x / radius) : 0;
                taps[i] = (float) (sinc * taper);
                sum += taps[i];
            }
            for (int i = 0; i < taps.length; i++) taps[i] /= (float) sum;
        }
        filterRate = rate;
    }

    private float filteredSample(byte[] input, int end, int index, double fraction) {
        float[] taps = lowPass[(int) (RESAMPLE_PHASES * fraction)];
        int start = index - taps.length / 2;
        float sample = 0;
        for (int i = 0; i < taps.length; i++) {
            int at = Math.max(0, Math.min(end - 1, start + i));
            sample += ((input[at] & 255) - 128) * taps[i];
        }
        return sample;
    }

    private void writeCanyonLevels(float[] output) {
        for (int i = 0; i < smooth.length; i++) {
            if (!needed[i]) continue;
            float sum = 0;
            for (int j = Math.max(0, i - 8); j <= Math.min(255, i + 8); j++)
                sum += magnitude[j] * kernel[j - i + 8];
            smooth[i] = sum;
        }
        for (int i = 0; i < boundaries.length; i++) {
            float at = boundaries[i];
            int index = (int) at;
            float value = smooth[index] + (at - index) * (smooth[Math.min(255, index + 1)] - smooth[index]);
            levels[i] = LEVEL * (float) Math.log1p(512 * value);
        }
        // Adjacent bands share a boundary. The renderer expects all lower edges, then all upper edges.
        System.arraycopy(levels, 0, output, 0, 64);
        System.arraycopy(levels, 1, output, 64, 64);
    }
}
