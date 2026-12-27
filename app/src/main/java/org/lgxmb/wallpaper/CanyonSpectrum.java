// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.util.Arrays;

/** Stock music analyzer for playback and microphone samples. */
final class CanyonSpectrum {
    private static final int N = 512;
    private static final int MIN_CAPTURE_SIZE = 128; // Android Visualizer's minimum, in source samples.
    private static final int DOWNSAMPLE_PHASES = 32;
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
    private short[] playbackPcm = new short[0];
    private short[] accentPcm = new short[0];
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
        // An already active effect may expose less than 4 ms of audio. Use the
        // longest whole-ms delay that still overlaps it, down to the reader's 1 ms minimum.
        if (1000 * samples <= 4 * rate) return Math.max(1, (1000 * samples - 1) / rate);
        // Keep the 60 Hz update on normal routes and leave headroom where possible.
        return Math.max(4, Math.min(16, 1000 * samples / rate - 1));
    }

    void analyze(byte[] input, int rate, float[] output) {
        analyze(input, rate, output, false);
    }

    void analyze(byte[] input, int rate, float[] output, boolean recoverPeaks) {
        ensurePlaybackBuffer(input.length);
        for (int i = 0; i < input.length; i++) playbackPcm[i] = (short) (((input[i] & 255) - 128) << 8);
        analyze(playbackPcm, rate, output, recoverPeaks, 1);
    }

    private void ensurePlaybackBuffer(int length) {
        if (playbackPcm.length != length) playbackPcm = new short[length];
    }

    void resetPlaybackLevel() {
        playbackPeak = 0;
        playbackTimeMs = 0;
    }

    void analyzePlayback(byte[] input, int rate, float[] output, long timeMs, int boostDb) {
        ensurePlaybackBuffer(input.length);
        for (int i = 0; i < input.length; i++) playbackPcm[i] = (short) (((input[i] & 255) - 128) << 8);
        analyzePlayback(playbackPcm, rate, output, timeMs, boostDb);
    }

    void analyzePlayback(short[] input, int rate, float[] output, long timeMs, int boostDb) {
        int low = Short.MAX_VALUE, high = Short.MIN_VALUE;
        for (short value : input) {
            low = Math.min(low, value);
            high = Math.max(high, value);
        }
        // Some output effects still return attenuated samples. Normalize usable signal and
        // hold recent peaks through short dips. Measure in Android Visualizer units while
        // retaining all PCM16 precision in the FFT.
        float span = (high - low) / 256f;
        if (span <= 2) {
            Arrays.fill(output, 0);
            return;
        }
        // Samples that span only a few codes carry mostly quantization error.
        float gain = playbackGain(Math.max(-low, high) / 256f, Math.max(1, (span - 2) * .5f), timeMs, boostDb);
        analyze(input, rate, output, true, gain);
    }

    /** One 48 kHz loopback window. Only [start, end) contains real samples. */
    void analyzePlayback48k(float[] left, float[] right, int start, int end, float[] output, long timeMs, int boostDb) {
        if (right != null && Arrays.equals(left, right)) right = null;
        // Exclude startup and end padding from the DC and PCM16 dither checks.
        // Gate independently but use a shared gain so stereo panning survives.
        float peak = 0, span = 0;
        boolean leftActive = false, rightActive = false;
        for (int channel = 0; channel < (right == null ? 1 : 2); channel++) {
            float[] input = channel == 0 ? left : right;
            float low = Float.POSITIVE_INFINITY, high = Float.NEGATIVE_INFINITY;
            for (int i = start; i < end; i++) {
                low = Math.min(low, input[i]);
                high = Math.max(high, input[i]);
            }
            float range = (high - low) * 32768;
            if (!(range > 4) || !Float.isFinite(range)) continue;
            if (channel == 0) leftActive = true;
            else rightActive = true;
            peak = Math.max(peak, Math.max(-low, high));
            span = Math.max(span, range);
        }
        if (!leftActive) Arrays.fill(output, 0);
        if (!leftActive && !rightActive) return;
        float gain = playbackGain(peak * 128, Math.min(2048, (span - 4) * 256), timeMs, boostDb);
        if (leftActive) measureChannel(left, gain, output);
        if (right == null) return;
        if (!rightActive) {
            Arrays.fill(output, 64, 128, 0);
            return;
        }
        // Canyon reads staggered edges from opposite channels. The add-on
        // detectors take the stronger band after the FFT to avoid cancellation.
        measureChannel(right, gain, earlier);
        System.arraycopy(earlier, 64, output, 64, 64);
        for (int i = MusicBands.CANYON_LEVELS; i < output.length; i++)
            output[i] = Math.max(output[i], earlier[i]);
    }

    private void measureChannel(float[] input, float gain, float[] output) {
        for (int i = 0; i < N; i++) real[reverse[i]] = input[i] * window[i];
        fft(gain);
        measure(output, false);
    }

    private float playbackGain(float peak, float limit, long timeMs, int boostDb) {
        float previous = playbackPeak * (float) Math.exp(-(timeMs - playbackTimeMs) / 350.0);
        playbackPeak = Math.max(peak, previous);
        playbackTimeMs = timeMs;
        float gain = Math.min(126 / playbackPeak, limit);
        if (boostDb != 0) gain *= (float) Math.pow(10, boostDb / 20.0);
        return gain;
    }

    void analyze(short[] input, int rate, float[] output, boolean recoverPeaks, float gain) {
        if (rate <= 0 || input.length < MIN_CAPTURE_SIZE) {
            Arrays.fill(output, 0);
            return;
        }
        double step = rate / 48_000.0;
        if (rate > 48_000 && rate != filterRate) {
            // Use each ratio's exact phases. Rounding down to a fixed 32-phase
            // grid can turn treble into a false bass pulse at fractional rates.
            int phases = switch (rate) {
                case 64_000 -> 3;
                case 88_200 -> 80;
                case 176_400 -> 40;
                case 96_000, 192_000 -> 1;
                default -> DOWNSAMPLE_PHASES;
            };
            // A half millisecond on each side keeps the 22 kHz filter's
            // transition band below the analyzer's 24 kHz Nyquist limit.
            lowPass = makeLowPass(phases, (int) Math.ceil(24 * step), 22_000.0 / rate);
            filterRate = rate;
        }
        boolean hasAddonBands = output.length >= MusicBands.SNAPSHOT_SIZE;
        int windowSize = (int) Math.ceil(1 + (N - 1) * step);
        int earlierEnd = Math.max(windowSize, input.length - rate / 125);
        boolean useEarlier = recoverPeaks && earlierEnd < input.length;
        if (useEarlier) {
            // Short accents can land between the latest 512-sample windows of consecutive reads.
            transform(input, earlierEnd, step, gain);
            measureEdges(earlier);
            if (hasAddonBands) MusicBands.measure(magnitude, earlier);
        }
        transform(input, input.length, step, gain);
        measure(output, useEarlier);
        if (recoverPeaks) recoverAccent(input, earlierEnd, windowSize, step, gain, output);
    }

    // Both Gaussian windows can put a short hit near a faint edge. Reserve
    // one extra FFT for isolated hits with half the energy in just 2 ms.
    private static int accentCenter(short[] input, int first, int width) {
        if (width < 2 || width * 3 > input.length - first) return -1;
        long total = 0, rolling = 0, peak = 0;
        int end = first + width;
        for (int i = first; i < input.length; i++) {
            int square = input[i] * input[i];
            total += square;
            rolling += square;
            if (i >= first + width) rolling -= input[i - width] * input[i - width];
            if (rolling > peak) {
                peak = rolling;
                end = i + 1;
            }
        }
        if (peak == 0 || peak * 2 < total) return -1;
        long moment = 0;
        for (int i = Math.max(first, end - width); i < end; i++)
            moment += (long) i * input[i] * input[i];
        int center = (int) ((moment + peak / 2) / peak);
        // Skip fragments inside the half-millisecond fade at either cut edge.
        return Math.min(center - first, input.length - 1 - center) < width / 4 ? -1 : center;
    }

    private void recoverAccent(short[] input, int earlierEnd, int count, double step, float gain, float[] output) {
        // Stay inside the original windows so the shift never replays an old hit.
        int first = earlierEnd - count;
        int width = (int) (96 * step);
        int center = accentCenter(input, first, width);
        if (center < 0) return;
        int tail = (int) Math.round(255 * step);
        int latest = input.length < count ? input.length / 2 : input.length - 1 - tail;
        int earliest = latest - Math.max(0, input.length - earlierEnd);
        if (Math.min(Math.abs(earliest - center), Math.abs(latest - center)) < width / 2) return;
        if (accentPcm.length != count) accentPcm = new short[count];
        int shift = count - 1 - tail - center;
        int from = Math.max(first, -shift), to = from + shift;
        int length = Math.min(input.length - from, count - to);
        System.arraycopy(input, from, accentPcm, to, length);
        // Fade partial captures into padding over 0.5 ms to avoid a hard step.
        int fade = (int) (24 * step);
        for (int i = 0; i < fade; i++) {
            float t = (float) i / fade;
            t = t * t * (3 - 2 * t);
            if (to > 0) accentPcm[to + i] = (short) (accentPcm[to + i] * t);
            if (to + length < count)
                accentPcm[to + length - 1 - i] = (short) (accentPcm[to + length - 1 - i] * t);
        }
        transform(accentPcm, count, step, gain);
        Arrays.fill(accentPcm, (short) 0);
        measure(earlier, false);
        for (int i = 0; i < Math.min(output.length, earlier.length); i++)
            output[i] = Math.max(output[i], earlier[i]);
    }

    private void measure(float[] output, boolean useEarlier) {
        measureEdges(levels);
        // The log scale is monotonic. Convert only the louder of the two measurements.
        for (int i = 0; i < levels.length; i++) {
            float peak = useEarlier ? Math.max(levels[i], earlier[i]) : levels[i];
            levels[i] = LEVEL * (float) Math.log1p(512 * peak);
        }
        // Adjacent bands share a boundary. The renderer expects all lower edges, then all upper edges.
        System.arraycopy(levels, 0, output, 0, 64);
        System.arraycopy(levels, 1, output, 64, 64);
        if (output.length < MusicBands.SNAPSHOT_SIZE) return;
        MusicBands.measure(magnitude, output);
        if (useEarlier) {
            for (int i = MusicBands.CANYON_LEVELS; i < MusicBands.SNAPSHOT_SIZE; i++) {
                output[i] = Math.max(earlier[i], output[i]);
            }
        }
    }

    // Resample to the firmware's 48 kHz. Centre a short capture in the FFT window.
    private void transform(short[] input, int end, double step, float gain) {
        int count = (int) Math.min(N, 1 + Math.floor((end - 1) / step));
        int padding = (N - count) / 2;
        double start = Math.max(0, end - 1 - (count - 1) * step);
        if (count < N) Arrays.fill(real, 0);
        for (int i = 0; i < count; i++) {
            float sample;
            if (step == 1) sample = input[end - count + i];
            else if (step == 44_100 / 48_000.0) sample = CdFilter.sample(input, end, count - 1 - i);
            else if (step == 32_000 / 48_000.0) sample = RadioFilter.sample(input, end, count - 1 - i);
            else sample = resample(input, end, Math.min(end - 1, start + i * step), step);
            int position = padding + i;
            real[reverse[position]] = sample * window[position] / 32768;
        }
        fft(gain);
    }

    private void fft(float gain) {
        Arrays.fill(imaginary, 0);
        for (int span = 2; span <= N; span *= 2) {
            int half = span / 2, stride = N / span;
            for (int base = 0; base < N; base += span) {
                // The first butterfly in each group has no phase rotation.
                int odd = base + half;
                float oddReal = real[odd], oddImaginary = imaginary[odd];
                real[odd] = real[base] - oddReal;
                imaginary[odd] = imaginary[base] - oddImaginary;
                real[base] += oddReal;
                imaginary[base] += oddImaginary;
                for (int j = 1; j < half; j++) {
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

    // 32 -> 48 kHz has just three phases. Cubic interpolation creates
    // a second ridge at 32 kHz minus the original treble frequency.
    private static final class RadioFilter {
        private static final float[][] TAPS = makeLowPass(3, 24, .5);

        static float sample(short[] input, int end, int samplesBack) {
            return upsample(input, end, samplesBack * 2, TAPS);
        }
    }

    // 44.1 -> 48 kHz advances by 147/160 of a source sample. Cache the exact
    // phases on first use so switching routes never rebuilds this filter.
    private static final class CdFilter {
        private static final int PHASES = 160;
        private static final float[][] TAPS = makeLowPass(PHASES, 24, .5);

        static float sample(short[] input, int end, int samplesBack) {
            return upsample(input, end, samplesBack * 147, TAPS);
        }
    }

    private static float upsample(short[] input, int end, int distance, float[][] taps) {
        // Count back from the newest sample, including on short captures.
        int index = end - 1 - distance / taps.length;
        int phase = distance % taps.length;
        if (phase == 0) return input[index];
        return filteredSample(input, end, index - 1, taps[taps.length - phase]);
    }

    private float resample(short[] input, int end, double at, double step) {
        int index = (int) at;
        if (step > 1) {
            int phase = (int) (lowPass.length * (at - index) + .5);
            if (phase == lowPass.length) {
                index++;
                phase = 0;
            }
            if (phase == 0) return symmetricSample(input, end, index, lowPass[0]);
            return filteredSample(input, end, index, lowPass[phase]);
        }
        int b = input[index];
        float sample = b;
        if (at != index) {
            int a = input[Math.max(0, index - 1)];
            int c = input[Math.min(index + 1, end - 1)];
            int d = input[Math.min(index + 2, end - 1)];
            float f = (float) (at - index);
            sample += .5f * f * ((c - a) + f * ((2*a - 5*b + 4*c - d) + f * (3*(b - c) - a + d)));
        }
        return sample;
    }

    private static float[][] makeLowPass(int phases, int radius, double cutoff) {
        float[][] filter = new float[phases][2 * radius + 1];
        for (int phase = 0; phase < phases; phase++) {
            float[] taps = filter[phase];
            double fraction = (double) phase / phases;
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
        return filter;
    }

    // Integer phases are symmetric. Pair samples before multiplying so 96
    // and 192 kHz keep the same multiply count as the shorter filter.
    private static float symmetricSample(short[] input, int end, int index, float[] taps) {
        int radius = taps.length / 2;
        float sample = input[index] * taps[radius];
        if (index >= radius && index + radius < end) {
            for (int i = 1; i < radius; i++)
                sample += (input[index - i] + input[index + i]) * taps[radius - i];
        } else {
            for (int i = 1; i < radius; i++)
                sample += (input[Math.max(0, index - i)] + input[Math.min(end - 1, index + i)]) * taps[radius - i];
        }
        return sample;
    }

    private static float filteredSample(short[] input, int end, int index, float[] taps) {
        int start = index - taps.length / 2;
        float sample = 0;
        if (start >= 0 && start + taps.length <= end) {
            for (int i = 0; i < taps.length; i++) sample += input[start + i] * taps[i];
            return sample;
        }
        for (int i = 0; i < taps.length; i++) {
            int at = Math.max(0, Math.min(end - 1, start + i));
            sample += input[at] * taps[i];
        }
        return sample;
    }

    private void measureEdges(float[] edges) {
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
            edges[i] = smooth[index] + (at - index) * (smooth[Math.min(255, index + 1)] - smooth[index]);
        }
    }
}
