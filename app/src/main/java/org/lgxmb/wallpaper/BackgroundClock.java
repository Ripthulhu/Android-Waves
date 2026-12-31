/* LG-XMB, 2026. SPDX-License-Identifier: GPL-3.0-or-later */
package org.lgxmb.wallpaper;

import java.util.Calendar;
import java.util.TimeZone;

/** The recovered PS3 calendar, with independent colour and lighting overrides. */
final class BackgroundClock {
    private static final int[] DAYS = {31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31};
    // LINE1, HDR and PARTICLES share the firmware's local-time table. Rotation is in degrees.
    private record Profile(float scaleY, float scaleZ, float taper, float angle, float perturbation,
                           float fresnel, float brightness, float mipBias, float glarePower, float threshold,
                           float middleSize, float glare, float farFocus, float focusWidth,
                           float blurRed, float blurGreen, float blurBlue,
                           float exposure, float white, float glareLevel) {
        Profile toward(Profile b, float w) {
            if (this == b || w == 0) return this;
            if (w == 1) return b;
            return new Profile(mix(scaleY, b.scaleY, w), mix(scaleZ, b.scaleZ, w),
                    mix(taper, b.taper, w), mix(angle, b.angle, w), mix(perturbation, b.perturbation, w),
                    mix(fresnel, b.fresnel, w), mix(brightness, b.brightness, w), mix(mipBias, b.mipBias, w),
                    mix(glarePower, b.glarePower, w), mix(threshold, b.threshold, w),
                    mix(middleSize, b.middleSize, w), mix(glare, b.glare, w),
                    mix(farFocus, b.farFocus, w), mix(focusWidth, b.focusWidth, w),
                    mix(blurRed, b.blurRed, w), mix(blurGreen, b.blurGreen, w), mix(blurBlue, b.blurBlue, w),
                    mix(exposure, b.exposure, w), mix(white, b.white, w), mix(glareLevel, b.glareLevel, w));
        }
    }
    private static final Profile NIGHT = new Profile(1.2f, 3f, -1.83395f, 10, .1f,
            .52f, .9f, 1.75802f, .5f, .699812f, .0536233f, .159705f, 12.8327f, 4.09678f,
            1.1f, 1.36f, 1.5f, 1.41f, .999878f, 1.33f);
    private static final Profile DAWN = new Profile(1.27473f, 2.88939f, -1.34164f, 18.1208f, .1f,
            .463044f, 1.12108f, 1.86511f, .5f, .8f, .0536233f, .180536f, 12.0064f, 4.02735f,
            1.23638f, 1.43047f, 1.55683f, 1.1f, .999878f, 1.5f);
    private static final Profile DAY = new Profile(1.27579f, 2.88782f, -1.33509f, 18.1208f, .0998587f,
            .638971f, .701917f, 1.86707f, .557478f, .738857f, .0464771f, .201367f, 12.2008f, 4.02735f,
            1.23888f, 1.43176f, 1.55787f, 1.05f, .899181f, 1.10245f);
    private static final Profile DUSK = new Profile(1.2f, 3f, -1.83395f, 18.1208f, .1f,
            .501002f, 1.06f, 1.75802f, .5f, .8f, .0464771f, .187480f, 12.6869f, 4.02735f,
            1.1f, 1.36f, 1.5f, 1.2f, .999878f, 1.1f);
    private static final float[] TIMES = {0, .041667f, .208333f, .291667f, .458333f,
            .541667f, .708333f, .791667f, .958333f, 1};
    private static final Profile[] PROFILES = {NIGHT, NIGHT, DAWN, DAWN, DAY, DAY, DUSK, DUSK, NIGHT, NIGHT};
    private final Calendar calendar = Calendar.getInstance();
    final float[] layers = new float[4];
    final float[] particleOptics = new float[4];
    int opticsRevision;
    float dayTime, nightTime, monthTime, nightDayBlend;
    float waveScaleY, waveScaleZ, waveTaper, waveAngle, wavePerturbation, waveGlarePower;
    float waveExposure, waveWhite, waveGlareLevel;
    private Profile from, to;
    private float fraction;

    void update(long millis, TimeZone zone, int colourMonth, int timeMode) {
        update(millis, zone, colourMonth, timeMode, false);
    }

    static float seasonalMonth(Calendar calendar) {
        int month = calendar.get(Calendar.MONTH);
        int day = calendar.get(Calendar.DAY_OF_MONTH) - 1;
        // The original uses a 28-day February table and repeats its final
        // colour blend on leap day. March starts normally on March 1.
        if (month == 1 && day == 28) day = 27;
        return month + (float) day / DAYS[month];
    }

