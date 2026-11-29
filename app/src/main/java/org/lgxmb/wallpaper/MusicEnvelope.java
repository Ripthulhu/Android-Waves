// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.util.Arrays;

/** Continuous PS3 layer rule. Attack and release are measured in 60 Hz updates. */
final class MusicEnvelope {
    static final int LINEAR = 0, BOTH = 1, FRONT = 2, BACK = 3;
    private float position, direction, sum;
    private float pulseTicks;
    private boolean lastHigh;
    private float[] history;
    private int cursor, count;

    float advance(float target, float ticks, float attack, float release) {
        target = Math.max(0, Math.min(1, target));
        float duration = target >= position || release == 0 ? attack : release;
        if (ticks > 0) {
            float step = duration > 0 ? ticks / duration : 1;
            position += Math.max(-step, Math.min(step, target - position));
        }
        return position * position * (3 - 2 * position);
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
