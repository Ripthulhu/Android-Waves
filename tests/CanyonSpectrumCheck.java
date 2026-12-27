// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.util.Arrays;

public final class CanyonSpectrumCheck {
    public static void main(String[] args) {
        CanyonSpectrum analyzer = new CanyonSpectrum();
        float[] out = new float[128];
        // Independent 512-point DFT of identical 8-bit tones and the firmware's Gaussian kernels.
        int[] peaks = {3, 11, 36, 55};
        double[] hz = {187.5, 937.5, 6000, 16000};
        float[] amplitudes = {1.634593f, 1.689080f, 1.686173f, 1.155881f};
        for (int i = 0; i < hz.length; i++) {
            analyzer.analyze(tone(48000, hz[i], 512), 48000, out);
            for (int edge = 1; edge < 64; edge++) assert out[edge] == out[63 + edge];
            assert peak(out, 0) == peaks[i] && peak(out, 64) == peaks[i] - 1;
            assert Math.abs(out[peaks[i]] - amplitudes[i]) < .001f : out[peaks[i]];
            for (int rate : new int[]{44100, 96000}) {
                analyzer.analyze(tone(rate, hz[i], 1024), rate, out);
                assert Math.abs(peak(out, 0) - peaks[i]) <= 1 : rate + " Hz " + hz[i] + " -> " + peak(out, 0);
            }
        }
        for (int size : new int[]{128, 256}) {
            byte[] shortTone = tone(48000, 6000, size);
            byte[] padded = new byte[512];
            Arrays.fill(padded, (byte) 128);
            System.arraycopy(shortTone, 0, padded, (512 - size) / 2, size);
            float[] expected = new float[128];
            analyzer.analyze(padded, 48000, expected);
            analyzer.analyze(shortTone, 48000, out);
            assert Arrays.equals(expected, out) && out[36] > .5f : "Short capture " + size;
            for (int rate : new int[]{44100, 96000}) {
                analyzer.analyze(tone(rate, 6000, size), rate, out);
                assert Math.abs(peak(out, 0) - 36) <= 1 && out[36] > .5f : "Short capture at " + rate;
            }
        }
        byte[] nyquist = new byte[512];
        for (int i = 0; i < nyquist.length; i++) nyquist[i] = (byte) (i % 2 == 0 ? 224 : 32);
        analyzer.analyze(nyquist, 48000, out);
        assert Math.abs(out[127] - 1.609651f) < .001f : "Last upper band edge";
        byte[] quiet = new byte[512];
        Arrays.fill(quiet, (byte) 128);
        analyzer.analyze(quiet, 48000, out);
        for (float value : out) assert value == 0;
        Arrays.fill(out, 1);
        analyzer.analyze(new byte[8], 48000, out);
        for (float value : out) assert value == 0;
        checkBetweenCaptures(analyzer);
        checkRecoveredBandPeaks(analyzer);
        checkIsolatedAccents(analyzer);
        checkCaptureRates(analyzer);
        checkDownsampling(analyzer);
        checkTrebleConversion(analyzer);
        checkImpulseTiming(analyzer);
        checkPlaybackLevel(analyzer);
        checkPlaybackPcm();
        checkMicrophonePcm(analyzer);
    }

    private static void checkIsolatedAccents(CanyonSpectrum analyzer) {
        float[] bands = new float[MusicBands.SNAPSHOT_SIZE];
        int treble = MusicBands.CANYON_LEVELS + 8 * MusicBands.S + 5;
        // Move a 2 ms Hann-windowed burst through an entire polling interval,
        // including offsets at which both captures contain only part of it.
        for (int rate : new int[]{44_100, 48_000, 96_000}) {
            byte[] wave = new byte[rate == 96_000 ? 1024 : 512];
            int hop = Math.round(CanyonSpectrum.captureIntervalMs(wave.length, rate) * rate / 1000f);
            int width = rate / 500;
            byte[] burst = new byte[width];
            for (int i = 0; i < width; i++) {
                double envelope = .5 - .5 * Math.cos(2 * Math.PI * i / (width - 1));
                burst[i] = (byte) (128 + Math.round(96 * envelope * Math.sin(2 * Math.PI * i * 6000 / rate)));
            }
            for (int phase = 0; phase < hop; phase += 11) {
                float ridge = 0, detector = 0;
                for (int offset = phase + hop; offset > -width; offset -= hop) {
                    if (offset >= wave.length) continue;
                    Arrays.fill(wave, (byte) 128);
                    int from = Math.max(0, -offset), to = Math.max(0, offset);
                    System.arraycopy(burst, from, wave, to, Math.min(width - from, wave.length - to));
                    analyzer.analyze(wave, rate, bands, true);
                    ridge = Math.max(ridge, bands[36]);
                    detector = Math.max(detector, bands[treble]);
                    for (int i = 0; i < 20; i++) assert bands[i] < .05f : "Cut edge leaked into bass";
                }
                assert ridge > 1 && detector > .3f : "Weak accent at " + rate + " Hz, offset " + phase;
            }
        }
        // An older hit outside both windows must never reappear.
        short[] stale = new short[1024];
        stale[96] = Short.MIN_VALUE;
        analyzer.analyze(stale, 48_000, bands, true, 1);
        for (float band : bands) assert band == 0;
        stale[170] = 24_000;
        analyzer.analyze(stale, 48_000, bands, true, 1);
        float[] isolated = bands.clone();
        stale[96] = 0;
        analyzer.analyze(stale, 48_000, isolated, true, 1);
        assert isolated[10] > .2f && Arrays.equals(bands, isolated) : "Replayed an older hit";
    }

