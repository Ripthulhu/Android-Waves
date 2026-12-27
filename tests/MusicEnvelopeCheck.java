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
        checkCrossings();
        checkFibreRelease();
        checkRetriggerAndPreview();
        checkRenewedFibreHold();
        for (int hz : new int[]{30, 60, 120}) {
            MusicEnvelope envelope = new MusicEnvelope();
            float value = 0;
            for (int frame = 0; frame < hz / 2; frame++) value = envelope.advance(1, 60f / hz, 60, 12);
            assert Math.abs(value - .5f) < 2e-6f;
            assert envelope.advance(0, 12, 60, 12) == 0;
        }
    }

    private static void checkCrossings() {
        float below = Math.nextDown(.95f), above = Math.nextUp(.95f);
        for (int edge : new int[]{MusicEnvelope.RISING, MusicEnvelope.FALLING, MusicEnvelope.EITHER}) {
            MusicEnvelope rule = new MusicEnvelope();
            for (float sample : new float[]{below, .95f, above, .95f, below})
                assert rule.trigger(sample, edge, 1, 1, 1) == 0 : "Touching the threshold fired " + edge;
            assert rule.trigger(above, edge, 1, 1, 1) == (edge == MusicEnvelope.FALLING ? 0 : 1);
            // A one-tick attack also enters the hold on the qualifying edge.
            assert rule.trigger(above, edge, 1, 1, 1) == (edge == MusicEnvelope.FALLING ? 0 : 1);
            assert rule.trigger(above, edge, 1, 1, 1) == 0 : "Repeated high";
            assert rule.trigger(below, edge, 1, 1, 1) == (edge == MusicEnvelope.RISING ? 0 : 1);
            assert rule.trigger(below, edge, 1, 1, 1) == (edge == MusicEnvelope.RISING ? 0 : 1);
            assert rule.trigger(below, edge, 1, 1, 1) == 0 : "Repeated low";
        }
        MusicEnvelope alien = new MusicEnvelope();
        assert alien.trigger(.475f / .5f, true, 1, 0, 0) == 0;
        assert alien.trigger(1, true, 1, 0, 0) == 0;
        assert alien.trigger(0, true, 1, 0, 0) == 0;
        assert alien.trigger(1, true, 1, 0, 0) == 1;
        assert alien.trigger(1, true, 1, 0, 0) == 0;
    }

    private static void checkFibreRelease() {
        // B7 maps 0..0.03 onto 0..1. BACK is present in the record but bypassed for triggers.
        MusicEnvelope rule = new MusicEnvelope();
        assert rule.trigger(.020f / .030f, false, 92.107895f, 21.659996f, 29.040007f, MusicEnvelope.BACK) == 0;
        for (int tick = 1; tick <= 150; tick++) {
            float value = rule.trigger(1, false, 92.107895f, 21.659996f, 29.040007f, MusicEnvelope.BACK);
            if (tick == 1) assert Math.abs(value - .000351053f) < 1e-8f;
            if (tick == 46) assert Math.abs(value - .499121606f) < 1e-6f;
            if (tick >= 93 && tick <= 114) assert value == 1 : tick;
            // Guest 114538_509, rule 0x3429b380, first step down from full.
            if (tick == 115) assert Math.abs(value - .996524274f) < 1e-7f : value;
            if (tick >= 144) assert value == 0 : tick;
        }
    }

    private static void checkRetriggerAndPreview() {
        MusicEnvelope rule = new MusicEnvelope(), preview = new MusicEnvelope();
        // A falling edge during hold renews it. Previewing that edge must leave the live rule intact.
        float[] input = {1, 1, 1, 0, 0, 0, 0, 0, 0, 0, 0};
        float[] expected = {.5f, 1, 1, 1, 1, 1, 1, 1, 1, .5f, 0};
        for (int i = 0; i < input.length; i++) {
            float before = rule.value();
            assert preview.copyFrom(rule).trigger(input[i], false, 2, 4, 2, MusicEnvelope.BOTH) == expected[i] : i;
            assert rule.value() == before;
            assert rule.trigger(input[i], false, 2, 4, 2) == expected[i] : i;
        }
        assert rule.trigger(1, MusicEnvelope.FALLING, 1, 0, 0) == 0;
        assert preview.copyFrom(rule).trigger(0, MusicEnvelope.FALLING, 1, 0, 0, MusicEnvelope.BOTH) == 1;
        assert rule.value() == 0;
    }

    private static void checkRenewedFibreHold() {
        MusicEnvelope rule = new MusicEnvelope(), preview = new MusicEnvelope();
        // A falling edge on tick 88 reproduces 0x34356800 on tick 115, with position 1.7848575.
        for (int tick = 1; tick <= 115; tick++) {
            rule.trigger(tick < 88 ? 1 : .038403127f, false, 11.123098f, 21.659996f, 19.440002f);
        }
        for (int tick = 1; tick <= 52; tick++) {
            float predicted = preview.copyFrom(rule).trigger(1, false, 11.123098f, 21.659996f, 19.440002f);
            float actual = rule.trigger(1, false, 11.123098f, 21.659996f, 19.440002f);
            assert actual == predicted;
            if (tick <= 32) assert actual == 1 : tick;
            if (tick == 33) assert actual < 1 : tick;
            if (tick == 37) assert Math.abs(actual - .835571289f) < 1e-6f : actual;
            if (tick == 52) assert actual == 0 : tick;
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
