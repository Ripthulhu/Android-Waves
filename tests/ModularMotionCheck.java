package org.lgxmb.wallpaper;

import java.util.Arrays;

public final class ModularMotionCheck {
    public static void main(String[] args) {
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
                state.tick(silent);
                if (tick == grow) assert state.tips[1] == 1;
                if (tick <= grow+19) assert state.tips[0] == 0;
                if (tick == grow+20) assert Math.abs(state.tips[0]-.048f) < 1e-6f;
                assert state.active == (tick < grow+19+21 ? 1 : 0);
            }
        }
        ModularMotion idle = new ModularMotion();
        assert idle.clearAlpha(0) == 1 && idle.clearAlpha(1) == .25f && idle.clearAlpha(5) == .602778f;
        ModularMotion beat = new ModularMotion();
        MusicBands together = new MusicBands();
        float[] all = new float[MusicBands.SNAPSHOT_SIZE];
        for (int i = 0; i < 4; i++) all[MusicBands.CANYON_LEVELS + 8*i] = 1;
        together.advance(1f/60, all);
        for (int i = 0; i < 120; i++) beat.advance(1f/60, together);
        assert Math.abs(beat.clearAlpha(0) - .5f) < .00001f && beat.frame == 120;
        for (int i = 0; i < 3000; i++) idle.advance(1f/60, silent);
        assert idle.layers[4].opacity == 1 && idle.layers[4].entry[4] == 1;
        float[] tone = new float[MusicBands.SNAPSHOT_SIZE];
        tone[MusicBands.CANYON_LEVELS] = 1;
        MusicBands bassOnly = new MusicBands();
        bassOnly.advance(1f/60, tone);
        for (int i = 0; i < 120; i++) idle.advance(1f/60, bassOnly);
        assert idle.layers[0].coverage > .8f : "Kick groups enter from band zero independently of cable triggers";
        assert idle.layers[0].active == 0;
        for (int fps : new int[]{30,60,120}) {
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
        for (int layer=0; layer<5; layer++) {
            short[] routes = ModularRoutes.CONNECTIONS[layer];
            for (int i=0; i<routes.length; i+=4) {
                for (int e=0; e<2; e++) {
                    int id = routes[i+e];
                    assert id >= ModularRoutes.FIRST_BAR[layer] && id < ModularRoutes.FIRST_BAR[layer+1];
                }
            }
        }
    }
}
