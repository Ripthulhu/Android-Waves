// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** Native patch and group timers run once per original 60 Hz update. */
final class ModularMotion {
    final Layer[] layers = new Layer[5];
    private final Pose[] projected = new Pose[layers.length];
    private final MusicEnvelope scratch = new MusicEnvelope();
    float fraction;
    private double ticks;
    long frame;
    private static final float[] CLEAR_ALPHA = {1, .25f, 1, 1, 1, .602778f};
    // WaveScene advances at most 100 ms per draw. Keep the five preceding
    // poses so each surface can catch up without re-running the music.
    static final int MAX_TICKS = 6;
    private final Pose[][] recent = new Pose[MAX_TICKS-1][layers.length];
    private final float[][] clears = new float[MAX_TICKS-1][CLEAR_ALPHA.length];
    private static final int[] GATE_INTERVALS = {210, 240, 810};
    private final boolean[] gates = new boolean[GATE_INTERVALS.length];
    private final java.util.Random random = new java.util.Random(1);
    private final java.util.Random triggers = new java.util.Random(1);
    private boolean idleGate, kickGate, otherGate;
    private final MusicEnvelope musicClear = new MusicEnvelope(), randomClear = new MusicEnvelope();
    private float musicMix, randomMix;
    double tickFraction() { return ticks; }
    float clearAlpha(int variant) {
        float alpha = CLEAR_ALPHA[variant] + musicMix * (.5f - CLEAR_ALPHA[variant]);
        return alpha + randomMix * (1 - alpha);
    }
    // Settled ages in admission order in the start layer. The ninth group is
    // still sliding in at the captured position, with its entire hold ahead.
    private static final int[] START_AGES = {2195, 1895, 1535, 1295, 755, 635, 455, 275};

    ModularMotion() {
        for (int i = 0; i < layers.length; i++) {
            layers[i] = new Layer(i);
            projected[i] = new Pose();
            for (Pose[] poses : recent) poses[i] = new Pose();
        }
        Layer start = layers[4];
        for (int age : START_AGES) {
            int id = start.admit();
            start.entry[id] = 1;
            start.settle(id);
            // A single age * step would delay the first three exits by a tick.
            for (int tick = 0; tick < age; tick++) start.hold[id] -= .016f;
        }
        start.entry[start.admit()] = .866f;
    }

    void advance(double seconds, MusicBands bands) {
        ticks += seconds * 60.0;
        while (ticks >= 1-1e-6) {
            int slot = (int)(frame % recent.length);
            for (int i = 0; i < layers.length; i++) recent[slot][i].copyFrom(layers[i]);
            for (int i = 0; i < CLEAR_ALPHA.length; i++) clears[slot][i] = clearAlpha(i);
            frame++;
            float beat = bands.input(MusicBands.K, 1) * bands.input(MusicBands.B, 1)
                    * bands.input(MusicBands.H, 1) * bands.input(MusicBands.S, 1);
            musicMix = musicClear.trigger(Math.min(1, 2*beat), false, 120, 300, 0);
            for (int i = 0; i < gates.length; i++) {
                if (frame % GATE_INTERVALS[i] == 0) gates[i] = random.nextBoolean();
            }
            randomMix = randomClear.pulse(gates[0] && gates[1] && gates[2], false, 60, 300, 0);
            // Random inputs 2, 3 and 5 gate group and patch triggers. Keep
            // their sequence independent of the existing clear-alpha gates.
            if (frame % 60 == 0) idleGate = triggers.nextBoolean();
            if (frame % 90 == 0) kickGate = triggers.nextBoolean();
            if (frame % 150 == 0) otherGate = triggers.nextBoolean();
            float coverage = 0;
            for (Layer layer : layers) {
                layer.tick(bands, idleGate, layer.detector == MusicBands.K ? kickGate : otherGate);
                if (layer.index < 4) coverage = Math.max(coverage, layer.coverage);
            }
            // The start pattern stays behind the instruments while their groups enter.
            layers[4].opacity = Math.max(layers[4].opacity, 1 - coverage);
            ticks--;
            if (ticks < 1e-6) ticks = 0; // Discard float roundoff at nominal tick boundaries.
        }
        fraction = ticks > .0001 ? (float)ticks : 0;
        if (fraction == 0) return;
        float coverage = 0;
        for (int i = 0; i < layers.length; i++) {
            layers[i].sample(bands,projected[i],fraction,scratch);
            if (i < 4) coverage = Math.max(coverage,projected[i].coverage);
        }
        projected[4].opacity = Math.max(projected[4].opacity,1-coverage);
    }

    Pose[] display() { return fraction == 0 ? layers : projected; }
    Pose display(int index) { return display()[index]; }

    Pose[] paint(long tick) {
        return tick == frame ? layers : recent[(int)(tick % recent.length)];
    }

    float clearAlpha(int variant, long tick) {
        return tick == frame ? clearAlpha(variant) : clears[(int)(tick % recent.length)][variant];
    }

