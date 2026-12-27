package org.lgxmb.wallpaper;

import java.util.Arrays;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

public final class ModularMotionCheck {
    public static void main(String[] args) throws Exception {
        FloatBuffer rows = ByteBuffer.wrap(Files.readAllBytes(Path.of("app/src/main/assets/modular-layout.bin")))
                .order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
        ModularRoutes.prepareGroups(rows);
        for (int layer=0; layer<5; layer++) {
            float[] edges = new float[128];
            boolean[] populated = new boolean[128];
            for (int i=ModularRoutes.FIRST_BAR[layer]*12; i<ModularRoutes.FIRST_BAR[layer+1]*12; i+=12) {
                populated[(int)rows.get(i+7)] = true;
                float dx = rows.get(i+8);
                if (dx == 0) continue;
                int group = (int)rows.get(i+7);
                float edge = rows.get(i+10);
                assert edge > 960/1.16+6.5 : "Parked group overlaps the original frame";
                assert edges[group] == 0 || edges[group] == edge : "Bars in a group must enter together";
                edges[group] = edge;
                int side = dx > 0 ? i+2 : i+3;
                float cap = Math.max(rows.get(side),rows.get(side+2));
                assert edge <= Math.abs(dx+rows.get(i))-cap : "Wide slide must merge before the original frame";
            }
            groupTransitions(layer, populated);
        }
        settlement();
        cableChoices(rows);

        MusicBands silent = new MusicBands();
        for (int layer = 0; layer < 5; layer++) {
            ModularMotion.Layer state = new ModularMotion.Layer(layer);
            Arrays.fill(state.entry,1);
            Arrays.fill(state.hold,40);
            state.trigger();
            assert state.active == 1;
            assert state.tips[0] == 0 && state.tips[1] == .01f;
            int grow = layer%4 == 0 ? 16 : 21;
            for (int tick=1; tick<=grow+19+21; tick++) {
                state.tick(silent, false, false);
                if (tick == 1) assert state.contacts[2] == .388f && state.contacts[3] == 0;
                if (tick == 2) assert Math.abs(state.contacts[2] - .607042f) < 1e-6f;
                if (tick == grow+1) assert state.contacts[3] == .388f;
                // K1 stays connected for exactly 35 ticks, then decays for 20.
                if (tick == grow+19) assert Math.abs(state.contacts[2] - .891012f) < 1e-6f;
                if (tick == grow+20) {
                    assert Math.abs(state.contacts[2] - .838353f) < 1e-6f;
                    assert Math.abs(state.contacts[3] - .891002f) < 1e-6f;
                }
                if (tick == grow+39) assert Math.abs(state.contacts[2] - .263483f) < 1e-6f;
                if (tick == grow) assert state.tips[1] == 1;
                if (tick <= grow+19) assert state.tips[0] == 0;
                if (tick == grow+20) assert Math.abs(state.tips[0]-.048f) < 1e-6f;
                assert state.active == (tick < grow+19+21 ? 1 : 0);
            }
            assert state.contactCount == 1 && Math.abs(state.contacts[3] - .891012f) < 1e-6f;
            state.tick(silent, false, false);
            assert Math.abs(state.contacts[3] - .838353f) < 1e-6f;
            for (int i=0; i<240; i++) state.tick(silent,false,false);
            assert state.contactCount == 0 : "Released contact failed to fade";
        }
        cableGates();
        triggerThresholds();
        ModularMotion idle = new ModularMotion();
        assert idle.clearAlpha(0) == 1 && idle.clearAlpha(1) == .25f && idle.clearAlpha(5) == .602778f;
        // The clear rule multiplies audio_freq1 across all four detectors.
        for (int band = 0; band <= 1; band++) {
            ModularMotion beat = new ModularMotion();
            MusicBands together = new MusicBands();
            float[] all = new float[MusicBands.SNAPSHOT_SIZE];
            for (int i = 0; i < 4; i++) all[MusicBands.CANYON_LEVELS + 8*i + band] = 1;
            together.advance(1f/60, all);
            for (int i = 0; i < 288; i++) beat.advance(1.0/144, together);
            assert beat.frame == 120;
            for (int variant = 0; variant < 6; variant++) {
                float expected = band == 1 ? .5f : idle.clearAlpha(variant);
                assert Math.abs(beat.clearAlpha(variant) - expected) < .00001f
                        : "Wrong trail response for band " + band + ", variant " + variant;
            }
        }
        ModularMotion.Layer start = idle.layers[4];
        int[] first = {19,33,18,40,7,32,28,4};
        float[] remaining = {4.88f,9.6799f,15.4398f,19.28f,27.9204f,29.8405f,32.7205f,35.6003f};
        assert held(start) == first.length;
        for (int i=0; i<first.length; i++) {
            assert start.entry[first[i]] == 1;
            assert Math.abs(start.hold[first[i]]-remaining[i]) < .00005f;
        }
        assert start.entry[24] == .866f && start.hold[24] == 0;
        float[] initial = start.entry.clone();
        for (int i = 0; i < 60; i++) idle.advance(1f/60, silent);
        assert start.entry[24] > initial[24];
        for (int id=0; id<initial.length; id++) if (id!=24) assert initial[id] == start.entry[id];
        idle.advance(1f/60, silent);
        assert start.entry[48] == .015f : "Start group did not move on the timed gate";
        for (int i = 61; i < 3000; i++) idle.advance(1f/60, silent);
        assert idle.layers[4].opacity == 1 && held(idle.layers[4]) > 0;
        assert idle.layers[4].entry[4] == 0 : "Initial bar groups must be able to leave";
        float[] tone = new float[MusicBands.SNAPSHOT_SIZE];
        tone[MusicBands.CANYON_LEVELS] = 1;
        MusicBands bassOnly = new MusicBands();
        bassOnly.advance(1f/60, tone);
        for (int i = 0; i < 120; i++) idle.advance(1f/60, bassOnly);
        assert idle.layers[0].coverage > .8f : "Kick groups enter from band zero independently of cable triggers";
        assert idle.layers[0].active == 0;
        for (int fps : new int[]{30,60,120,144}) {
            ModularMotion motion = new ModularMotion();
            Arrays.fill(motion.layers[1].entry,1);
            Arrays.fill(motion.layers[1].hold,40);
            motion.layers[1].trigger();
            MusicBands bands = new MusicBands();
            for (int i=0;i<fps;i++) motion.advance(1f/fps,bands);
            assert motion.layers[1].active == 1 : "Patch should still retract at tick 60";
            motion.advance(1f/60,bands);
            assert motion.layers[1].active == 0 : "Retraction finishes on tick 61";
        }
        subframes(120);
        subframes(144);
        for (int fps : new int[]{10,30,60,90,120,144}) skippedPaints(fps);
        for (int layer=0; layer<5; layer++) {
            short[] routes = ModularRoutes.CONNECTIONS[layer];
            assert routes.length / 4 <= ModularMotion.Pose.POOL;
            for (int i=0; i<routes.length; i+=4) {
                for (int e=0; e<2; e++) {
                    int id = routes[i+e];
                    assert id >= ModularRoutes.FIRST_BAR[layer] && id < ModularRoutes.FIRST_BAR[layer+1];
                    assert rows.get(12*id+7) == routes[i+e+2];
                    for (int prior=ModularRoutes.FIRST_BAR[layer]; prior<id; prior++)
                        assert rows.get(12*prior+7) != routes[i+e+2] : "Not the first bar of this group";
                }
            }
        }
    }

