// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** Shared phase and audio-rule state, advanced on the visualizer's 60 Hz clock. */
final class FibreMotion {
    static final int VARIANTS = 6, PARAMS = 44;
    private static final int LOCAL_SPEED = 8, X_SPEED = 9, GLOBAL_SPEED = 10, TINT_SPEED = 11;

    static final class Rule {
        final int input, interpolation;
        final float low, high, attack, hold, release;
        final boolean triggered;
        final float[] targets;

        Rule(float[] record) {
            input = (int) record[0];
            low = record[1]; high = record[2];
            attack = record[3]; hold = record[4]; release = record[5];
            interpolation = (int) record[6];
            triggered = record[7] != 0;
            targets = java.util.Arrays.copyOfRange(record, 8, record.length);
        }
    }

    static final class Layer {
        final int count;
        final float[][] base;
        final Rule[] rules;
        Layer(int count, float[][] base, Rule[] rules) {
            this.count = count; this.base = base; this.rules = rules;
        }
    }

    static final class State {
        final float[] values = new float[PARAMS];
        final MusicEnvelope[] envelopes;
        float y, x, tilt, tint;

        State(Layer layer) {
            envelopes = new MusicEnvelope[layer.rules.length];
            for (int i = 0; i < envelopes.length; i++) envelopes[i] = new MusicEnvelope();
        }

        void step(Layer layer, MusicBands bands, int variant) {
            System.arraycopy(layer.base[variant], 0, values, 0, PARAMS);
            for (int i = 0; i < layer.rules.length; i++) {
                Rule rule = layer.rules[i];
                float input = bands.input(rule.input / 8, rule.input % 8);
                float value = Math.max(0, Math.min(1, (input - rule.low) / (rule.high - rule.low)));
                float amount = rule.triggered
                        ? envelopes[i].pulse(value >= .5f, false, rule.attack, rule.hold, rule.release, rule.interpolation)
                        : envelopes[i].tick(value, rule.attack, rule.release, rule.interpolation);
                if (amount == 0) continue;
                for (int j = 0; j < rule.targets.length; j += 2) {
                    int field = (int) rule.targets[j];
                    float target = rule.targets[j + 1];
                    if (field == 37) {
                        if (amount >= .5f) values[field] = target; // Shader program is discrete.
                    } else {
                        values[field] += amount * (target - values[field]);
                    }
                }
            }
            y = phase(y, values[LOCAL_SPEED], 2);
            x = phase(x, values[X_SPEED], 2);
            tilt = phase(tilt, values[GLOBAL_SPEED], 2);
            tint = phase(tint, values[TINT_SPEED], 4);
        }
    }

    Layer[] layers;
    State[] states;
    double fraction;
    int variant;

    void configure(Layer[] data, int selected) {
        if (layers != null) return;
        layers = data;
        select(selected);
    }

    private void select(int selected) {
        variant = selected;
        fraction = 0;
        states = new State[layers.length];
        for (int i = 0; i < layers.length; i++) {
            states[i] = new State(layers[i]);
            System.arraycopy(layers[i].base[variant], 0, states[i].values, 0, PARAMS);
        }
    }

    void advance(float seconds, MusicBands audio, int selected) {
        if (layers == null) return;
        if (selected != variant) select(selected);
        fraction += seconds * 60.0;
        while (fraction >= 1) {
            for (int i = 0; i < layers.length; i++) states[i].step(layers[i], audio, variant);
            fraction -= 1;
        }
    }

    private static float phase(float previous, float speed, float period) {
        float next = previous + .016f * speed;
        if (next >= period) next -= period;
        if (next < 0) next += period;
        return next;
    }
}