    private static void checkDownsampling(CanyonSpectrum analyzer) {
        float[] bands = new float[MusicBands.SNAPSHOT_SIZE];
        for (int rate : new int[]{64_000, 88_200, 96_000, 176_400, 192_000}) {
            // Fractional sample errors used to trigger the kick detector on pure treble.
            for (int hz : new int[]{16_000, 19_230}) {
                analyzer.analyze(tone(rate, hz, 1024), rate, bands, true);
                assert bands[MusicBands.CANYON_LEVELS] < .01f : "False kick at " + rate + " Hz";
            }
            analyzer.analyze(tone(rate, 20_000, 1024), rate, bands, true);
            assert Math.abs(bands[60] - 1.575f) < .01f : "20 kHz passband loss at " + rate;
            for (int hz : new int[]{24_050, 24_100}) {
                analyzer.analyze(tone(rate, hz, 1024), rate, bands, true);
                for (int i = 0; i < MusicBands.CANYON_LEVELS; i++)
                    assert bands[i] < .1f : "Ultrasonic ridge at " + rate + " Hz, edge " + i;
            }
        }
    }

    private static void checkTrebleConversion(CanyonSpectrum analyzer) {
        float[] converted = new float[MusicBands.SNAPSHOT_SIZE], reference = converted.clone();
        // At 32 kHz the old cubic converter mirrored a 12 kHz tone to 20 kHz.
        // Match the newest sample phase for both capture rates.
        for (int rate : new int[]{32_000, 48_000}) {
            byte[] wave = new byte[1024];
            for (int i = 0; i < wave.length; i++) {
                double phase = (i + 1 - wave.length) * 2 * Math.PI * 12_000 / rate + .4;
                wave[i] = (byte) (128 + Math.round(96 * Math.sin(phase)));
            }
            analyzer.resetPlaybackLevel();
            analyzer.analyzePlayback(wave, rate, rate == 32_000 ? converted : reference, 750, 0);
        }
        assert converted[60] < .01f : "32 kHz mirrored treble";
        assert Math.abs(converted[49] - reference[49]) < .01f : "32 kHz treble loss";
        // Cubic interpolation put the 16,830 Hz ridge in band 61 instead of 56.
        for (int hz : new int[]{6000, 10000, 12000, 14000, 16000, 16830, 18000, 19000, 20000}) {
            analyzer.analyze(tone(48_000, hz, 1024), 48_000, reference, true);
            analyzer.analyze(tone(44_100, hz, 1024), 44_100, converted, true);
            int band = peak(reference, 0);
            assert peak(converted, 0) == band : "Wrong treble ridge at " + hz;
            assert Math.abs(converted[band] - reference[band]) < .01f : "Treble loss at " + hz;
            for (int edge = 0; edge <= 64; edge++) {
                if (Math.abs(edge - band) <= 2) continue;
                assert converted[edge == 64 ? 127 : edge] < .1f : "False ridge at " + hz + " in band " + edge;
            }
        }
    }

    private static void checkImpulseTiming(CanyonSpectrum analyzer) {
        short[] pcm = new short[1024];
        float[] out = new float[128];
        // The window peaks 255 output samples before the newest sample.
        int center = pcm.length - 1 - Math.round(255 * 44_100 / 48_000f);
        int loudest = -1;
        float level = 0;
        for (int i = center - 25; i <= center + 25; i++) {
            pcm[i] = 30000;
            analyzer.analyze(pcm, 44_100, out, false, 1);
            pcm[i] = 0;
            if (out[10] > level) {
                level = out[10];
                loudest = i;
            }
        }
        assert loudest == center : "44.1 kHz impulse shifted by " + (loudest - center) + " samples";
    }