    static class Pose {
        static final int POOL = 64;
        // Two bar indices followed by their independent patch activations.
        // These persist through the release even after a cable slot is freed.
        final float[] contacts = new float[4*POOL];
        int contactCount;
        final float[] entry = new float[128], channels = new float[3], tips = new float[2*POOL];
        final int[] barEnds = new int[2*POOL];
        int active;
        float opacity, coverage;

        private void copyFrom(Pose source) {
            opacity = source.opacity;
            coverage = source.coverage;
            active = source.active;
            contactCount = source.contactCount;
            System.arraycopy(source.entry, 0, entry, 0, entry.length);
            System.arraycopy(source.channels, 0, channels, 0, channels.length);
            System.arraycopy(source.barEnds, 0, barEnds, 0, 2*active);
            System.arraycopy(source.tips, 0, tips, 0, 2*active);
            System.arraycopy(source.contacts, 0, contacts, 0, 4*contactCount);
        }
    }

    static final class Layer extends Pose {
        // A 0.30 second hold and a 3.0/s retraction with the source's 0.016 step.
        private static final int HOLD = 19, RETRACT = 21;
        final int index, detector, growth;
        final float[] hold = new float[128];
        private final boolean[] entering = new boolean[128];
        private final int[] eligible;
        private final int[] patchAge = new int[POOL];
        private final MusicEnvelope[] widths = {new MusicEnvelope(), new MusicEnvelope(), new MusicEnvelope()};
        private final MusicEnvelope alpha = new MusicEnvelope();
        private float alphaHold;
        private final MusicEnvelope patchTrigger = new MusicEnvelope();
        private int cooldown, routeCursor, groupSeed;
        private boolean gate, groupGate;

        Layer(int index) {
            this.index = index;
            detector = index % 4;
            eligible = new int[ModularRoutes.GROUPS[index].length];
            growth = detector == MusicBands.K ? 16 : 21;
            opacity = index == 4 ? 1 : 0;
        }

        // The display pose samples the same envelopes without consuming a gate, patch or timer.
        private void sample(MusicBands bands, Pose pose, float phase, MusicEnvelope scratch) {
            boolean commit = pose == this;
            // The start pattern has its own transition input and no width rules.
            if (index != 4) for (int i = 0; i < channels.length; i++) {
                int band = detector == 3 ? 1+i : 2+i;
                int attack = detector == 3 || (detector == 2 && i == 2) ? 5 : 1;
                MusicEnvelope width = commit ? widths[i] : scratch.copyFrom(widths[i]);
                float next = width.tick(bands.input(detector,band),attack,detector == 0 ? 25 : 35,
                        MusicEnvelope.BACK);
                pose.channels[i] = commit ? next : channels[i] + phase*(next-channels[i]);
            }
            float peak = 0;
            for (int i = 0; i < 8; i++) peak = Math.max(peak,bands.input(detector,i));
            if (commit && peak >= .1f) alphaHold = 10;
            MusicEnvelope level = commit ? alpha : scratch.copyFrom(alpha);
            float strength;
            if (index == 4) {
                float presence = 0;
                for (int i = 0; i < 4; i++) presence = Math.max(presence, bands.input(i, 0));
                strength = level.tick(Math.min(1, presence / .001f), 90, 90, MusicEnvelope.LINEAR);
            } else {
                strength = level.tick(alphaHold > 0 ? 1 : peak * 10,
                        detector == 2 ? 5 : 10, detector == 0 ? 200 : 100, MusicEnvelope.LINEAR);
            }
            if (commit) alphaHold--;
            else strength = alpha.value() + phase*(strength-alpha.value());
            pose.opacity = index == 4 ? 1-strength : strength*(detector == 0 ? .9f : detector == 1 ? .8f : .5f);

            pose.coverage = 0;
            for (int i = 0; i < entry.length; i++) {
                float target = entering[i] || hold[i] > 0 ? 1 : 0;
                float next = entry[i] + (target-entry[i]) * .015f;
                if (Math.abs(target-next) < .001f) next = target;
                pose.entry[i] = commit ? next : entry[i] + phase*(next-entry[i]);
                if (commit && next == 1) {
                    if (entering[i]) settle(i);
                    else {
                        hold[i] -= .016f;
                        if (hold[i] < 1e-6f) hold[i] = 0;
                    }
                }
                pose.coverage = Math.max(pose.coverage, strength * pose.entry[i]);
            }
            sampleContacts(pose, phase);
            if (!commit) {
                pose.active = active;
                System.arraycopy(barEnds, 0, pose.barEnds, 0, 2*active);
                for (int i = 0; i < active; i++) sampleTips(pose.tips,i,patchAge[i]+phase);
            }
        }