    void update(long millis, TimeZone zone, int colourMonth, int timeMode, boolean consecutive) {
        calendar.setTimeZone(zone);
        calendar.setTimeInMillis(millis);
        float m = colourMonth >= 1 && colourMonth <= 12 ? colourMonth - 1 : seasonalMonth(calendar);
        int month = (int) m;
        float t = (calendar.get(Calendar.HOUR_OF_DAY) * 3600
                + calendar.get(Calendar.MINUTE) * 60 + calendar.get(Calendar.SECOND)) / 86400f;
        if (timeMode == 1) t = .5f;
        else if (timeMode == 2) t = 0;
        updateProfile(t, consecutive && timeMode == 0);
        float t2 = t * t, t3 = t2 * t;
        // The vector reduction adds the two Hermite tangents first.
        float q = (-2 * t3 + 3 * t2) + ((t3 - 2 * t2 + t) * 2.68038010597229f
                + (t3 - t2) * 2.68038010597229f);
        float night = t - .5f;
        if (night < 0) night += 1;
        float rise = smooth(0, .21525458991527557f, t);
        float fall = 1 - smooth(.7707499861717224f, .8471333384513855f, t);
        layers[0] = month;
        layers[1] = (month + 1) % 12;
        layers[2] = month + 12;
        layers[3] = (month + 1) % 12 + 12;
        dayTime = q * 2400;
        nightTime = night * 2400;
        monthTime = (m - month) * 30;
        nightDayBlend = (float) (1 + (double) (rise * fall - 1) * .4999470114707947f);
    }

    private void updateProfile(float time, boolean consecutive) {
        int end = 1;
        while (time > TIMES[end]) end++;
        Profile a = PROFILES[end - 1], b = PROFILES[end];
        // Mode 2 eases all four clock ramps. Resolve each target just once per second.
        float weight = a == b ? 0 : smooth(TIMES[end - 1], TIMES[end], time);
        Profile target = a.toward(b, weight);
        Profile start = consecutive && to != null ? to : target;
        if (from == start && to == target) return;
        from = start;
        to = target;
        fraction = -1;
        sampleProfile(0);
    }

    // The clock controller also eases between successive one-second targets.
    // The calendar and the sky have their own timing.
    boolean sampleProfile(int millisIntoSecond) {
        Profile a = from, b = to;
        float weight = a == b ? 1 : smooth(0, 1000, millisIntoSecond);
        if (fraction == weight) return a != b;
        fraction = weight;
        waveScaleY = mix(a.scaleY, b.scaleY, weight);
        waveScaleZ = mix(a.scaleZ, b.scaleZ, weight);
        waveTaper = mix(a.taper, b.taper, weight);
        waveAngle = mix(a.angle, b.angle, weight);
        wavePerturbation = mix(a.perturbation, b.perturbation, weight);
        waveGlarePower = mix(a.glarePower, b.glarePower, weight);
        waveExposure = mix(a.exposure, b.exposure, weight);
        waveWhite = mix(a.white, b.white, weight);
        waveGlareLevel = mix(a.glareLevel, b.glareLevel, weight);
        particleOptics[0] = mix(a.middleSize, b.middleSize, weight);
        particleOptics[1] = mix(a.glare, b.glare, weight);
        particleOptics[2] = mix(a.farFocus, b.farFocus, weight);
        particleOptics[3] = mix(a.focusWidth, b.focusWidth, weight);
        opticsRevision++;
        return a != b;
    }

    // Settled Purple uses the same three LINE1 material parameters as daytime Home.
    float waveFresnel(float music) {
        return mix(mix(from.fresnel, to.fresnel, fraction), DAY.fresnel, music);
    }

    float waveBrightness(float music) {
        return mix(mix(from.brightness, to.brightness, fraction), DAY.brightness, music);
    }

    float waveMipBias(float music) {
        return mix(mix(from.mipBias, to.mipBias, fraction), DAY.mipBias, music);
    }

    float waveBlurRed(float music) {
        return mix(mix(from.blurRed, to.blurRed, fraction), 2f, music);
    }

    float waveBlurGreen(float music) {
        return mix(mix(from.blurGreen, to.blurGreen, fraction), 2.2f, music);
    }

    float waveBlurBlue(float music) {
        return mix(mix(from.blurBlue, to.blurBlue, fraction), 2.5f, music);
    }

    float waveThreshold(float music) {
        return mix(mix(from.threshold, to.threshold, fraction), .260814f, music);
    }

    private static float mix(float a, float b, float weight) {
        return weight == 1 ? b : (float) (a + (double) (b - a) * weight);
    }

    private static float smooth(float a, float b, float value) {
        float x = Math.max(0, Math.min(1, (value - a) / (b - a)));
        return x * x * (3 - 2 * x);
    }
}
