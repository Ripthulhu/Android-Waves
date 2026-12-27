// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.util.Arrays;

public final class OdysseyMotionCheck {
    public static void main(String[] args) {
        assert OdysseyData.EMITTERS.length == 44;
        int[] kinds = new int[3];
        for (OdysseyData.Emitter emitter : OdysseyData.EMITTERS) {
            kinds[emitter.kind()]++;
            assert OdysseyData.PALETTES[emitter.palette()].length == 5;
            assert OdysseyData.VIEWS[emitter.views()].length == 5;
        }
        assert Arrays.equals(kinds, new int[]{13, 24, 7});
        boolean[] drawn = new boolean[44];
        for (int layer : OdysseyData.DRAW_ORDER) {
            if (layer == OdysseyData.SHADE) continue;
            assert !drawn[layer];
            drawn[layer] = true;
        }
        for (boolean present : drawn) assert present;
        assert OdysseyData.DRAW_ORDER[42] == OdysseyData.SHADE;
        // Packed births in capture 125302. The neighbouring gold layer uses a different green.
        assert birthRgb(18) == 0xc869bc;
        assert birthRgb(24) == 0xf69000 && birthRgb(25) == 0xf69000;
        assert birthRgb(26) == 0xf69700;
        checkTriggerRanges();
        checkPulseColumns();
        checkPulseCapacity();
        checkRibbonBirth();
        for (int variant = 0; variant < 5; variant++) checkIntermediateFrames(variant);
        OdysseyMotion reference = run(60);
        for (int fps : new int[]{30, 90, 120, 144}) {
            OdysseyMotion comparison = run(fps);
            assert reference.tick == comparison.tick;
            for (int i = 0; i < reference.emitters.length; i++) {
                assert reference.emitters[i].serial == comparison.emitters[i].serial;
                assert reference.emitters[i].count == comparison.emitters[i].count;
            }
            for (int i = 0; i < reference.events.capacity(); i++) {
                assert Math.abs(reference.events.get(i) - comparison.events.get(i)) < .00002f;
            }
        }

        // The two b0 ray clones wait .280000 and .418889 seconds on the native .016 step.
        int ray = 24;
        assert reference.emitters[ray].serial == 1 + (480 - 1) / 18;
        assert reference.emitters[ray + 1].serial == 1 + (480 - 1) / 27;
        int first = ray * OdysseyMotion.SLOTS * OdysseyMotion.STRIDE;
        assert reference.events.get(first) == 1;
        float recordedAlpha = reference.events.get(first+1);
        assert recordedAlpha > 0;
        reference.setVariant(4);
        for (int i = 0; i < 30; i++) reference.advance(1f/60, new MusicBands());
        int last = first + ((reference.emitters[ray].serial - 1) & (OdysseyMotion.SLOTS - 1)) * OdysseyMotion.STRIDE;
        assert reference.events.get(first+1) == recordedAlpha;
        assert reference.events.get(first) < 65536 && reference.events.get(last) >= 4 * 65536 : "Birth palette changed";
        assert reference.events.get(last+1) == 0;
    }

    private static int birthRgb(int layer) {
        int palette = OdysseyData.EMITTERS[layer].palette();
        return OdysseyData.MATERIALS[OdysseyData.PALETTES[palette][0]].birth();
    }

