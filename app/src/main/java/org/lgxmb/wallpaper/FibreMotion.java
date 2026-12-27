// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** Shared phase and audio-rule state, advanced on the visualizer's 60 Hz clock. */
final class FibreMotion {
    static final int VARIANTS = 6, PARAMS = 44;
    private static final int LOCAL_SPEED = 8, X_SPEED = 9, GLOBAL_SPEED = 10, TINT_SPEED = 11;
    private static final int WIDTH = 20, ALPHA = 24, REPEAT = 28;
    private static final int PROGRAM = 37, BEND_RATE = 42;

    static final class Rule {
        final int input, interpolation, program;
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
            int shader = -1;
            for (int j = 0; j < targets.length; j += 2)
                if (targets[j] == PROGRAM) shader = (int) targets[j + 1];
            program = shader;
        }

        float advance(MusicBands bands, MusicEnvelope envelope) {
            float level = bands.input(input / 8, input % 8);
            float value = Math.max(0, Math.min(1, (level - low) / (high - low)));
            return triggered
                    ? envelope.trigger(value, false, attack, hold, release, interpolation)
                    : envelope.tick(value, attack, release, interpolation);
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
        private final float[] preview = new float[PARAMS];
        float[] rendered = values;
        final MusicEnvelope[] envelopes;
        float y, x, tilt, tint;
        private final double[] bendOffset = new double[2];

        State(Layer layer) {
            envelopes = new MusicEnvelope[layer.rules.length];
            for (int i = 0; i < envelopes.length; i++) envelopes[i] = new MusicEnvelope();
        }

        private void evaluate(Layer layer, MusicBands bands, int variant, float[] out, MusicEnvelope scratch) {
            float[] base = layer.base[variant];
            System.arraycopy(base, 0, out, 0, PARAMS);
            for (int i = 0; i < layer.rules.length; i++) {
                Rule rule = layer.rules[i];
                MusicEnvelope envelope = scratch == null ? envelopes[i] : scratch.copyFrom(envelopes[i]);
                float amount = bands == null ? envelope.value() : rule.advance(bands, envelope);
                if (amount == 0) continue;
                // A switch changes the units of the following six parameters. For example,
                // a bend amplitude in pixels cannot be blended into a clip-space cell size.
                boolean switchProgram = rule.program >= 0 && amount >= .5f;
                if (switchProgram) {
                    out[PROGRAM] = rule.program;
                    java.util.Arrays.fill(out, PROGRAM + 1, PARAMS, 0);
                }
                for (int j = 0; j < rule.targets.length; j += 2) {
                    int field = (int) rule.targets[j];
                    float target = rule.targets[j + 1];
                    if (field == PROGRAM) continue;
                    if (field > PROGRAM) {
                        if (rule.program >= 0) {
                            if (switchProgram) out[field] = target;
                            continue;
                        }
                        // Parameter-only bindings belong to the preset's original shader.
                        if (out[PROGRAM] != base[PROGRAM]) continue;
                    }
                    // The strand worker sums independent width and opacity changes from the preset.
                    float origin = field >= WIDTH && field < REPEAT ? base[field] : out[field];
                    out[field] += amount * (target - origin);
                }
            }
            // Overlapping reductions can cross zero. Bound only the completed sum.
            for (int i = WIDTH; i < ALPHA; i++) out[i] = Math.max(0, out[i]);
            for (int i = ALPHA; i < REPEAT; i++) out[i] = Math.max(0, Math.min(1, out[i]));
        }

        void step(Layer layer, MusicBands bands, int variant) {
            evaluate(layer, bands, variant, values, null);
            y = phase(y, values[LOCAL_SPEED], 2);
            x = phase(x, values[X_SPEED], 2);
            tilt = phase(tilt, values[GLOBAL_SPEED], 2);
            tint = phase(tint, values[TINT_SPEED], 4);
            // Music modulates the two bend rates. Apply the difference for this tick only,
            // otherwise even tiny rate changes get multiplied by hours of playback.
            if (values[PROGRAM] == 3) {
                for (int axis = 0; axis < 2; axis++) {
                    int rate = BEND_RATE + axis;
                    bendOffset[axis] += (values[rate] - layer.base[variant][rate]) / 60.0;
                }
            }
        }

        void sample(Layer layer, MusicBands bands, int variant, float part, MusicEnvelope scratch) {
            rendered = values;
            if (part < .0001f) return; // Rounding at a native tick.
            evaluate(layer, bands, variant, preview, scratch);
            // A program change also reinterprets the six fields after it. Switch them together.
            if (preview[PROGRAM] != values[PROGRAM])
                System.arraycopy(values, PROGRAM, preview, PROGRAM, PARAMS - PROGRAM);
            for (int i = 0; i < PARAMS; i++) {
                // The next speed applies over the entire interval, even across a phase wrap.
                if ((i >= LOCAL_SPEED && i <= TINT_SPEED) || i >= BEND_RATE) continue;
                preview[i] = values[i] + part * (preview[i] - values[i]);
            }
            rendered = preview;
        }
    }

    Layer[] layers;
    State[] states;
    private final MusicEnvelope scratch = new MusicEnvelope();
    double fraction;
    int variant;

    void configure(Layer[] data, int selected) {
        if (layers != null) return;
        layers = data;
        variant = selected;
        states = new State[layers.length];
        for (int i = 0; i < layers.length; i++) {
            states[i] = new State(layers[i]);
            System.arraycopy(layers[i].base[variant], 0, states[i].values, 0, PARAMS);
        }
    }

    void advance(double seconds, MusicBands audio, int selected) {
        if (layers == null) return;
        if (selected != variant) {
            // All six variations share the same motion. Reapply the current envelope
            // values to the new colours and opacities without consuming a tick.
            variant = selected;
            for (int i = 0; i < layers.length; i++)
                states[i].evaluate(layers[i], null, variant, states[i].values, null);
        }
        fraction += seconds * 60.0;
        while (fraction >= 1) {
            for (int i = 0; i < layers.length; i++) states[i].step(layers[i], audio, variant);
            fraction -= 1;
        }
        for (int i = 0; i < layers.length; i++)
            states[i].sample(layers[i], audio, variant, (float) fraction, scratch);
    }

    float bendAngle(int layer, int axis, double seconds) {
        State state = states[layer];
        int rate = BEND_RATE + axis;
        double base = layers[layer].base[variant][rate];
        double angle = seconds * base + state.bendOffset[axis]
                + fraction * (state.rendered[rate] - base) / 60.0;
        return (float) (angle % (2 * Math.PI));
    }

    private static float phase(float previous, float speed, float period) {
        float next = previous + .016f * speed;
        if (next >= period) next -= period;
        if (next < 0) next += period;
        return next;
    }
}
