package org.lgxmb.wallpaper;

public final class ModularMotionCheck {
    public static void main(String[] args) {
        for (int fps : new int[]{30, 60, 120}) {
            ModularMotion motion = new ModularMotion();
            MusicBands bands = new MusicBands();
            float dt = 1f / fps;
            bands.bass = .8f;
            motion.advance(dt, bands);
            assert motion.ages[0] == 0 && motion.ages[1] > 1 : "Only the bass patch should start";
            for (int i = 0; i < fps/2; i++) motion.advance(dt, bands);
            assert Math.abs(motion.ages[0] - .5f) < .0001f && motion.ages[3] > 1
                    : "A held tone retriggered its patch";
            bands.bass = 0;
            motion.advance(dt, bands);
            bands.bass = bands.highs = .8f;
            motion.advance(dt, bands);
            assert motion.ages[2] == 0 && motion.ages[3] == 0 && motion.ages[0] > .5f
                    : "New onsets must leave the previous connection free to retract";
            for (int i = 0; i < 2*fps; i++) motion.advance(dt, bands);
            for (float age : motion.ages) assert age >= 1f : "Patch did not finish";
        }
    }
}
