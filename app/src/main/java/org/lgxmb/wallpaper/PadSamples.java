// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** Phone held face up like a controller: screen right is pad X, screen normal is pad Y. */
final class PadSamples {
    private static final int SIZE = 32;
    private static final long MAX_AGE = 500_000_000L;
    private final long[] accelerationTimes = new long[SIZE], gyroTimes = new long[SIZE];
    private final float[] xs = new float[SIZE], ys = new float[SIZE], zs = new float[SIZE], gs = new float[SIZE];
    private int accelerationIndex, gyroIndex, rotation;
    private long started;
    private boolean havePacket;
    float x, y, z, g;
    private final PadSamples controller;
    final PadSamples phone;
    private final boolean phoneOnly;
    private float phoneStrength = 1;

    PadSamples() { this(true); }

    static PadSamples forController() { return new PadSamples(false); }

    private PadSamples(boolean phoneOnly) {
        this.phoneOnly = phoneOnly;
        controller = phone = null;
    }

    PadSamples(PadSamples controller, PadSamples phone) {
        this.controller = controller;
        this.phone = phone;
        phoneOnly = false;
    }

    // Keep the original gain after shake detection for the phone alone. In a
    // mixed stream scale only phone motion before choosing the stronger input.
    float workerStrength(float phoneStrength) {
        this.phoneStrength = phoneStrength;
        return phoneOnly ? phoneStrength : 1;
    }

    void start(int rotation, long started) {
        this.rotation = rotation;
        this.started = started;
        havePacket = false;
        java.util.Arrays.fill(accelerationTimes, 0);
        java.util.Arrays.fill(gyroTimes, 0);
        accelerationIndex = gyroIndex = 0;
    }

    // RPCS3 e13ee157 SDL conversion, then custom_render_plugin 0x8c3c0.
    private static float channel(float counts) {
        int raw = (int) Math.max(0, Math.min(1023, counts + 512));
        return (raw - 511) / 512f;
    }

    void acceleration(float ax, float ay, float az, long time) {
        if (time < started || time <= accelerationTimes[accelerationIndex]
                || !Float.isFinite(ax) || !Float.isFinite(ay) || !Float.isFinite(az)) return;
        float right = rotation == 1 ? ay : rotation == 2 ? -ax : rotation == 3 ? -ay : ax;
        float up = rotation == 1 ? -ax : rotation == 2 ? -ay : rotation == 3 ? ax : ay;
        int i = (accelerationIndex + 1) % SIZE;
        xs[i] = channel(-right / 9.80665f * 113);
        ys[i] = channel(-az / 9.80665f * 113);
        zs[i] = channel(up / 9.80665f * 113);
        accelerationTimes[i] = time;
        accelerationIndex = i;
    }

    void gyro(float yaw, long time) {
        if (time < started || time <= gyroTimes[gyroIndex] || !Float.isFinite(yaw)) return;
        gyroIndex = (gyroIndex + 1) % SIZE;
        gs[gyroIndex] = channel((float) Math.toDegrees(yaw) * (123f / 90f));
        gyroTimes[gyroIndex] = time;
    }

    private static int at(long[] times, int newest, long time) {
        for (int n = 0; n < SIZE; n++) {
            int i = (newest - n + SIZE) % SIZE;
            if (times[i] == 0 || time - times[i] > MAX_AGE) break;
            if (times[i] <= time) return i;
        }
        return -1;
    }

    // Sample again for each 60 Hz particle update, including the two ticks of a 30 fps frame.
    boolean sample(long time) {
        if (controller != null) return sampleBoth(time);
        int i = at(accelerationTimes, accelerationIndex, time);
        if (i < 0) {
            havePacket = false;
            return false;
        }
        // The original callback ignores all four channels of packets with raw X zero.
        if (xs[i] == -511 / 512f) return havePacket;
        havePacket = true;
        x = xs[i]; y = ys[i]; z = zs[i];
        int j = at(gyroTimes, gyroIndex, time);
        g = j < 0 ? channel(0) : gs[j];
        return true;
    }

    // Gravity can point in entirely different directions on a phone and a pad.
    // Shake reads successive differences, so follow the stronger motion per
    // tick without ever splicing the two absolute poses or summing a shake.
    private boolean sampleBoth(long time) {
        float cx = controller.x, cy = controller.y, cz = controller.z;
        float px = phone.x, py = phone.y, pz = phone.z;
        boolean hadController = controller.havePacket, hadPhone = phone.havePacket;
        boolean padLive = controller.sample(time), phoneLive = phone.sample(time);
        if (!padLive && !phoneLive) {
            havePacket = false;
            return false;
        }
        if (!havePacket) {
            PadSamples initial = padLive ? controller : phone;
            x = initial.x; y = initial.y; z = initial.z;
            havePacket = true;
        } else {
            if (padLive && hadController) {
                cx = controller.x - cx; cy = controller.y - cy; cz = controller.z - cz;
            } else cx = cy = cz = 0;
            if (phoneLive && hadPhone) {
                px = (phone.x - px) * phoneStrength;
                py = (phone.y - py) * phoneStrength;
                pz = (phone.z - pz) * phoneStrength;
            } else px = py = pz = 0;
            if (cx * cx + cy * cy + cz * cz >= px * px + py * py + pz * pz) {
                x += cx; y += cy; z += cz;
            } else {
                x += px; y += py; z += pz;
            }
        }
        // Yaw rates have a common zero. Keep the stronger rate per direction,
        // cancelling opposite turns smoothly instead of flipping between them.
        float zero = channel(0);
        float cg = padLive ? controller.g - zero : 0;
        float pg = phoneLive ? (phone.g - zero) * phoneStrength : 0;
        g = zero + Math.max(0, Math.max(cg, pg)) + Math.min(0, Math.min(cg, pg));
        return true;
    }
}