    // Compare every paint in a multi-tick draw to a separate 60 Hz simulation.
    // Six is the largest burst WaveScene permits after a slow frame.
    private static void skippedPaints(int fps) {
        MusicBands bands = new MusicBands();
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        Arrays.fill(signal, 1);
        bands.advance(1f/60, signal);
        ModularMotion regular = new ModularMotion(), batched = new ModularMotion();
        for (ModularMotion motion : new ModularMotion[]{regular,batched}) {
            ModularMotion.Layer layer = motion.layers[0];
            layer.entry[45] = layer.entry[12] = 1;
            layer.hold[45] = layer.hold[12] = 40;
            layer.trigger();
        }
        // Include releases, the first staggered exit and settlement of new groups.
        for (int i = 0; i < fps*10; i++) {
            batched.advance(1.0/fps,bands);
            while (regular.frame < batched.frame) {
                regular.advance(1.0/60,bands);
                long tick = regular.frame;
                assert regular.clearAlpha(1) == batched.clearAlpha(1,tick);
                ModularMotion.Pose[] poses = batched.paint(tick);
                for (int j = 0; j < poses.length; j++) {
                    ModularMotion.Pose a = regular.layers[j], b = poses[j];
                    assert a.opacity == b.opacity && a.coverage == b.coverage && Arrays.equals(a.channels,b.channels);
                    assert Arrays.equals(a.entry,b.entry);
                    assert a.active == b.active && a.contactCount == b.contactCount;
                    for (int k = 0; k < 2*a.active; k++) {
                        assert a.barEnds[k] == b.barEnds[k] && a.tips[k] == b.tips[k];
                    }
                    for (int k = 0; k < 4*a.contactCount; k++) assert a.contacts[k] == b.contacts[k];
                }
            }
            for (int j=0; j<regular.layers.length; j++)
                assert Arrays.equals(regular.layers[j].hold, batched.layers[j].hold);
        }
        assert regular.frame == 600;
    }

