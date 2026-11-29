// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

public final class MusicEnvelopeCheck {
    public static void main(String[] args) {
        // Samples at these update numbers came from the original rule objects in RPCS3.
        int[] frames = {1, 2, 5, 10, 15, 30};
        checkRelease(MusicEnvelope.LINEAR, 30, frames,
                new float[]{.9967407f, .98725927f, .92592585f, .74074036f, .4999994f, 0});
        checkRelease(MusicEnvelope.BOTH, 85, frames,
                new float[]{.99989665f, .99907672f, .99188846f, .96531808f, .92262733f, .7222569f});
        // Captured live audio_freq6_k -> behave:speed has a one-tick attack.
        MusicEnvelope speed = new MusicEnvelope();
        assert Math.abs(speed.tick(.067177415f, 1, 0, MusicEnvelope.LINEAR) - .012932098f) < 1e-6f;
        // Ten consecutive inputs to the original audio_freq6_s rule, including one sharp note.
        MusicEnvelope treble = new MusicEnvelope();
        float output = 0;
        for (float input : new float[]{.000716212f, .000689058f, .000457115f, .023078909f, .22809197f,
                .013174138f, .011785199f, .007008429f, .006280739f, .015158531f}) {
            output = treble.tick(input, 10, 0, MusicEnvelope.BOTH);
        }
        assert Math.abs(output - .0027596212f) < 1e-7f : output;
        MusicEnvelope rising = new MusicEnvelope(), edges = new MusicEnvelope();
        for (MusicEnvelope rule : new MusicEnvelope[]{rising, edges}) {
            assert rule.pulse(true, rule == rising, 2, 1, 2) == .5f;
            assert rule.pulse(true, rule == rising, 2, 1, 2) == 1;
            assert rule.pulse(true, rule == rising, 2, 1, 2) == 1;
            assert rule.pulse(true, rule == rising, 2, 1, 2) == .5f;
        }
        assert rising.pulse(false, true, 2, 1, 2) == 0;
        assert edges.pulse(false, false, 2, 1, 2) == 1;
        for (int hz : new int[]{30, 60, 120}) {
            MusicEnvelope envelope = new MusicEnvelope();
            float value = 0;
            for (int frame = 0; frame < hz / 2; frame++) value = envelope.advance(1, 60f / hz, 60, 12);
            assert Math.abs(value - .5f) < 2e-6f;
            assert envelope.advance(0, 12, 60, 12) == 0;
        }
    }

    private static void checkRelease(int mode, int attack, int[] samples, float[] expected) {
        MusicEnvelope rule = new MusicEnvelope();
        for (int i = 0; i < 110; i++) rule.tick(1, attack, 0, mode);
        for (int tick = 1, i = 0; tick <= samples[samples.length - 1]; tick++) {
            float value = rule.tick(0, attack, 0, mode);
            if (tick == samples[i]) {
                assert Math.abs(value - expected[i]) < 2e-6f : "mode " + mode + ", tick " + tick + ": " + value;
                i++;
            }
        }
    }
}
