// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** Geographic point directly under the Sun, in radians east and north. */
final class GaiaSun {
    private long lastSecond = Long.MIN_VALUE;
    private double longitudeAtSecond;
    float longitude = Float.NaN, latitude;

    boolean update(long millis) {
        long second = Math.floorDiv(millis, 1000L);
        float previousLatitude = latitude;
        if (second != lastSecond) {
            updateSecond(second);
            lastSecond = second;
        }
        // Between ephemeris samples the subsolar point continues west as Earth rotates.
        double angle = longitudeAtSecond - Math.floorMod(millis, 1000L) * (2 * Math.PI / 86400000);
        float next = (float) (angle < -Math.PI ? angle + 2 * Math.PI : angle);
        boolean changed = longitude != next || latitude != previousLatitude;
        longitude = next;
        return changed;
    }

    private void updateSecond(long second) {
        // USNO, Computing Approximate Solar Coordinates: https://aa.usno.navy.mil/faq/sun_approx
        double days = (second - 946728000L) / 86400.0; // J2000, 2000-01-01 at 12:00 UTC
        double anomaly = Math.toRadians((357.529 + .98560028 * days) % 360);
        double meanLongitude = (280.459 + .98564736 * days) % 360;
        double ecliptic = Math.toRadians(meanLongitude + 1.915 * Math.sin(anomaly) + .020 * Math.sin(2 * anomaly));
        double obliquity = Math.toRadians(23.439 - .00000036 * days);
        double sinEcliptic = Math.sin(ecliptic);
        double rightAscension = Math.toDegrees(Math.atan2(Math.cos(obliquity) * sinEcliptic, Math.cos(ecliptic)));
        latitude = (float) Math.asin(Math.sin(obliquity) * sinEcliptic);

        // Subtract the equation of time (mean longitude minus right ascension) from mean solar noon.
        double meanNoonLongitude = 180.0 - Math.floorMod(second, 86400L) / 240.0;
        longitudeAtSecond = Math.toRadians(Math.IEEEremainder(meanNoonLongitude - meanLongitude + rightAscension, 360));
    }
}