    private static int held(ModularMotion.Layer layer) {
        int n = 0;
        for (float time : layer.hold) if (time > 0) n++;
        return n;
    }

    private static void groupTransitions(int index, boolean[] populated) {
        ModularMotion.Layer layer = new ModularMotion.Layer(index);
        MusicBands high = new MusicBands(), low = new MusicBands();
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        Arrays.fill(signal, 1);
        high.advance(1f/60, signal);
        int n = 0;
        for (boolean hasBars : populated) {
            if (!hasBars) continue;
            layer.tick(high,true,false);
            layer.tick(high,true,false);
            int arriving = 0;
            for (float position : layer.entry) if (position > 0) arriving++;
            assert arriving == ++n : "One group per rising transition";
            layer.tick(low,false,false);
        }
        assert held(layer) == 0 : "Entry time consumed a group hold";
        for (int i=0; i<458; i++) {
            float previous = layer.entry[1];
            layer.tick(low,false,false);
            if (previous < 1 && layer.entry[1] == 1)
                assert layer.hold[1] == (index == MusicBands.S ? 180 : 40);
        }
        for (int i=0; i<populated.length; i++) assert (layer.hold[i] > 0) == populated[i];
        assert layer.active == 0 : "Closed cable gate admitted a patch";
    }

    private static void settlement() {
        MusicBands silent = new MusicBands();
        ModularMotion.Layer start = new ModularMotion.Layer(4);
        start.tick(silent,true,false);
        for (int tick=1; tick<=457; tick++) {
            start.tick(silent,false,false);
            assert start.entry[19] > 0 && start.entry[19] < 1 && start.hold[19] == 0;
        }
        start.tick(silent,false,false);
        assert start.entry[19] == 1 && start.hold[19] == 40;
        start.tick(silent,false,false);
        assert start.hold[19] == 39.984f;

        start = new ModularMotion().layers[4];
        for (int i=0; i<305; i++) start.tick(silent,false,false);
        assert start.entry[19] == 1 && start.hold[19] == 0;
        start.tick(silent,false,false);
        assert start.entry[19] < 1 && start.entry[33] == 1;

        start = new ModularMotion().layers[4];
        start.hold[28] = .01f;
        start.trigger();
        assert start.active == 1 && start.barEnds[0] == 578 && start.barEnds[1] == 585;
        assert Math.abs(start.hold[28] - .56f) < 1e-6f;
        assert Math.abs(start.hold[33] - 10.563248f) < 1e-5f;
        for (int i=1; i<=56; i++) {
            start.tick(silent,false,false);
            assert (start.entry[28] == 1) == (i <= 36);
            assert start.entry[33] == 1;
        }
        assert start.active == 0;
        for (int i=0; i<465; i++) start.tick(silent,false,false);
        assert start.entry[28] == 0 && start.contactCount == 0;
    }

    private static void cableChoices(FloatBuffer rows) {
        int[][] expected = {{41,11},{236,173},{303,292},{390,421},{536,506}};
        for (int l=0; l<5; l++) {
            ModularMotion.Layer layer = new ModularMotion.Layer(l);
            Arrays.fill(layer.entry,1);
            Arrays.fill(layer.hold,39.9f);
            layer.trigger();
            assert layer.active == 1;
            for (int e=0; e<2; e++) {
                assert layer.barEnds[e] == expected[l][e];
                int group = (int)rows.get(12*layer.barEnds[e]+7);
                assert layer.hold[group] == 40;
            }
            for (int g : ModularRoutes.GROUPS[l]) {
                int member = 0;
                int[] bars = null;
                for (int i=ModularRoutes.FIRST_BAR[l]; i<ModularRoutes.FIRST_BAR[l+1]; i++) {
                    if (rows.get(12*i+7) != g) continue;
                    if (bars == null) bars = ModularRoutes.members(i);
                    assert bars[member++] == i;
                }
                assert bars != null && member == bars.length;
            }
        }
        MusicBands silent = new MusicBands();
        ModularMotion.Layer start = new ModularMotion().layers[4];
        start.trigger();
        start.tick(silent,true,false);
        start.tick(silent,false,false);
        assert start.entry[22] > 0 && start.entry[48] == 0;
        start = new ModularMotion().layers[4];
        start.trigger();
        for (int i=0; i<60; i++) start.tick(silent,false,false);
        start.trigger(); // start 24, stride 49 never visits the sole eligible route 40.
        assert start.active == 0;
    }

