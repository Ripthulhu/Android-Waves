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
        checkPlayback(analyzer, out);
    }

    private static void checkPlayback(CanyonSpectrum analyzer, float[] out) {
        short[] recent = new short[CanyonSpectrum.WINDOW_SIZE];
        byte[] wave = new byte[recent.length];
        short[] stereo = new short[2 * (recent.length + 9)];
        Arrays.fill(stereo, 0, 18, Short.MIN_VALUE);
        // A quiet tone on one channel with silence on the other should still drive the same FFT band.
        for (int i = 0; i < recent.length; i++) {
            stereo[18 + 2 * i] = (short) Math.round(2500 * Math.sin(i * Math.PI / 4));
        }
        CanyonSpectrum.playbackWaveform(stereo, stereo.length, recent, wave);
        analyzer.analyze(wave, 48000, out);
        assert peak(out, 0) == 36 && out[36] > 1.5f;
        short retained = recent[1];
        CanyonSpectrum.playbackWaveform(new short[]{-2000, -2000}, 2, recent, wave);
        assert recent[0] == retained && recent[recent.length - 1] == -2000;
        assert (wave[wave.length - 1] & 255) == 1;
        CanyonSpectrum.playbackWaveform(new short[stereo.length], stereo.length, recent, wave);
        analyzer.analyze(wave, 48000, out);
        for (float value : out) assert value == 0;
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
