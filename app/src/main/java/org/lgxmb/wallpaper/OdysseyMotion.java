// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import static org.lgxmb.wallpaper.OdysseyData.*;

/** The PS3 advances emitters at 60 Hz. A strip keeps the properties it had when it spawned. */
final class OdysseyMotion {
    static final int SLOTS = 512, TICK_MASK = 65535;
    final EmitterState[] emitters = new EmitterState[EMITTERS.length];
    // Three RGBA texels per birth. Each surface uploads only the events added since its last draw.
    static final int STRIDE = 12;
    final FloatBuffer events = ByteBuffer.allocateDirect(EMITTERS.length * SLOTS * STRIDE * Float.BYTES)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
    private final float[] lastInputs = new float[32], currentInputs = new float[32], inputs = new float[32];
    private final MusicEnvelope bloom = new MusicEnvelope(), softBloom = new MusicEnvelope(), dim = new MusicEnvelope();
    private float bloomAmount, softAmount, dimAmount;
    int tick, variant;
    double fraction;

    static final class EmitterState {
        final MusicEnvelope[] envelopes;
        final float[] values = new float[FREQ_Z + 1];
        final int maxColumns;
        int serial, count, randomCounter;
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
    }

    OdysseyMotion() {
        for (int i = 0; i < emitters.length; i++) emitters[i] = new EmitterState(EMITTERS[i]);
    }

    void setVariant(int index) { variant = index; }

    float glareLevel(float base) {
        float level = base + bloomAmount * (5 - base);
        level += softAmount * (.75f - level);
        return level * (1 - dimAmount);
    }

    void advance(float seconds, MusicBands bands) {
        if (!(seconds > 0)) return;
        for (int i = 0; i < inputs.length; i++) currentInputs[i] = bands.input(i / 8, i % 8);
        if (tick == 0 && fraction == 0) System.arraycopy(currentInputs, 0, lastInputs, 0, inputs.length);
        double step = Math.min(seconds, .25f) * 60.0;
        double end = fraction + step;
        int crossed = (int) (end + 1e-7);
        for (int i = 1; i <= crossed; i++) {
            float weight = (float) Math.min(1, (i - fraction) / step);
            for (int j = 0; j < inputs.length; j++) {
                inputs[j] = lastInputs[j] + weight * (currentInputs[j] - lastInputs[j]);
            }
            tick++;
            float kick = inputs[MusicBands.K * 8 + 5];
            bloomAmount = bloom.tick(Math.min(1, kick / .8f), 60, 120, MusicEnvelope.BOTH);
            softAmount = softBloom.tick(variant == 2 ? Math.min(1, kick / .7f) : 0, 60, 120, MusicEnvelope.BOTH);
            boolean high = variant == 4 && inputs[MusicBands.K * 8 + 4] >= .5f;
            dimAmount = dim.pulse(high, true, 10, 30, 120);
            float lfo = .5f - .5f * (float) Math.cos((tick % 480) * (2 * Math.PI / 480));
            for (int layer = 0; layer < emitters.length; layer++) updateEmitter(layer, lfo);
        }
        fraction = Math.max(0, end - crossed);
        System.arraycopy(currentInputs, 0, lastInputs, 0, inputs.length);
    }

    private void updateEmitter(int layer, float lfo) {
        Emitter emitter = EMITTERS[layer];
        EmitterState state = emitters[layer];
        float[] value = state.values;
        System.arraycopy(DEFAULTS[emitter.defaults()], 0, value, 0, value.length);
        Rule[] rules = RULES[emitter.rules()];
        for (int i = 0; i < rules.length; i++) {
            Rule rule = rules[i];
            float source = rule.source() == -1 ? lfo : inputs[rule.source()];
            float target = Math.max(0, Math.min(1, (source - rule.low()) / (rule.high() - rule.low())));
            MusicEnvelope envelope = state.envelopes[i];
            float weight = rule.triggerHold() < 0
                    ? envelope.tick(target, rule.attack(), rule.release(), rule.interpolation())
                    : envelope.pulse(target >= .5f, true, rule.attack(), rule.triggerHold(), rule.release(), rule.interpolation());
            value[rule.target()] += weight * (rule.value() - value[rule.target()]);
        }
        if (emitter.shader() == 1) {
            // The native layer shares one shader clock. Begin advances it for every clone.
            state.wavePhase = (state.wavePhase + emitter.clones() * .0166 * value[RATE]) % (2 * Math.PI);
        }
        float birthDistance = (float) state.distance;
        state.distance = (state.distance + .0166 * Math.max(0, value[SCROLL])) % 16;
        // At the nearest plane the final long ray or pulse can still have one end in view.
        while (state.count > 0) {
            int oldest = (state.serial - state.count) & (SLOTS - 1);
            int start = (layer * SLOTS + oldest) * STRIDE;
            float length = emitter.kind() == RIBBON ? 0 : events.get(start + 3);
            if ((16 + state.distance - events.get(start + 8)) % 16 <= emitter.depth() + length) break;
            state.count--;
        }
        state.phase = (state.phase + .016f * value[ROT_SPEED]) % (float) (2 * Math.PI);
        state.countdown -= .016f;
        if (emitter.kind() != RIBBON && state.countdown > 0) return;
        state.countdown = value[PERIOD];
        int slot = state.serial & (SLOTS - 1);
        int offset = (layer * SLOTS + slot) * STRIDE;
        events.put(offset, (tick & TICK_MASK) + variant * (TICK_MASK + 1));
        events.put(offset + 1, value[ALPHA]);
        boolean pulse = emitter.kind() == PULSE;
        int columns = (int) value[COLUMNS];
        // A pulse consumes a different number of random draws when music changes its column count.
        events.put(offset + 2, pulse ? state.randomCounter & 0xffff : state.phase);
        events.put(offset + 3, Math.max(0, value[LENGTH]));
        events.put(offset + 4, Math.max(0, value[WIDTH]));
        events.put(offset + 5, value[SPREAD]);
        events.put(offset + 6, value[CHANCE]);
        events.put(offset + 7, pulse ? state.randomCounter >>> 16 : value[ANGLE_SPREAD]);
        events.put(offset + 8, birthDistance);
        events.put(offset + 9, columns);
        events.put(offset + 10, value[GAP]);
        events.put(offset + 11, value[TAPER]);
        if (pulse) state.randomCounter += 1 + GRIDS[emitter.grid()].rows() * (1 + columns);
        state.serial++;
        state.count = Math.min(SLOTS, state.count + 1);
    }
}