    private static void checkMicrophonePcm(CanyonSpectrum analyzer) {
        float[] bands = new float[MusicBands.SNAPSHOT_SIZE], expected = bands.clone();
        for (int rate : new int[]{44_100, 48_000, 96_000}) {
            byte[] wave = tone(rate, 6000, rate / 60);
            short[] pcm = new short[wave.length];
            for (int i = 0; i < pcm.length; i++) pcm[i] = (short) (((wave[i] & 255) - 128) << 8);
            analyzer.analyze(wave, rate, expected, true);
            analyzer.analyze(pcm, rate, bands, true, 1);
            assert Arrays.equals(bands, expected) : "PCM16 should match the same playback signal at " + rate;

            // This tone is quieter than one unsigned 8-bit sample step.
            for (int i = 0; i < pcm.length; i++) pcm[i] = (short) ((wave[i] & 255) - 128);
            analyzer.analyze(pcm, rate, bands, true, 1);
            float quiet = bands[36];
            assert quiet > 0 && quiet < expected[36] / 10 && peak(bands, 0) == 36 : "Quiet room levels";
            analyzer.analyze(pcm, rate, bands, true, 2);
            assert bands[36] > quiet : "Microphone response boost";

            Arrays.fill(pcm, (short) 0);
            analyzer.analyze(pcm, rate, bands, true, 2);
            for (float value : bands) assert value == 0 : "Silent microphone";
        }
    }

    private static void checkBetweenCaptures(CanyonSpectrum analyzer) {
        for (int rate : new int[]{44_100, 48_000}) {
            byte[] capture = tone(rate, 187.5, 1024);
            // The note starts after the previous poll and ends before the latest 512-point window.
            Arrays.fill(capture, 0, 320, (byte) 128);
            Arrays.fill(capture, 506, capture.length, (byte) 128);
            float[] lastWindow = new float[MusicBands.SNAPSHOT_SIZE], recovered = lastWindow.clone();
            analyzer.analyze(capture, rate, lastWindow);
            analyzer.analyze(capture, rate, recovered, true);
            for (float value : lastWindow) assert value == 0 : "The original window missed the note";
            assert recovered[3] > .5f : "Missing Canyon beat at " + rate;
            assert recovered[MusicBands.CANYON_LEVELS + 2] > .3f : "Missing add-on beat at " + rate;
        }
    }

    private static void checkRecoveredBandPeaks(CanyonSpectrum analyzer) {
        float[] earlier = new float[MusicBands.SNAPSHOT_SIZE], later = earlier.clone(), recovered = earlier.clone();
        for (int rate : new int[]{44_100, 48_000, 96_000, 192_000}) {
            byte[] capture = tone(rate, 187.5, rate <= 48_000 ? 1024 : 4096);
            byte[] treble = tone(rate, 6000, capture.length);
            int earlierEnd = capture.length - rate / 125;
            System.arraycopy(treble, earlierEnd, capture, earlierEnd, capture.length - earlierEnd);
            analyzer.analyze(Arrays.copyOf(capture, earlierEnd), rate, earlier);
            analyzer.analyze(capture, rate, later);
            analyzer.analyze(capture, rate, recovered, true);
            assert earlier[3] > later[3] && later[36] > earlier[36] : "Each window supplies a peak at " + rate;
            for (int i = 0; i < recovered.length; i++) {
                assert recovered[i] == Math.max(earlier[i], later[i]) : "Recovered band " + i + " at " + rate;
            }
        }
    }