    private static void checkTriggerRanges() {
        OdysseyMotion motion = new OdysseyMotion();
        motion.setVariant(4);
        float[] pulse = motion.emitters[11].values;
        float[] ribbon = motion.emitters[42].values;
        MusicBands audio = new MusicBands();
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        // H3 alpha uses the 0.3 to 0.6 range. The spawner maps 0..1 to 0.178571..1.
        float[] h3 = {.58f, .59f, .938f, .94f};
        float[] direct = {.95f, 1, .94f, .951f};
        for (int i = 0; i < h3.length; ++i) {
            signal[MusicBands.CANYON_LEVELS + 19] = h3[i];
            signal[MusicBands.CANYON_LEVELS + 4] = direct[i];  // K4 dims variation 5.
            signal[MusicBands.CANYON_LEVELS + 11] = direct[i]; // B3 triggers ribbon alpha.
            audio.advance(1f / 60, signal);
            motion.advance(1. / 60, audio);
            assert (pulse[OdysseyData.ALPHA] > 0) == (i >= 1);
            assert (pulse[OdysseyData.WIDTH] > 0) == (i == 3);
            assert (ribbon[OdysseyData.ALPHA] > 0) == (i == 3);
            assert (motion.glareLevel(1) < 1) == (i == 3);
        }
        assert Math.abs(ribbon[OdysseyData.ALPHA] - .028f) < .000001f;
        for (int i = 0; i < 180; ++i) motion.advance(1. / 60, audio);
        assert ribbon[OdysseyData.ALPHA] == 0 && motion.glareLevel(1) == 1;
    }

    private static void checkIntermediateFrames(int variant) {
        OdysseyMotion reference = new OdysseyMotion(), fast = new OdysseyMotion();
        reference.setVariant(variant);
        fast.setVariant(variant);
        MusicBands audio = new MusicBands();
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        for (int tick = 0; tick < 120; tick++) {
            // Include hits exactly on Odyssey 05's dimming threshold.
            Arrays.fill(signal, tick % 24 == 1 ? .5f : tick % 24 == 5 ? .95f : tick % 24 == 10 ? 1f : 0f);
            audio.advance(1f / 60, signal);
            float start = fast.glareLevel(.3f);
            reference.advance(1f / 60, audio);
            fast.advance(1f / 120, audio);
            assert fast.tick == tick;
            assert Math.abs(fast.glareLevel(.3f) - .5f * (start + reference.glareLevel(.3f))) < .00001f;
            for (int i = 0; i < fast.emitters.length; i++) {
                OdysseyMotion.EmitterState a = fast.emitters[i], b = reference.emitters[i];
                int alpha = OdysseyData.EXIT_ALPHA;
                assert Math.abs(a.rendered[alpha] - .5f * (a.values[alpha] + b.values[alpha])) < .00001f;
                OdysseyData.Emitter e = OdysseyData.EMITTERS[i];
                if (e.kind() == OdysseyData.RIBBON) {
                    assert b.serial == a.serial + 1;
                    assert a.nextRotation(a.rendered) == b.phase;
                    assert a.renderDistance(1) == (float) b.distance;
                }
                if (e.shader() != 1) continue;
                double phase = a.renderPhase(e, 0);
                double step = Math.IEEEremainder(b.renderPhase(e, 0) - phase, 2 * Math.PI);
                assert Math.abs(a.renderPhase(e, .5) - phase - step * .5) < .00001;
            }
            fast.advance(1f / 120, audio);
            assert fast.glareLevel(.3f) == reference.glareLevel(.3f);
            for (int i = 0; i < fast.emitters.length; i++)
                assert Arrays.equals(fast.emitters[i].rendered, reference.emitters[i].values);
        }
        assert fast.events.equals(reference.events);
    }

    private static void checkPulseCapacity() {
        OdysseyMotion motion = new OdysseyMotion();
        MusicBands audio = new MusicBands();
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        signal[MusicBands.CANYON_LEVELS + 21] = 1;
        signal[MusicBands.CANYON_LEVELS + 29] = .4f;
        audio.advance(1f / 60, signal);
        // Layer 23 writes 200 strips a tick including parked columns. Even over
        // the event texture seam, only the last 72 of the oldest 200 survive.
        OdysseyMotion.EmitterState state = motion.emitters[23];
        for (int tick = 1; tick <= 540; tick++) {
            motion.advance(1. / 60, audio);
            assert state.serial == tick;
            assert state.count == Math.min(tick, 16);
            assert state.skippedStrips() == (tick < 16 ? 0 : 128);
            assert state.count * 200 - state.skippedStrips() == Math.min(tick * 200, 3072);
        }
        audio.advance(1f / 60, null);
        for (int i = 0; i < 200; i++) motion.advance(1. / 60, audio);
        assert state.count == 1 && state.pulseStrips == 200 && state.skippedStrips() == 0;
    }

