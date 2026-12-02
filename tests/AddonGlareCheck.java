package org.lgxmb.wallpaper;

import static org.lgxmb.wallpaper.WallpaperSettings.*;

public final class AddonGlareCheck {
    public static void main(String[] args) {
        float[] kernel = new float[24], weights = new float[7];
        assert AddonGlare.kernel(kernel, 0, 2.2f) == 5;
        assert AddonGlare.kernel(kernel, 1, 2.9f) == 7;
        assert Math.abs(kernel[0] - .18348043f) < .000001f;
        assert Math.abs(kernel[15] - .01386633f) < .000001f;
        assert Math.abs(kernel[1] - .13886437f) < .000001f;
        assert Math.abs(kernel[22] - .00754058f) < .000001f;

        // The seven weights uploaded in the Odyssey 1 capture, in order of decreasing resolution.
        var odyssey = AddonGlare.profile(MUSIC_ODYSSEY, 0);
        AddonGlare.scaleWeights(odyssey, odyssey.level(), weights);
        float[] captured = {2.63309026f,1.64568114f,1.02855074f,.64284414f,.40177760f,.25111100f,.15694435f};
        for (int i = 0; i < weights.length; i++) assert Math.abs(weights[i] - captured[i]) < .000002f;
        assert GaiaGlare.SHOTS.length == GaiaPaths.SHOTS.length;
        float[] earthScales = new float[8];
        var earth = GaiaGlare.SHOTS[29];
        AddonGlare.scaleWeights(earth, earth.level(), earthScales);
        assert Math.abs(earthScales[0] - .757104f) < .0001f;
        assert Math.abs(earthScales[7] - 10.22675f) < .0002f;
        for (var p : GaiaGlare.SHOTS) assert p.count() == 8 && p.first() >= 0 && p.first() <= 1;
        var brushes = AddonGlare.profile(MUSIC_CONSCIOUS_THOUGHT, 0);
        AddonGlare.scaleWeights(brushes, brushes.level(), weights);
        assert brushes.count() == 1 && Math.abs(weights[0] - .09f) < 1e-6f;
        var flash = AddonGlare.profile(MUSIC_CONSCIOUS_THOUGHT, 2);
        AddonGlare.scaleWeights(flash, .75f, weights);
        assert flash.count() == 1 && weights[0] == .75f * .75f;
        assert AddonGlare.profile(MUSIC_ALLSEEING, 4).first() == 2;
        assert AddonGlare.profile(MUSIC_ALLSEEING, 1).threshold() == .183333f;
        assert AddonGlare.profile(MUSIC_MODULAR, 1).threshold() == .116667f;
        assert AddonGlare.profile(MUSIC_MODULAR, 4).threshold() == .116667f;
        assert AddonGlare.profile(MUSIC_FIBRE, 4).threshold() == .366667f;
        assert AddonGlare.profile(MUSIC_CONSCIOUS_THOUGHT, 4).count() == 1;
        assert AddonGlare.profile(MUSIC_ODYSSEY, 1).count() == 1;
        for (int mode : new int[]{MUSIC_FIBRE,MUSIC_MODULAR,MUSIC_ALLSEEING,MUSIC_FILAMENTS,MUSIC_ALIEN_CONTACT})
            assert AddonGlare.profile(mode, 0) == null;
    }
}