        void tick(MusicBands bands, boolean idleGate, boolean patchGate) {
            sample(bands,this,1,null);
            for (int i = active-1; i >= 0; i--) {
                if (!sampleTips(tips,i,++patchAge[i])) {
                    active--;
                    patchAge[i] = patchAge[active];
                    for (int k=0; k<2; k++) {
                        tips[2*i+k] = tips[2*active+k];
                        barEnds[2*i+k] = barEnds[2*active+k];
                    }
                }
            }
            float input = bands.input(detector,1);
            // Group admission uses a continuous input, separate from the
            // either-edge patch trigger below.
            float groupInput = index == 4 ? (idleGate ? 1 : 0)
                    : detector == MusicBands.K ? bands.input(detector, 0) : input;
            if (groupInput < .1f) groupGate = false;
            if (groupInput > .5f && !groupGate) {
                groupGate = true;
                admit();
            }
            if (cooldown > 0) cooldown--;
            // Both K1 rules map 0..0.5 to 0..1. B1, H1 and S1 use the full range.
            float mapped = detector == MusicBands.K ? Math.min(1, 2*input) : input;
            boolean high = patchTrigger.trigger(patchGate ? mapped : 0, false,
                    detector == MusicBands.S ? 1 : 10, 50, 0) >= 1;
            if (high && !gate && cooldown == 0) {
                trigger();
                cooldown = 7; // 0.1 seconds, decremented by 0.016 per tick.
            }
            gate = high;
        }

        void trigger() {
            short[] routes = ModularRoutes.CONNECTIONS[index];
            int size = routes.length / 4;
            for (int i=0; i<size && active < POOL; i++) {
                int base = 4*((routeCursor+i)%size);
                int from = routes[base+2], to = routes[base+3];
                if (entry[from] < 1 || entry[to] < 1 || hold[from] <= 0 || hold[to] <= 0) continue;
                int a = routes[base], b = routes[base+1];
                if (patchSlot(a,b) >= 0) continue;
                // Keep both anchors at home through the tick freeing this slot.
                float lifetime = (growth + HOLD + RETRACT) * .016f;
                hold[from] = Math.max(hold[from], lifetime);
                hold[to] = Math.max(hold[to], lifetime);
                routeCursor = (base / 4 + 1) % size;
                int c = 0;
                while (c < contactCount && (contacts[4*c] != a || contacts[4*c+1] != b)) c++;
                if (c == contactCount) {
                    contactCount++;
                    contacts[4*c] = a;
                    contacts[4*c+1] = b;
                    contacts[4*c+2] = contacts[4*c+3] = 0;
                }
                barEnds[2*active] = a;
                barEnds[2*active+1] = b;
                tips[2*active] = 0;
                tips[2*active+1] = .01f;
                patchAge[active++] = 0;
                break;
            }
        }

        private int admit() {
            int count = 0;
            for (int id : ModularRoutes.GROUPS[index]) {
                if (!entering[id] && entry[id] == 0 && hold[id] == 0) eligible[count++] = id;
            }
            if (count == 0) return -1;
            // The console hashes each admission number into the sorted list
            // of parked groups. Java int overflow preserves the low 31 bits.
            int seed = ++groupSeed;
            int h = seed ^ (seed << 13);
            int bits = (h * (h*h*15731 + 789221) + 1376312589) & 0x7fffffff;
            int rank = (int)(count * (1 - bits / 2147483648.0));
            int id = eligible[Math.min(rank, count-1)];
            entering[id] = true;
            return id;
        }

        private void settle(int id) {
            entering[id] = false;
            hold[id] = index == MusicBands.S && id == 1 ? 180 : 40;
        }

        private int patchSlot(int a, int b) {
            for (int i = 0; i < active; i++)
                if (barEnds[2*i] == a && barEnds[2*i+1] == b) return i;
            return -1;
        }

        private void sampleContacts(Pose pose, float phase) {
            int count = 0;
            for (int i = 0; i < contactCount; i++) {
                int src = 4*i, dst = 4*count;
                int slot = patchSlot((int)contacts[src], (int)contacts[src+1]);
                int age = slot < 0 ? -1 : patchAge[slot] + 1;
                float departure = activation(contacts[src+2], age > 0 && age <= growth+HOLD, phase);
                float arrival = activation(contacts[src+3], age > growth && age < growth+HOLD+RETRACT, phase);
                if (slot < 0 && Math.max(departure,arrival) < .001f) continue;
                pose.contacts[dst] = contacts[src];
                pose.contacts[dst+1] = contacts[src+1];
                pose.contacts[dst+2] = departure;
                pose.contacts[dst+3] = arrival;
                count++;
            }
            pose.contactCount = count;
        }

        private static float activation(float value, boolean connected, float phase) {
            // The native tick attenuates the contact before and after the
            // connection update. Interpolate that complete step for display.
            float next = value * .97f;
            if (connected) next += .4f*(1-next);
            next *= .97f;
            return value + phase*(next-value);
        }

        private boolean sampleTips(float[] tips, int slot, float age) {
            tips[2*slot+1] = Math.min(1, .01f+age*.016f*(detector == MusicBands.K ? 4 : 3));
            tips[2*slot] = Math.min(1, Math.max(0, age-growth-HOLD)*.016f*3);
            return age < growth+HOLD+RETRACT;
        }
    }
}