    private static void checkRibbonBirth() {
        OdysseyMotion motion = new OdysseyMotion();
        MusicBands audio = new MusicBands();
        for (int i = 0; i < 5; i++) motion.advance(1. / 60, audio);
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        signal[MusicBands.CANYON_LEVELS + 2] = 1;
        signal[MusicBands.CANYON_LEVELS + 16] = 1;
        signal[MusicBands.CANYON_LEVELS + 26] = 1;
        audio.advance(1f / 60, signal);
        motion.setVariant(3);
        for (int i = 0; i < 5; i++) {
            OdysseyMotion.EmitterState state = motion.emitters[41];
            float previous = state.phase;
            motion.advance(1. / 120, audio);
            float alpha = state.rendered[OdysseyData.ALPHA];
            float width = state.rendered[OdysseyData.WIDTH], spread = state.rendered[OdysseyData.SPREAD];
            float travel = (float) state.travel(1);
            motion.advance(1. / 120, audio);
            int offset = (41 * OdysseyMotion.SLOTS + state.serial - 1) * OdysseyMotion.STRIDE;
            assert (int) motion.events.get(offset) >> 16 == 3;
            assert motion.events.get(offset + 1) == alpha && alpha > motion.events.get(offset + 1 - OdysseyMotion.STRIDE);
            assert motion.events.get(offset + 2) == state.phase;
            assert motion.events.get(offset + 3) == previous;
            assert motion.events.get(offset + 4) == width && motion.events.get(offset + 5) == spread;
            assert motion.events.get(offset + 6) == travel;
        }
        int last = (37 * OdysseyMotion.SLOTS + 9) * OdysseyMotion.STRIDE;
        assert Math.abs(motion.events.get(last + 1) - .5f) < .000001f;
    }

    private static void checkPulseColumns() {
        OdysseyMotion motion = new OdysseyMotion();
        MusicBands bands = new MusicBands();
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        int[] counters = new int[3], previous = new int[3], widths = new int[3];
        for (int frame = 0; frame < 480; frame++) {
            signal[MusicBands.CANYON_LEVELS + 16] = frame / 120 % 2;
            bands.advance(1f/60, signal);
            motion.advance(1f/60, bands);
            for (int i = 0; i < 3; i++) {
                int layer = 14 + i;
                OdysseyMotion.EmitterState state = motion.emitters[layer];
                if (state.serial == previous[i]) continue;
                int offset = (layer * OdysseyMotion.SLOTS + (previous[i] & (OdysseyMotion.SLOTS - 1))) * OdysseyMotion.STRIDE;
                int counter = (int) motion.events.get(offset + 2) | ((int) motion.events.get(offset + 7) << 16);
                int columns = (int) motion.events.get(offset + 9);
                assert columns <= state.maxColumns && counter == counters[i];
                counters[i] += 1 + (1 + columns); // The three pulse grids each have one row.
                widths[i] |= 1 << columns;
                previous[i] = state.serial;
            }
        }
        for (int seen : widths) assert (seen & (1 << 6)) != 0 && (seen & (1 << 10)) != 0;
    }

    private static OdysseyMotion run(int fps) {
        OdysseyMotion motion = new OdysseyMotion();
        MusicBands bands = new MusicBands();
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        Arrays.fill(signal, 0.8f);
        for (int i = 0; i < 60; i++) bands.advance(1f/60, signal);
        for (int i = 0; i < 8 * fps; i++) motion.advance(1f/fps, bands);
        return motion;
    }
}
