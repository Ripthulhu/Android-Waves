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
        checkPulseColumns();
        OdysseyMotion reference = run(60);
        for (int fps : new int[]{30, 90, 120}) {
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
