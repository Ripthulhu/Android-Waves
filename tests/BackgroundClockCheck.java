package org.lgxmb.wallpaper;

import java.time.Instant;
import java.util.TimeZone;

public final class BackgroundClockCheck {
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");
    private static long time(String value) { return Instant.parse(value).toEpochMilli(); }
    private static void near(float actual, float expected) {
        near(actual, expected, .001f);
    }
    private static void near(float actual, float expected, float tolerance) {
        if (!(Math.abs(actual - expected) <= tolerance)) throw new AssertionError(actual + " != " + expected);
    }
    private static void material(BackgroundClock clock, float fresnel, float brightness, float bias) {
        near(clock.waveFresnel(0), fresnel, .00002f);
        near(clock.waveBrightness(0), brightness, .00002f);
        near(clock.waveMipBias(0), bias, .00002f);
        // The music transition starts from the active Home preset, ending on settled Purple.
        near(clock.waveFresnel(.25f), .75f * fresnel + .25f * .638971f, .00002f);
        near(clock.waveBrightness(.25f), .75f * brightness + .25f * .701917f, .00002f);
        near(clock.waveMipBias(.25f), .75f * bias + .25f * 1.86707f, .00002f);
        assert clock.waveFresnel(1) == .638971f;
        assert clock.waveBrightness(1) == .701917f;
        assert clock.waveMipBias(1) == 1.86707f;
        assert clock.waveThreshold(1) == .260814f;
    }

    public static void main(String[] args) {
        BackgroundClock clock = new BackgroundClock(), other = new BackgroundClock();
        clock.update(time("2026-11-11T12:00:00Z"), UTC, 0, 0);
        assert clock.layers[0] == 10 && clock.layers[2] == 22;
        near(clock.dayTime, 1200); near(clock.nightTime, 0); near(clock.nightDayBlend, 1);
        near(clock.particleOptics[0], .0464771f);
        near(clock.particleOptics[1], .201367f);
        material(clock, .638971f, .701917f, 1.86707f);
        assert clock.waveScaleY == 1.27579f && clock.waveScaleZ == 2.88782f;
        assert clock.waveTaper == -1.33509f && clock.wavePerturbation == .0998587f;
        assert clock.waveAngle == 18.1208f && clock.waveGlarePower == .557478f;
        near(clock.waveThreshold(0), .738857f, .000001f);
        int revision = clock.opticsRevision;
        clock.update(time("2026-11-11T12:15:00Z"), UTC, 0, 0);
        assert revision == clock.opticsRevision : "Stable optics need no new uniform upload";
        clock.update(time("2026-11-28T18:00:00Z"), UTC, 0, 0);
        material(clock, .501002f, 1.06f, 1.75802f);
        assert clock.waveScaleY == 1.2f && clock.waveScaleZ == 3 && clock.waveTaper == -1.83395f;
        assert clock.waveAngle == 18.1208f && clock.waveGlarePower == .5f;
        // November's retained Home scene and September draw 1371 imply different
        // dusk-to-night weights. The local times come from the background clock.
        clock.update(time("2026-11-28T19:42:23Z"), UTC, 0, 0);
        material(clock, .5025685f, 1.0468069f, 1.75802f);
        near(clock.waveAngle, 17.451207f);
        near(clock.particleOptics[0], .0470663f, .000001f);
        near(clock.particleOptics[1], .1851898f, .000003f);
        near(clock.particleOptics[2], 12.6989222f, .00002f);
        near(clock.particleOptics[3], 4.0330749f, .00001f);
        clock.update(time("2026-09-16T22:01:36Z"), UTC, 0, 0);
        near(clock.waveThreshold(0), .7147255f, .00001f);
        material(clock, .517172f, .9238167f, 1.75802f);
        near(clock.particleOptics[0], .05255947f, .000001f);
        near(clock.particleOptics[1], .16383976f, .000003f);
        near(clock.particleOptics[2], 12.810995f, .00002f);
        near(clock.particleOptics[3], 4.086443f, .00001f);
        clock.update(time("2026-11-11T19:19:48Z"), UTC, 0, 2);
        near(clock.particleOptics[3], 4.09678f);
        material(clock, .52f, .9f, 1.75802f);
        assert clock.waveAngle == 10 && clock.wavePerturbation == .1f;
        // Dawn has its own geometry and material. A quarter through either
        // four-hour ramp the smoothstep weight is 0.15625.
        clock.update(time("2026-11-11T02:00:00Z"), UTC, 0, 0);
        near(clock.waveAngle, 10 + 8.1208f * .15625f);
        near(clock.waveFresnel(0), .52f + (.463044f - .52f) * .15625f, .00001f);
        clock.update(time("2026-11-11T06:00:00Z"), UTC, 0, 0);
        near(clock.particleOptics[2], 12.0064f);
        material(clock, .463044f, 1.12108f, 1.86511f);
        assert clock.waveScaleY == 1.27473f && clock.waveScaleZ == 2.88939f && clock.waveTaper == -1.34164f;
        clock.update(time("2026-11-11T08:00:00Z"), UTC, 0, 0);
        near(clock.waveBrightness(0), 1.12108f + (.701917f - 1.12108f) * .15625f, .00001f);
        near(clock.waveGlarePower, .5f + .057478f * .15625f, .00001f);

        clock.update(time("2026-03-01T00:30:00Z"), TimeZone.getTimeZone("America/New_York"), 0, 0);
        assert clock.layers[0] == 1 : "Season follows the local date, not UTC";
        clock.update(time("2026-03-01T00:30:00Z"), TimeZone.getTimeZone("Asia/Tokyo"), 0, 0);
        assert clock.layers[0] == 2 && clock.monthTime == 0;

        clock.update(time("2028-02-28T12:00:00Z"), UTC, 0, 0);
        float february = clock.monthTime;
        clock.update(time("2028-02-29T12:00:00Z"), UTC, 0, 0);
        assert clock.monthTime == february : "Match the PS3's leap-day colour rule";
        clock.update(time("2028-03-01T12:00:00Z"), UTC, 0, 0);
        assert clock.layers[0] == 2 && clock.monthTime == 0;

        clock.update(time("2026-03-29T01:30:00Z"), TimeZone.getTimeZone("Europe/Amsterdam"), 0, 0);
        other.update(time("2026-03-29T03:30:00Z"), UTC, 0, 0);
        near(clock.dayTime, other.dayTime); near(clock.nightDayBlend, other.nightDayBlend);

        clock.update(time("2026-01-01T00:00:00Z"), UTC, 9, 1);
        assert clock.layers[0] == 8 && clock.layers[1] == 9 && clock.monthTime == 0;
        near(clock.dayTime, 1200); near(clock.nightTime, 0); near(clock.nightDayBlend, 1);
        material(clock, .638971f, .701917f, 1.86707f);
        clock.update(time("2026-07-19T13:00:00Z"), UTC, 12, 2);
        assert clock.layers[0] == 11 && clock.layers[1] == 0 && clock.layers[3] == 12;
        near(clock.dayTime, 0); near(clock.nightTime, 1200); near(clock.nightDayBlend, .50005299f);
        material(clock, .52f, .9f, 1.75802f);
        clock.update(time("2026-07-19T13:00:00Z"), UTC, 12, 0);
        assert clock.dayTime != 0 : "A fixed colour can still follow the clock";
        clock.update(time("2026-12-31T23:59:59Z"), UTC, 0, 0);
        assert clock.layers[0] == 11 && clock.layers[1] == 0;
        assert Float.isFinite(clock.dayTime) && Float.isFinite(clock.nightDayBlend);
        System.out.println("Background calendar checks passed");
    }
}