    private static void checkCaptureRates(CanyonSpectrum analyzer) {
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE], alias = signal.clone();
        for (int rate : new int[]{32_000, 44_100, 48_000, 88_200, 96_000, 176_400, 192_000}) {
            int samples = 1024;
            analyzer.analyze(tone(rate, 6000, samples), rate, signal, true);
            assert Math.abs(peak(signal, 0) - 36) <= 1 && signal[36] > 1 : "Missing 6 kHz tone at " + rate;
            for (int size : new int[]{128, 256, 512, 1024}) {
                int interval = CanyonSpectrum.captureIntervalMs(size, rate);
                assert interval >= 1 && interval <= 16;
                if (size * 1000 <= rate) assert interval == 1 : "Sub-ms buffer needs the minimum delay";
                else assert interval * rate < size * 1000 : "Capture gap at " + rate + " Hz, " + size + " samples";
            }
            if (rate < 88_200) continue;
            // Without the low-pass filter, 42 kHz becomes a false 6 kHz tone at 48 kHz.
            analyzer.analyze(tone(rate, 42000, samples), rate, alias, true);
            assert alias[36] < .15f : "Ultrasonic alias at " + rate + ": " + alias[36];
        }
        assert CanyonSpectrum.captureIntervalMs(128, 48_000) == 2;
        assert CanyonSpectrum.captureIntervalMs(512, 48_000) == 9;
        assert CanyonSpectrum.captureIntervalMs(1024, 48_000) == 16;
    }

    private static void checkPlaybackLevel(CanyonSpectrum analyzer) {
        float[] full = new float[MusicBands.SNAPSHOT_SIZE], quiet = full.clone(), boosted = full.clone();
        int canyon = 3, addon = MusicBands.CANYON_LEVELS + 2;
        byte[] normalized = tone(48_000, 187.5, 1024);
        for (int i = 0; i < normalized.length; i++) {
            normalized[i] = (byte) (128 + Math.round(((normalized[i] & 255) - 128) * 126f / 96));
        }
        analyzer.analyze(normalized, 48_000, full, true);
        analyzer.analyzePlayback(normalized, 48_000, quiet, 900, 0);
        assert Arrays.equals(full, quiet) : "Full-scale captures already have the intended response";
        for (int i = 0; i < normalized.length; i++) {
            normalized[i] = (byte) Math.max(128, normalized[i] & 255);
        }
        analyzer.resetPlaybackLevel();
        analyzer.analyze(normalized, 48_000, full, true);
        analyzer.analyzePlayback(normalized, 48_000, quiet, 916, 0);
        assert Arrays.equals(full, quiet) : "An asymmetric full-scale capture needs no extra gain";
        analyzer.resetPlaybackLevel();

        // The same 187.5 Hz signal after a 4x playback attenuation.
        byte[] loud = tone(48_000, 187.5, 1024);
        byte[] soft = loud.clone();
        for (int i = 0; i < soft.length; i++) soft[i] = (byte) (128 + Math.round(((soft[i] & 255) - 128) / 4f));
        analyzer.analyzePlayback(loud, 48_000, full, 1_000, 0);
        analyzer.analyzePlayback(soft, 48_000, quiet, 1_016, 0);
        assert quiet[canyon] < full[canyon] * .8f : "A short dip should still look quieter";
        analyzer.analyzePlayback(soft, 48_000, quiet, 2_500, 0);
        assert Math.abs(quiet[canyon] - full[canyon]) < .02f;
        assert Math.abs(quiet[addon] - full[addon]) < .02f;
        analyzer.analyzePlayback(soft, 48_000, boosted, 2_516, 6);
        assert boosted[canyon] > quiet[canyon] && boosted[addon] > quiet[addon];

        analyzer.analyzePlayback(loud, 48_000, full, 3_000, 0);
        analyzer.resetPlaybackLevel();
        analyzer.analyzePlayback(soft, 48_000, quiet, 3_016, 0);
        assert Math.abs(quiet[canyon] - full[canyon]) < .02f : "New route should recover immediately";
        for (int i = 0; i < soft.length; i++) soft[i] = (byte) (128 + Math.round(((loud[i] & 255) - 128) / 48f));
        analyzer.resetPlaybackLevel();
        analyzer.analyze(soft, 48_000, full, true);
        analyzer.analyzePlayback(soft, 48_000, quiet, 3_032, 0);
        assert Arrays.equals(full, quiet) : "Two-code excursions should stay quiet at the default setting";
        Arrays.fill(soft, (byte) 128);
        analyzer.analyzePlayback(soft, 48_000, boosted, 3_048, 12);
        for (float value : boosted) assert value == 0 : "Boosted silence should stay silent";
    }

    private static void checkPlaybackPcm() {
        CanyonSpectrum visualizer = new CanyonSpectrum(), pcm = new CanyonSpectrum();
        float[] android = new float[MusicBands.SNAPSHOT_SIZE], desktop = android.clone();
        byte[] source = tone(48_000, 187.5, 512);
        short[] samples = new short[source.length];
        long now = 0;
        for (int divisor : new int[]{1, 4, 4, 1, 48, 96}) {
            byte[] wave = source.clone();
            for (int i = 0; i < wave.length; i++) {
                int value = ((source[i] & 255) - 128) / divisor;
                wave[i] = (byte) (value + 128);
                samples[i] = (short) (value << 8);
            }
            now += 16;
            visualizer.analyzePlayback(wave, 48_000, android, now, 0);
            pcm.analyzePlayback(samples, 48_000, desktop, now, 0);
            assert Arrays.equals(android, desktop) : "PCM16 gain or detector mismatch";
        }
    }

    private static byte[] tone(int rate, double hz, int count) {
        byte[] data = new byte[count];
        for (int i = 0; i < count; i++)
            data[i] = (byte) (128 + Math.round(96 * Math.sin(i * 2 * Math.PI * hz / rate)));
        return data;
    }

    private static int peak(float[] bands, int channel) {
        int peak = 0;
        for (int i = 1; i < 64; i++)
            if (bands[channel + i] > bands[channel + peak]) peak = i;
        return peak;
    }
}
