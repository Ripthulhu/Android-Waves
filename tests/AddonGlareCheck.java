package org.lgxmb.wallpaper;

import static org.lgxmb.wallpaper.WallpaperSettings.*;

public final class AddonGlareCheck {
    public static void main(String[] args) {
        // A dim foreground fades the finished image, including overlapping ink and glare.
        // The zero endpoint draws just the backdrop and must not extract bright pixels.
        for (float background : new float[]{0, .35f, 1}) {
            assert MusicEffect.sceneLight(background, 0) == 0;
            for (float light : new float[]{.01f, .25f, .35f, .8f, 1}) {
                float gain = MusicEffect.sceneLight(background, light);
                assert gain >= background && gain >= light;
                float mix = MusicEffect.foregroundOpacity(background, light);
                assert Math.abs(gain * mix - light) < 1e-6f;
                if (light >= background) assert gain == light && mix == 1;
            }
        }

        for (int mode : new int[]{MUSIC_MODULAR, MUSIC_CONSCIOUS_THOUGHT}) {
            var source = AddonGlare.Source.forEffect(mode);
            assert source.filterExtent(2400, 1080) == 1920;
            assert source.filterExtent(1080, 2400) == 1920;
            assert source.filterExtent(1080, 1200) == 1200;
            assert source.transposeSeed(1080, 1200) && source.transposeSeed(1080, 2400);
            assert !source.transposeSeed(1200, 1080) && !source.transposeSeed(1080, 1080);
        }
        assert AddonGlare.Source.forEffect(MUSIC_CONSCIOUS_THOUGHT) == AddonGlare.Source.BRUSHES;
        assert AddonGlare.Source.forEffect(MUSIC_MODULAR) != AddonGlare.Source.BRUSHES;
        for (int mode : new int[]{MUSIC_FIBRE, MUSIC_ALLSEEING, MUSIC_ODYSSEY})
            assert AddonGlare.Source.forEffect(mode).filterExtent(1080, 2400) == 2400;
        assert AddonGlare.Source.GAIA.filterExtent(1080, 2400) == 2400;
        assert !AddonGlare.Source.FRAME.transposeSeed(1080, 1200);
        assert !AddonGlare.Source.GAIA.transposeSeed(1080, 2400);
        assert !AddonGlare.Source.GAIA_HDR.transposeSeed(1080, 2400);

        float[] kernel = new float[24], weights = new float[7];
        assert AddonGlare.kernel(kernel, 0, 2.2f) == 5;
        assert AddonGlare.kernel(kernel, 1, 2.9f) == 7;
        assert Math.abs(kernel[0] - .18348043f) < .000001f;
        assert Math.abs(kernel[15] - .01386633f) < .000001f;
        assert Math.abs(kernel[1] - .13886437f) < .000001f;
        assert Math.abs(kernel[22] - .00754058f) < .000001f;

        // Gaia 14:14:11 keeps the seventh pair in green. Home 22:02:30 has a narrower core.
        assert AddonGlare.kernel(kernel, 1, 2.67f) == 7;
        assert Math.abs(kernel[22] - .00482956f) < .000001f;
        assert AddonGlare.kernel(kernel, 0, 1.1f, true) == 2;
        assert Math.abs(kernel[0] - .36954644f) < .000001f;
        assert AddonGlare.kernel(kernel, 0, 1.682857f, true) == 4;
        assert Math.abs(kernel[0] - .23865032f) < .000001f;
        float[] previous = new float[24];
        for (int tick = 0; tick <= 2000; tick++) {
            float sigma = 1.1f + tick * .0007f;
            AddonGlare.kernel(kernel, 0, sigma, true);
            float energy = 0;
            for (int i = 0; i < 24; i += 3) {
                assert kernel[i] >= 0;
                assert tick == 0 || Math.abs(kernel[i] - previous[i]) < .001f;
                energy += kernel[i] * (i == 0 ? 1 : 2);
                previous[i] = kernel[i];
            }
            assert Math.abs(energy - 1) < .000001f;
        }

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
        // Only the two measured solar halos gain light. Preserve the rim and broadest haze.
        for (int shot = 0; shot < GaiaGlare.SHOTS.length; shot++) {
            var p = GaiaGlare.SHOTS[shot];
            for (int height : new int[]{360, 1080, 1920}) {
                AddonGlare.scaleWeights(p, p.level(), earthScales);
                float[] original = earthScales.clone();
                GaiaGlare.adjustHalo(p, earthScales, height, false);
                float[] fixed = original.clone();
                GaiaGlare.adjustHalo(p, fixed, height, true);
                for (int i = 0; i < p.count(); i++) {
                    float gain = 1;
                    if (shot == 22 && i >= 2 && i < 6) gain = 1.4f;
                    if (shot == 26 && i >= 2 && i < 7) gain = height == 360 ? 1.7f : 2;
                    assert Math.abs(earthScales[i] - original[i] * gain) < 1e-6f;
                    if (shot == 26 && i >= 2 && i <= 4) gain *= 2;
                    if (shot == 26 && i == 6) gain *= .5f;
                    assert Math.abs(fixed[i] - original[i] * gain) < 1e-6f;
                }
            }
        }
        // At the outer edge of the solar halo, red spreads furthest on the warm flybys.
        for (int shot : new int[]{7, 8, 19}) { // 2a, 2b, 6a
            var p = GaiaGlare.SHOTS[shot];
            assert p.redRadius() > p.greenRadius() && p.greenRadius() > p.blueRadius();
        }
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
