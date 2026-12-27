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
                           float middleSize, float glare, float farFocus, float focusWidth) {}
    private static final Profile NIGHT = new Profile(1.2f, 3f, -1.83395f, 10, .1f,
            .52f, .9f, 1.75802f, .5f, .699812f, .0536233f, .159705f, 12.8327f, 4.09678f);
    private static final Profile DAWN = new Profile(1.27473f, 2.88939f, -1.34164f, 18.1208f, .1f,
            .463044f, 1.12108f, 1.86511f, .5f, .8f, .0536233f, .180536f, 12.0064f, 4.02735f);
    private static final Profile DAY = new Profile(1.27579f, 2.88782f, -1.33509f, 18.1208f, .0998587f,
            .638971f, .701917f, 1.86707f, .557478f, .738857f, .0464771f, .201367f, 12.2008f, 4.02735f);
    private static final Profile DUSK = new Profile(1.2f, 3f, -1.83395f, 18.1208f, .1f,
            .501002f, 1.06f, 1.75802f, .5f, .8f, .0464771f, .187480f, 12.6869f, 4.02735f);
    private static final float[] TIMES = {0, .041667f, .208333f, .291667f, .458333f,
            .541667f, .708333f, .791667f, .958333f, 1};
    private static final Profile[] PROFILES = {NIGHT, NIGHT, DAWN, DAWN, DAY, DAY, DUSK, DUSK, NIGHT, NIGHT};
    private final Calendar calendar = Calendar.getInstance();
    final float[] layers = new float[4];
    final float[] particleOptics = new float[4];
    int opticsRevision;
    float dayTime, nightTime, monthTime, nightDayBlend;
    float waveScaleY, waveScaleZ, waveTaper, waveAngle, wavePerturbation, waveGlarePower;
    private Profile from, to;
    private float fraction;

    void update(long millis, TimeZone zone, int colourMonth, int timeMode) {
        calendar.setTimeZone(zone);
        calendar.setTimeInMillis(millis);
        int month = calendar.get(Calendar.MONTH);
        int day = calendar.get(Calendar.DAY_OF_MONTH) - 1;
        // The original uses a 28-day February table and repeats its final
        // colour blend on leap day. March starts normally on March 1.
        if (month == 1 && day == 28) day = 27;
        float m = month + (float) day / DAYS[month];
        if (colourMonth >= 1 && colourMonth <= 12) m = colourMonth - 1;
        month = (int) m;
        float t = (calendar.get(Calendar.HOUR_OF_DAY) * 3600
                + calendar.get(Calendar.MINUTE) * 60 + calendar.get(Calendar.SECOND)) / 86400f;
        if (timeMode == 1) t = .5f;
        else if (timeMode == 2) t = 0;
        updateProfile(t);
        float t2 = t * t, t3 = t2 * t;
        float q = (-2 * t3 + 3 * t2) + (t3 - 2 * t2 + t) * 2.68038010597229f
                + (t3 - t2) * 2.68038010597229f;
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
        nightDayBlend = 1 + (rise * fall - 1) * .4999470114707947f;
    }

    private void updateProfile(float time) {
        int end = 1;
        while (time > TIMES[end]) end++;
        Profile a = PROFILES[end - 1], b = PROFILES[end];
        // Two evening captures agree with smoothstep for both the ribbon and the sparkles.
        float weight = a == b ? 0 : smooth(TIMES[end - 1], TIMES[end], time);
        if (a == from && b == to && fraction == weight) return;
        from = a;
        to = b;
        fraction = weight;
        waveScaleY = mix(a.scaleY, b.scaleY, weight);
        waveScaleZ = mix(a.scaleZ, b.scaleZ, weight);
        waveTaper = mix(a.taper, b.taper, weight);
        waveAngle = mix(a.angle, b.angle, weight);
        wavePerturbation = mix(a.perturbation, b.perturbation, weight);
        waveGlarePower = mix(a.glarePower, b.glarePower, weight);
        particleOptics[0] = mix(a.middleSize, b.middleSize, weight);
        particleOptics[1] = mix(a.glare, b.glare, weight);
        particleOptics[2] = mix(a.farFocus, b.farFocus, weight);
        particleOptics[3] = mix(a.focusWidth, b.focusWidth, weight);
        opticsRevision++;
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

    float waveThreshold(float music) {
        return mix(mix(from.threshold, to.threshold, fraction), .260814f, music);
    }

    private static float mix(float a, float b, float weight) {
        return weight == 1 ? b : a + (b - a) * weight;
    }

    private static float smooth(float a, float b, float value) {
        float x = Math.max(0, Math.min(1, (value - a) / (b - a)));
        return x * x * (3 - 2 * x);
    }
}
