// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import static org.lgxmb.wallpaper.OdysseyData.*;

/** The PS3 advances emitters at 60 Hz. A strip keeps the properties it had when it spawned. */
final class OdysseyMotion {
    static final int SLOTS = 512, TICK_MASK = 65535, PULSE_CAPACITY = 3072;
    private static final double TICK_EPSILON = .0001;
    final EmitterState[] emitters = new EmitterState[EMITTERS.length];
    // Three RGBA texels per birth. Each surface uploads only the events added since its last draw.
    static final int STRIDE = 12;
    final FloatBuffer events = ByteBuffer.allocateDirect(EMITTERS.length * SLOTS * STRIDE * Float.BYTES)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
    private final float[] lastInputs = new float[32], currentInputs = new float[32], inputs = new float[32];
    private final MusicEnvelope bloom = new MusicEnvelope(), softBloom = new MusicEnvelope(), dim = new MusicEnvelope();
    private final MusicEnvelope scratch = new MusicEnvelope();
    private final float[] glare = new float[3], previewGlare = new float[3];
    float part;
    int tick, variant;
    double fraction;

    static final class EmitterState {
        final MusicEnvelope[] envelopes;
        final float[] values = new float[FREQ_Z + 1];
        private final float[] preview = new float[values.length];
        float[] rendered = values;
        final int maxColumns;
        int serial, count, randomCounter, pulseStrips;
        float countdown, phase;
        double distance, wavePhase;

        EmitterState(Emitter emitter) {
            Rule[] rules = RULES[emitter.rules()];
            int columns = GRIDS[emitter.grid()].columns();
            envelopes = new MusicEnvelope[rules.length];
            for (int i = 0; i < rules.length; i++) {
                envelopes[i] = new MusicEnvelope();
                if (rules[i].target() == COLUMNS) columns = Math.max(columns, (int) rules[i].value());
            }
            maxColumns = columns;
        }

        float renderPhase(Emitter emitter, double fraction) {
            // The layer clock finishes on the last clone. Each clone is earlier by its
            // own offset, with the old rate at this tick and the new rate at the next.
            int after = emitter.clones() - emitter.cloneIndex() - 1;
            double offset = fraction * (emitter.cloneIndex() + 1) * rendered[RATE]
                    - (1 - fraction) * after * values[RATE];
            return (float) (wavePhase + offset * .0166);
        }

        float nextRotation(float[] parameters) {
            return (phase + .016f * parameters[ROT_SPEED]) % (float) (2 * Math.PI);
        }

        double travel(double fraction) {
            return fraction * .0166 * Math.max(0, rendered[SCROLL]);
        }

        float renderDistance(double fraction) {
            return (float) ((distance + travel(fraction)) % 16);
        }

        // The native ring can overwrite part of the oldest batch.
        int skippedStrips() { return Math.max(0, pulseStrips - PULSE_CAPACITY); }
    }

    OdysseyMotion() {
        for (int i = 0; i < emitters.length; i++) emitters[i] = new EmitterState(EMITTERS[i]);
    }

    void setVariant(int index) { variant = index; }

    float glareLevel(float base) {
        float level = glareLevel(base, glare);
        return part == 0 ? level : level + part * (glareLevel(base, previewGlare) - level);
    }

    private static float glareLevel(float base, float[] amounts) {
        float level = base + amounts[0] * (5 - base);
        level += amounts[1] * (.75f - level);
        return level * (1 - amounts[2]);
    }

    private void evaluateGlare(float[] levels, float[] out, boolean preview) {
        float kick = levels[MusicBands.K * 8 + 5];
        out[0] = (preview ? scratch.copyFrom(bloom) : bloom)
                .tick(Math.min(1, kick / .8f), 60, 120, MusicEnvelope.BOTH);
        out[1] = (preview ? scratch.copyFrom(softBloom) : softBloom)
                .tick(variant == 2 ? Math.min(1, kick / .7f) : 0, 60, 120, MusicEnvelope.BOTH);
        float dimInput = variant == 4 ? levels[MusicBands.K * 8 + 4] : 0;
        out[2] = (preview ? scratch.copyFrom(dim) : dim).trigger(dimInput, true, 10, 30, 120);
    }

    private static float lfo(int tick) {
        return .5f - .5f * (float) Math.cos((tick % 480) * (2 * Math.PI / 480));
    }

