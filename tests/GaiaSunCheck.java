// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.time.Instant;

public final class GaiaSunCheck {
    public static void main(String[] args) {
        GaiaSun sun = new GaiaSun();
        // USNO Celestial Navigation Data API, Sun entries (east longitude = negative Greenwich hour angle).
        // https://aa.usno.navy.mil/data/celnav
        position(sun, "2025-03-20T12:00:00Z", 1.840133, .048842);
        position(sun, "2025-06-21T12:00:00Z", .464510, 23.437826);
        position(sun, "2025-12-21T00:00:00Z", 179.483853, -23.436705);
        position(sun, "2025-12-21T23:55:00Z", -179.141993, -23.437698);
        position(sun, "2025-02-11T12:00:00Z", 3.547023, -13.846429);
        position(sun, "2025-11-03T12:00:00Z", -4.108304, -15.226986);

        long noon = Instant.parse("2025-06-21T12:00:00Z").toEpochMilli();
        assert sun.update(noon);
        float noonLongitude = sun.longitude;
        assert !sun.update(noon);
        for (int minutes : new int[]{30, 360, 720}) {
            assert sun.update(noon + minutes * 60_000L);
            assert Math.abs(Math.IEEEremainder(Math.toDegrees(sun.longitude - noonLongitude)
                    + minutes * .25, 360)) < .05 : "Longitude after " + minutes + " minutes";
        }
        rotation(sun, noon + 100, noon + 600);
        rotation(sun, noon + 900, noon + 1100);
        rotation(sun, -750, -250);
        rotation(sun, -250, 250);
        long dateLine = Instant.parse("2025-03-20T00:07:32Z").toEpochMilli();
        rotation(sun, dateLine, dateLine + 999);
        assert sun.longitude > 0;
        sun.update(dateLine);
        assert sun.longitude < 0;
    }

    private static void rotation(GaiaSun sun, long start, long end) {
        sun.update(start);
        float from = sun.longitude;
        assert sun.update(end) && !sun.update(end);
        double degrees = Math.IEEEremainder(Math.toDegrees((double) sun.longitude - from), 360);
        assert Math.abs(degrees + (end - start) / 240000.0) < .00002 : "Rotation at " + start;
    }

    private static void position(GaiaSun sun, String utc, double east, double north) {
        assert sun.update(Instant.parse(utc).toEpochMilli());
        assert Math.abs(Math.toDegrees(sun.longitude) - east) < .02 : utc + " longitude";
        assert Math.abs(Math.toDegrees(sun.latitude) - north) < .02 : utc + " latitude";
    }
}
