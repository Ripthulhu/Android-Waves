// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.util.Arrays;

/** Stock music analyzer, fed Android's unsigned eight-bit mono output samples. */
final class CanyonSpectrum {
    static final int WINDOW_SIZE = 512;
    private static final int N = WINDOW_SIZE;
    private static final int MIN_CAPTURE_SIZE = 128; // Android Visualizer's minimum, in source samples.
    private final float[] window = new float[N], kernel = new float[17];
    private final float[] real = new float[N], imaginary = new float[N];
    private final float[] cos = new float[N / 2], sin = new float[N / 2];
    private final float[] magnitude = new float[N / 2], smooth = new float[N / 2];
    private final float[] boundaries = new float[65], levels = new float[65];
    private final boolean[] needed = new boolean[N / 2];
    private final int[] reverse = new int[N];
    private static final float LEVEL = (float) (3 / Math.log(513));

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

    // Use the same peak-scaled mono range as the output effect, with a floor for near-silence.
    static void playbackWaveform(short[] stereo, int count, short[] recent, byte[] output) {
        int frames = count / 2;
        int kept = Math.min(frames, recent.length);
        int offset = recent.length - kept;
        if (offset > 0) System.arraycopy(recent, kept, recent, 0, offset);
        for (int i = 0; i < kept; i++) {
            int sample = 2 * (frames - kept + i);
            recent[offset + i] = (short) ((stereo[sample] + stereo[sample + 1]) / 2);
        }
        int peak = 128;
        for (short sample : recent) peak = Math.max(peak, Math.abs((int) sample));
        float scale = 127f / peak;
        for (int i = 0; i < output.length; i++) output[i] = (byte) (128 + Math.round(recent[i] * scale));
    }

    // Use the latest samples at the firmware's 48 kHz. Centre a short capture in the FFT window.
    void analyze(byte[] input, int rate, float[] output) {
        if (rate <= 0 || input.length < MIN_CAPTURE_SIZE) {
            Arrays.fill(output, 0);
            return;
        }
        double step = rate / 48_000.0;
        int count = (int) Math.min(N, 1 + Math.floor((input.length - 1) / step));
        int padding = (N - count) / 2;
        double start = Math.max(0, input.length - 1 - (count - 1) * step);
        if (count < N) Arrays.fill(real, 0);
        for (int i = 0; i < count; i++) {
            double at = Math.min(input.length - 1, start + i * step);
            int index = (int) at;
            int b = input[index] & 255;
            float sample = b - 128;
            if (at != index) {
                int a = input[Math.max(0, index - 1)] & 255;
                int c = input[Math.min(index + 1, input.length - 1)] & 255;
                int d = input[Math.min(index + 2, input.length - 1)] & 255;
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
        for (int i = 0; i < magnitude.length; i++)
            magnitude[i] = (float) Math.sqrt(real[i] * real[i] + imaginary[i] * imaginary[i]) / N;
        if (output.length >= MusicBands.SNAPSHOT_SIZE) MusicBands.measure(magnitude, output);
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
