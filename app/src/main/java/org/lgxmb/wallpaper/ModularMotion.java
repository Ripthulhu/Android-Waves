// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** Native patch and group timers run once per original 60 Hz update. */
final class ModularMotion {
    final Layer[] layers = new Layer[5];
    private double ticks;
    long frame;
    private static final float[] CLEAR_ALPHA = {1, .25f, 1, 1, 1, .602778f};
    private static final int[] GATE_INTERVALS = {210, 240, 810};
    private final boolean[] gates = new boolean[3];
    private final java.util.Random random = new java.util.Random(1);
    private final MusicEnvelope musicClear = new MusicEnvelope(), randomClear = new MusicEnvelope();
    private float musicMix, randomMix;
    double tickFraction() { return ticks; }
    float clearAlpha(int variant) {
        float alpha = CLEAR_ALPHA[variant] + musicMix * (.5f - CLEAR_ALPHA[variant]);
        return alpha + randomMix * (1 - alpha);
    }
    private static final int[] INITIAL_GROUPS = {4, 7, 18, 19, 28, 32, 33, 40};

    ModularMotion() {
        for (int i = 0; i < layers.length; i++) layers[i] = new Layer(i);
        for (int id : INITIAL_GROUPS) {
            layers[4].entry[id] = 1;
            layers[4].hold[id] = Float.POSITIVE_INFINITY;
        }
    }

    void advance(float seconds, MusicBands bands) {
        ticks += seconds * 60.0;
        while (ticks >= 1) {
            frame++;
            float beat = bands.input(MusicBands.K, 0) * bands.input(MusicBands.B, 0)
                    * bands.input(MusicBands.H, 0) * bands.input(MusicBands.S, 0);
            musicMix = musicClear.pulse(beat >= .5f, false, 120, 300, 0);
            for (int i = 0; i < gates.length; i++) {
                if (frame % GATE_INTERVALS[i] == 0) gates[i] = random.nextBoolean();
            }
            randomMix = randomClear.pulse(gates[0] && gates[1] && gates[2], false, 60, 300, 0);
            float coverage = 0;
            for (Layer layer : layers) {
                layer.tick(bands);
                if (layer.index < 4) coverage = Math.max(coverage, layer.coverage);
            }
            // The start pattern stays behind the instruments while their groups enter.
            layers[4].opacity = Math.max(layers[4].opacity, 1 - coverage);
            ticks--;
        }
    }

    static final class Layer {
        static final int POOL = 64;
        final int index, detector;
        final float[] entry = new float[128], hold = new float[128], channels = new float[3];
        final int[] barEnds = new int[2*POOL];
        final float[] tips = new float[2*POOL];
        private final int[] patchAge = new int[POOL];
        private final MusicEnvelope[] widths = {new MusicEnvelope(), new MusicEnvelope(), new MusicEnvelope()};
        private final MusicEnvelope alpha = new MusicEnvelope();
        private float alphaHold;
        private int cooldown, routeCursor;
        private boolean gate, groupGate;
        int active;
        float opacity, coverage;

        Layer(int index) {
            this.index = index;
            detector = index % 4;
            opacity = index == 4 ? 1 : 0;
        }

        void tick(MusicBands bands) {
            for (int i = 0; i < channels.length; i++) {
                int band = detector == 3 ? 1+i : 2+i;
                int attack = detector == 3 || (detector == 2 && i == 2) ? 5 : 1;
                channels[i] = widths[i].tick(bands.input(detector,band),attack,detector == 0 ? 25 : 35,
                        MusicEnvelope.BACK);
            }
            float peak = 0;
            for (int i = 0; i < 8; i++) peak = Math.max(peak,bands.input(detector,i));
            if (peak >= .1f) alphaHold = 10;
            float strength;
            if (index == 4) {
                float presence = 0;
                for (int i = 0; i < 4; i++) presence = Math.max(presence, bands.input(i, 0));
                strength = alpha.tick(Math.min(1, presence / .001f), 90, 90, MusicEnvelope.LINEAR);
            } else {
                strength = alpha.tick(alphaHold > 0 ? 1 : peak * 10,
                        detector == 2 ? 5 : 10, detector == 0 ? 200 : 100, MusicEnvelope.LINEAR);
            }
            alphaHold--;
            opacity = index == 4 ? 1-strength : strength*(detector == 0 ? .9f : detector == 1 ? .8f : .5f);

            coverage = 0;
            for (int i = 0; i < entry.length; i++) {
                float target = hold[i] > 0 ? 1 : 0;
                entry[i] += (target-entry[i]) * .015f;
                if (Math.abs(target-entry[i]) < .001f) entry[i] = target;
                if (hold[i] > 0) hold[i] -= .016f;
                coverage = Math.max(coverage, strength * entry[i]);
            }
            for (int i = active-1; i >= 0; i--) {
                if (!updatePatch(i)) {
                    active--;
                    patchAge[i] = patchAge[active];
                    for (int k=0; k<2; k++) {
                        tips[2*i+k] = tips[2*active+k];
                        barEnds[2*i+k] = barEnds[2*active+k];
                    }
                }
            }
            float input = bands.input(detector,1);
            float groupInput = bands.input(detector, detector == 0 ? 0 : 1);
            if (groupInput < .1f) groupGate = false;
            if (groupInput > .5f && !groupGate) {
                groupGate = true;
                admit();
            }
            if (cooldown > 0) cooldown--;
            if (input < .1f) gate = false;
            if (input > .5f && !gate) {
                gate = true;
                if (cooldown == 0) { trigger(); cooldown = 7; }
            }
        }

        void trigger() {
            short[] routes = ModularRoutes.CONNECTIONS[index];
            int size = routes.length / 4;
            for (int i=0; i<size && active < POOL; i++) {
                int base = 4*((routeCursor+i)%size);
                if (entry[routes[base+2]] < .98f || entry[routes[base+3]] < .98f) continue;
                barEnds[2*active] = routes[base];
                barEnds[2*active+1] = routes[base+1];
                tips[2*active] = 0;
                tips[2*active+1] = .01f;
                patchAge[active++] = 0;
                break;
            }
        }

        private void admit() {
            short[] routes = ModularRoutes.CONNECTIONS[index];
            int offset = 4 * routeCursor;
            routeCursor = (routeCursor + 1) % (routes.length / 4);
            for (int i = 2; i < 4; i++) {
                int group = routes[offset + i];
                hold[group] = Math.max(hold[group], 40);
            }
        }

        boolean updatePatch(int slot) {
            int age = ++patchAge[slot];
            boolean fast = detector == 0;
            int growth = fast ? 16 : 21;
            tips[2*slot+1] = Math.min(1, .01f+age*.016f*(fast ? 4 : 3));
            tips[2*slot] = Math.min(1, Math.max(0, age-growth-19)*.016f*3);
            return age < growth+19+21;
        }
    }
}
