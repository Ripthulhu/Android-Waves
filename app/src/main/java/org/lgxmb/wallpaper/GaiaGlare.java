// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import org.lgxmb.wallpaper.AddonGlare.Profile;

/** Glare in GaiaPaths shot order. All eight scales contribute, finest first. */
final class GaiaGlare {
    private static final Profile SHOT_0 = new Profile(1.27996f, 0.552855f, 0, 8, 2.09347f, 1.37f, 1.45f, 1.42f);
    private static final Profile SHOT_0A = new Profile(3.17996f, 0.461856f, 0, 8, 1.44747f, 1.37f, 1.45f, 1.42f);
    private static final Profile SHOT_0B = new Profile(2.33f, 1.68686f, 0, 8, 0.902469f, 1.63f, 1.45f, 1.42f);
    private static final Profile SHOT_1 = new Profile(4.52997f, 0.633854f, 0, 8, 1.46748f, 1.79f, 2.39f, 2.53f);
    private static final Profile SHOT_1B = new Profile(4.52997f, 1.03585f, 0, 8, 1.16548f, 1.79f, 2.39f, 2.53f);
    private static final Profile SHOT_2 = new Profile(1.27f, 0.552855f, 0, 8, 0.117481f, 1f, 2.9f, 2.9f);
    // Let red spread furthest on the 2a, 2b and 6a flybys for a warm solar halo.
    private static final Profile SHOT_2A = new Profile(1.37f, -0.347145f, 0, 8, 0.476481f, 2.5f, 2.1f, 1.5f);
    private static final Profile SHOT_2B = new Profile(1.27f, 0.552855f, 0, 8, 0.117481f, 2.5f, 2.1f, 1.5f);
    private static final Profile SHOT_3 = new Profile(5.58999f, 0.552855f, 0, 8, 1.45048f, 2.54f, 2.67f, 2.9f);
    private static final Profile SHOT_4 = new Profile(3.64f, 0.722856f, 0, 8, 4.70745f, 0.46f, 0.46f, 0.46f);
    private static final Profile SHOT_4B = new Profile(3.64f, 0.735856f, 0, 8, 1.64745f, 2.49f, 0.46f, 0.960001f);
    private static final Profile SHOT_5 = new Profile(5.58999f, 0.552855f, 1, 8, 1.45048f, 2.54f, 2.67f, 2.9f);
    private static final Profile SHOT_5B = new Profile(5.58999f, 0.552855f, 1, 8, 1.45048f, 2.54f, 2.67f, 1.04f);
    private static final Profile SHOT_6 = new Profile(6.31002f, 0.282854f, 0, 8, 0.542475f, 2.9f, 2.19f, 1.61f);
    private static final Profile SHOT_6A = new Profile(6.31002f, 0.282854f, 0, 8, 0.366475f, 2.5f, 2.1f, 1.5f);
    private static final Profile SHOT_6B = new Profile(6.05f, 0.0498519f, 0, 8, 0.541475f, 0.46f, 0.46f, 2.63f);
    private static final Profile SHOT_7A = new Profile(5.58999f, 0.552855f, 0, 8, 1.30048f, 1.53f, 2.07f, 2.9f);
    private static final Profile SHOT_8 = new Profile(14.34f, 0.552855f, 0, 8, 2.35048f, 2.54f, 1.81f, 1.06f);
    private static final Profile SHOT_8A = new Profile(12.93f, 0.552855f, 0, 8, 2.80248f, 2.54f, 1.81f, 1.06f);
    private static final Profile SHOT_8B = new Profile(12.04f, 0.552855f, 0, 8, 2.35048f, 0.79f, 1.81f, 2.47f);
    private static final Profile SHOT_9A = new Profile(1.85999f, 0.552855f, 0, 8, 1.45048f, 2.54f, 2.67f, 2.9f);

    static final Profile[] SHOTS = {
            SHOT_0, SHOT_0A, SHOT_0B, SHOT_1, SHOT_1, SHOT_1B,
            SHOT_2, SHOT_2A, SHOT_2B, SHOT_3, SHOT_3, SHOT_3,
            SHOT_4, SHOT_4, SHOT_4B, SHOT_5, SHOT_5, SHOT_5B,
            SHOT_6, SHOT_6A, SHOT_6B, SHOT_3, SHOT_7A, SHOT_3,
            SHOT_8, SHOT_8A, SHOT_8B, SHOT_3, SHOT_9A, SHOT_3
    };

    // Fit the halo after normalization. Keep the two finest levels at their
    // original strength to preserve the rim, and leave the broadest haze alone.
    static void adjustHalo(Profile profile, float[] weights, int height, boolean fixedPoint) {
        if (profile == SHOT_7A) {
            for (int i = 2; i < 6; i++) weights[i] *= 1.4f;
        } else if (profile == SHOT_8B) {
            // The distant disc's pixel feather feeds more light into glare at
            // low resolutions. Ease from 2x at 1080p to 1.7x at 360p.
            float gain = Math.max(1.7f, 2f - .15f * Math.max(0f, 1080f / height - 1f));
            for (int i = 2; i < 7; i++) weights[i] *= gain;
            if (fixedPoint) {
                // The fallback clips bright seeds and quantizes the faint, wide
                // fringe unevenly. Recover light closer to the disc instead.
                for (int i = 2; i < 5; i++) weights[i] *= 2;
                weights[6] *= .5f;
            }
        }
    }
}