    void advance(double seconds, MusicBands bands) {
        if (!(seconds > 0)) return;
        for (int i = 0; i < inputs.length; i++) currentInputs[i] = bands.input(i / 8, i % 8);
        if (tick == 0 && fraction == 0) System.arraycopy(currentInputs, 0, lastInputs, 0, inputs.length);
        double step = Math.min(seconds, .25f) * 60.0;
        double end = fraction + step;
        int crossed = (int) (end + 1e-7);
        for (int i = 1; i <= crossed; i++) {
            // WaveScene already accumulates peaks up to each tick. Preserve exact
            // boundary values so rounding can't create or suppress a strict crossing.
            if (end - i < TICK_EPSILON) {
                System.arraycopy(currentInputs, 0, inputs, 0, inputs.length);
            } else {
                float weight = (float) ((i - fraction) / step);
                for (int j = 0; j < inputs.length; j++)
                    inputs[j] = lastInputs[j] + weight * (currentInputs[j] - lastInputs[j]);
            }
            tick++;
            evaluateGlare(inputs, glare, false);
            float lfo = lfo(tick);
            for (int layer = 0; layer < emitters.length; layer++) updateEmitter(layer, lfo);
        }
        fraction = Math.max(0, end - crossed);
        System.arraycopy(currentInputs, 0, lastInputs, 0, inputs.length);
        part = fraction < TICK_EPSILON ? 0 : (float) fraction;
        if (part == 0) {
            for (EmitterState state : emitters) state.rendered = state.values;
            return;
        }
        // Only continuous shader inputs interpolate. Births, palette, timing and RNG
        // remain on the 60 Hz clock, even when several surfaces draw between ticks.
        evaluateGlare(currentInputs, previewGlare, true);
        float nextLfo = lfo(tick + 1);
        for (int layer = 0; layer < emitters.length; layer++) {
            EmitterState state = emitters[layer];
            float[] next = state.preview;
            evaluate(layer, nextLfo, currentInputs, next, true);
            next[EXIT_ALPHA] = state.values[EXIT_ALPHA] + part * (next[EXIT_ALPHA] - state.values[EXIT_ALPHA]);
            for (int i = FADE; i <= FREQ_Z; i++) {
                if (i == RATE && EMITTERS[layer].shader() == 1) continue; // Integrated in renderPhase.
                next[i] = state.values[i] + part * (next[i] - state.values[i]);
            }
            state.rendered = next;
        }
    }

    private void evaluate(int layer, float lfo, float[] levels, float[] value, boolean preview) {
        Emitter emitter = EMITTERS[layer];
        EmitterState state = emitters[layer];
        System.arraycopy(DEFAULTS[emitter.defaults()], 0, value, 0, value.length);
        Rule[] rules = RULES[emitter.rules()];
        for (int i = 0; i < rules.length; i++) {
            Rule rule = rules[i];
            float source = rule.source() == -1 ? lfo : levels[rule.source()];
            float target = Math.max(0, Math.min(1, (source - rule.low()) / (rule.high() - rule.low())));
            MusicEnvelope envelope = state.envelopes[i];
            if (preview) envelope = scratch.copyFrom(envelope);
            float weight = rule.triggerHold() < 0
                    ? envelope.tick(target, rule.attack(), rule.release(), rule.interpolation())
                    : envelope.trigger(rule.valueMin() + (1 - rule.valueMin()) * target, true,
                            rule.attack(), rule.triggerHold(), rule.release());
            value[rule.target()] += weight * (rule.value() - value[rule.target()]);
        }
    }

    private void updateEmitter(int layer, float lfo) {
        Emitter emitter = EMITTERS[layer];
        EmitterState state = emitters[layer];
        float[] value = state.values;
        evaluate(layer, lfo, inputs, value, false);
        if (emitter.shader() == 1) {
            // The native layer shares one shader clock. Begin advances it for every clone.
            state.wavePhase = (state.wavePhase + emitter.clones() * .0166 * value[RATE]) % (2 * Math.PI);
        }
        float birthDistance = (float) state.distance;
        double step = .0166 * Math.max(0, value[SCROLL]);
        state.distance = (state.distance + step) % 16;
        float previousPhase = state.phase;
        state.phase = state.nextRotation(value);
        state.countdown -= .016f;
        boolean pulse = emitter.kind() == PULSE, ribbon = emitter.kind() == RIBBON;
        boolean spawn = ribbon || state.countdown <= 0;
        int columns = (int) value[COLUMNS];
        Grid grid = GRIDS[emitter.grid()];
        int stripsPerColumn = pulse ? grid.rows() * grid.mini() : 0;
        // Even a column parked by its probability test consumes native strip slots.
        if (pulse && spawn) state.pulseStrips += columns * stripsPerColumn;
        while (state.count > 0) {
            int oldest = (state.serial - state.count) & (SLOTS - 1);
            int start = (layer * SLOTS + oldest) * STRIDE;
            int batch = pulse ? (int) events.get(start + 9) * stripsPerColumn : 0;
            boolean overwritten = spawn && (state.count == SLOTS || state.pulseStrips - batch >= PULSE_CAPACITY);
            float length = ribbon ? 0 : events.get(start + 3);
            double age = (16 + state.distance - events.get(start + 8)) % 16;
            if (!overwritten && age <= emitter.depth() + length) break;
            state.pulseStrips -= batch;
            state.count--;
        }
        if (!spawn) return;
        state.countdown = value[PERIOD];
        int slot = state.serial & (SLOTS - 1);
        int offset = (layer * SLOTS + slot) * STRIDE;
        events.put(offset, (tick & TICK_MASK) + variant * (TICK_MASK + 1));
        events.put(offset + 1, value[ALPHA]);
        // A pulse consumes a different number of random draws when music changes its column count.
        events.put(offset + 2, pulse ? state.randomCounter & 0xffff : state.phase);
        // Each ribbon birth is a complete quad. Only its rear angle comes from the previous tick.
        events.put(offset + 3, ribbon ? previousPhase : Math.max(0, value[LENGTH]));
        events.put(offset + 4, Math.max(0, value[WIDTH]));
        events.put(offset + 5, value[SPREAD]);
        events.put(offset + 6, ribbon ? (float) step : value[CHANCE]);
        events.put(offset + 7, pulse ? state.randomCounter >>> 16 : value[ANGLE_SPREAD]);
        events.put(offset + 8, birthDistance);
        events.put(offset + 9, columns);
        events.put(offset + 10, value[GAP]);
        events.put(offset + 11, value[TAPER]);
        if (pulse) state.randomCounter += 1 + grid.rows() * (1 + columns);
        state.serial++;
        state.count++;
    }
}
