// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.util.Arrays;

/** Continuous and triggered PS3 layer rules. Durations are measured in 60 Hz updates. */
final class MusicEnvelope {
    static final int LINEAR = 0, BOTH = 1, FRONT = 2, BACK = 3;
    static final int RISING = 1, FALLING = 2, EITHER = 3;
    private static final float THRESHOLD = .95f;
    private static final int RELEASE = 0, ATTACK = 1, HOLD = 2;
    private float position, direction, sum;
    private float previousInput;
    private int stage;
    private float pulseTicks;
    private boolean lastHigh;
    private float[] history;
    private int cursor, count;

    /** Reuse one scratch envelope to sample the next tick without consuming a note. */
    MusicEnvelope copyFrom(MusicEnvelope source) {
        position = source.position;
        direction = source.direction;
        sum = source.sum;
        previousInput = source.previousInput;
        stage = source.stage;
        pulseTicks = source.pulseTicks;
        lastHigh = source.lastHigh;
        cursor = source.cursor;
        count = source.count;
        if (source.history != null) {
            if (history == null) history = new float[source.history.length];
            System.arraycopy(source.history, 0, history, 0, history.length);
        } else if (history != null) Arrays.fill(history, 0);
        return this;
    }

    float value() {
        float t = Math.max(0, Math.min(1, position));
        return t * t * (3 - 2 * t);
    }

    float advance(float target, float ticks, float attack, float release) {
        target = Math.max(0, Math.min(1, target));
        float duration = target >= position || release == 0 ? attack : release;
        if (ticks > 0) {
            float step = duration > 0 ? ticks / duration : 1;
            position += Math.max(-step, Math.min(step, target - position));
        }
        return value();
    }

    float tick(float target, float attack, float release, int interpolation) {
        if (interpolation == LINEAR) return advance(target, 1, attack, release);
        if (history == null) history = new float[10];
        // FRONT filters the leading edge at full input; BACK filters the tail at zero.
        if ((interpolation == FRONT && target < 1) || (interpolation == BACK && target > 0)) {
            Arrays.fill(history, target);
            count = history.length;
            cursor = 0;
            sum = count * target;
        } else {
            sum += target - history[cursor];
            history[cursor] = target;
            cursor = (cursor + 1) % history.length;
            count = Math.min(count + 1, history.length);
            target = sum / count;
        }
        float wanted = Math.signum(target - position);
        direction += Math.max(-.5f, Math.min(.5f, wanted - direction));
        // The native cosine ramp is sampled only at -1, -.5, 0, .5 and 1.
        return advance(target, Math.max(0, direction * wanted), attack, release);
    }

    float trigger(float mapped, boolean risingOnly, float attack, float hold, float release) {
        return trigger(mapped, risingOnly ? RISING : EITHER, attack, hold, release);
    }

    // Recorded rules can specify a filter, but only continuous inputs use its history.
    float trigger(float mapped, boolean risingOnly, float attack, float hold, float release, int interpolation) {
        return trigger(mapped, risingOnly, attack, hold, release);
    }

    float trigger(float mapped, int edge, float attack, float hold, float release, int interpolation) {
        return trigger(mapped, edge, attack, hold, release);
    }

    /** The threshold applies after input mapping. Touching it on either sample is not a crossing. */
    static boolean crossedThreshold(float previous, float mapped, int edge) {
        return (mapped - THRESHOLD) * (previous - THRESHOLD) < 0
                && (edge == EITHER || edge == (mapped > THRESHOLD ? RISING : FALLING));
    }

    float trigger(float mapped, int edge, float attack, float hold, float release) {
        boolean edgeHit = crossedThreshold(previousInput, mapped, edge);
        previousInput = mapped;
        if (stage == RELEASE && edgeHit) stage = ATTACK;
        if (stage == ATTACK) {
            // A renewed hold starts above one. Move back toward full strength at the attack rate.
            float step = attack > 0 ? 1 / attack : 1;
            position = position > 1 ? Math.max(1, position - step) : Math.min(1, position + step);
            if (position == 1) stage = HOLD;
        }
        if (stage == HOLD) {
            // Take the hold step even on a qualifying edge. A fresh attack starts next tick.
            if (hold > 0) {
                position = Math.min(2, position + 1 / hold);
                if (edgeHit) stage = ATTACK;
                else if (position == 2) {
                    position = 1;
                    stage = RELEASE;
                }
            } else {
                // Allseeing consumes a one-shot launch event on its zero-hold H7 rule.
                stage = RELEASE;
            }
        } else if (stage == RELEASE && position > 0) {
            float duration = release > 0 ? release : attack;
            position = Math.max(0, position - (duration > 0 ? 1 / duration : 1));
        }
        return value();
    }

    float pulse(boolean high, boolean risingOnly, float attack, float hold, float release) {
        return pulse(high, risingOnly, attack, hold, release, LINEAR);
    }

    float pulse(boolean high, boolean risingOnly, float attack, float hold, float release, int interpolation) {
        if (high != lastHigh && (high || !risingOnly)) pulseTicks = attack + hold;
        lastHigh = high;
        float result = tick(pulseTicks > 0 ? 1 : 0, attack, release, interpolation);
        pulseTicks = Math.max(0, pulseTicks - 1);
        return result;
    }
}