    private static void triggerThresholds() {
        MusicBands bands = new MusicBands();
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        for (int index=0; index<5; index++) {
            ModularMotion.Layer layer = new ModularMotion.Layer(index);
            Arrays.fill(layer.entry,1);
            Arrays.fill(layer.hold,40);
            float threshold = layer.detector == MusicBands.K ? .475f : .95f;
            int band = MusicBands.CANYON_LEVELS + 8*layer.detector + 1;
            for (float input : new float[]{Math.nextDown(threshold),threshold,Math.nextUp(threshold)}) {
                signal[band] = input;
                bands.advance(1f/60,signal);
                for (int i=0; i<12; i++) layer.tick(bands,false,true);
                assert layer.active == 0 : "Touching the patch threshold must not trigger";
            }
            signal[band] = Math.nextDown(threshold);
            bands.advance(1f/60,signal);
            for (int i=0; i<(layer.detector == MusicBands.S ? 1 : 10); i++) layer.tick(bands,false,true);
            assert layer.active == 1 : "Falling edge lost";
            for (int i=0; i<180; i++) layer.tick(bands,false,true);
            assert layer.active == 0;
            signal[band] = 0;
        }
        ModularMotion motion = new ModularMotion();
        for (int detector=0; detector<4; detector++) signal[MusicBands.CANYON_LEVELS+8*detector+1] = 1;
        signal[MusicBands.CANYON_LEVELS+1] = Math.nextDown(.475f);
        bands.advance(1f/60,signal);
        motion.advance(1./60,bands);
        assert motion.clearAlpha(1) == .25f;
        signal[MusicBands.CANYON_LEVELS+1] = Math.nextUp(.475f);
        bands.advance(1f/60,signal);
        motion.advance(1./60,bands);
        assert motion.clearAlpha(1) > .25f : "Clear rule missed its mapped rising edge";
    }

    private static void cableGates() {
        ModularMotion.Layer layer = new ModularMotion.Layer(0);
        layer.entry[45] = layer.entry[12] = 1;
        layer.hold[45] = layer.hold[12] = 40;
        MusicBands high = new MusicBands(), low = new MusicBands();
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        signal[MusicBands.CANYON_LEVELS + 1] = 1;
        high.advance(1f/60,signal);
        for (int i=0; i<20; i++) layer.tick(high,false,false);
        assert layer.active == 0;
        for (int i=0; i<9; i++) layer.tick(high,false,true);
        assert layer.active == 0 : "Kick patch fired before its attack completed";
        layer.tick(high,false,true);
        assert layer.active == 1;
        layer.trigger();
        assert layer.active == 1 : "Stacked two cables over the same pair";
        for (int i=0; i<100; i++) {
            layer.tick(i%8 == 0 ? high : low,false,true);
            assert layer.active == (i < 55 ? 1 : 0) : "Repeated notes broke the trigger hold";
        }
    }

    private static void subframes(int fps) {
        MusicBands bands = new MusicBands();
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        Arrays.fill(signal,.8f);
        bands.advance(1f/60,signal);
        ModularMotion worker = new ModularMotion(), display = new ModularMotion();
        for (ModularMotion motion : new ModularMotion[]{worker,display}) {
            for (ModularMotion.Layer layer : motion.layers) {
                Arrays.fill(layer.entry,1);
                Arrays.fill(layer.hold,40);
                layer.trigger();
                layer.entry[0] = 0;
            }
        }
        float prev = 0;
        for (int i = 1; i <= fps; i++) {
            display.advance(1f/fps,bands);
            while (worker.frame < display.frame) worker.advance(1f/60,bands);
            float t = 60f*i/fps;
            assert Math.abs(display.frame+display.fraction-t) < .0001f;
            assert display.display(0).entry[0] > prev : "Sliding group held for a display frame";
            prev = display.display(0).entry[0];
            for (int layer = 0; layer < display.layers.length; layer++) {
                ModularMotion.Layer a = worker.layers[layer], b = display.layers[layer];
                assert Arrays.equals(a.channels,b.channels) && Arrays.equals(a.entry,b.entry);
                assert a.opacity == b.opacity && a.active == b.active && Arrays.equals(a.tips,b.tips);
                assert a.contactCount == b.contactCount && Arrays.equals(a.contacts,b.contacts);
                if (display.fraction == 0) assert display.display(layer) == b;
                if (t < 15) {
                    float tip = .01f+t*.016f*(layer%4 == 0 ? 4 : 3);
                    assert Math.abs(display.display(layer).tips[1]-tip) < .00001f;
                }
                if (i == 1) {
                    assert (display.display(layer).channels[0] > 0) == (layer != 4) && b.channels[0] == 0;
                    assert Math.abs(display.display(layer).contacts[2] - .388f*t) < .00001f;
                }
            }
        }
    }
}
