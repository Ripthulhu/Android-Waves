// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.hardware.Sensor;
import java.util.ArrayDeque;

public final class ControllerSensorsCheck {
    private static final float G = 9.80665f;

    public static void main(String[] args) {
        assert ControllerSensors.discover(null) == null;
        ArrayDeque<Runnable> worker = new ArrayDeque<>();
        ControllerSensors sensors = new ControllerSensors(null, worker::add);
        // Suspend the worker through a reconnect and focus loss. Both queued
        // registrations must be abandoned before touching the sensor manager.
        ControllerSensors.Device first = new ControllerSensors.Device(42, true, null, null);
        sensors.setDevice(first);
        sensors.setDevice(first);
        assert worker.size() == 1;
        sensors.setDevice(new ControllerSensors.Device(42, true, null, null));
        assert worker.size() == 3;
        sensors.stop();
        sensors.stop();
        assert worker.size() == 4;
        while (!worker.isEmpty()) worker.remove().run();
        assert sensors.samples(1, null) == null && sensors.tiltX() == 0 && sensors.tiltY() == 0;

        ControllerSensors.Stream sony = new ControllerSensors.Stream(true);
        ControllerSensors.Stream android = new ControllerSensors.Stream(false);
        long now = 12_345_000_000L;
        sony.packet(Sensor.TYPE_ACCELEROMETER, 0, Float.NaN, 0, now);
        sony.packet(Sensor.TYPE_ACCELEROMETER, 0, 0, 0, now);
        assert sony.samples(now, null) == null;
        for (int i = 0; i <= 50; i++) {
            now += 10_000_000L;
            float right = i == 0 ? 0 : -3, away = i == 0 ? 0 : -2;
            sony.packet(Sensor.TYPE_ACCELEROMETER, right, G, -away, now);
            android.packet(Sensor.TYPE_ACCELEROMETER, right, away, G, now);
            sony.packet(Sensor.TYPE_GYROSCOPE, 0, .35f, -.8f, now);
            android.packet(Sensor.TYPE_GYROSCOPE, 0, -.8f, .35f, now);
            sony.tilt.sample(now);
            android.tilt.sample(now);
            if (i == 0) {
                assert sony.samples(now - 1, null) == null;
                assert sony.tilt.tiltX() == 0 && sony.tilt.tiltY() == 0;
            }
            PadSamples a = sony.samples(now, null), b = android.samples(now, null);
            assert a.sample(now) && b.sample(now);
            assert a.x == b.x && a.y == b.y && a.z == b.z && a.g == b.g;
            assert a.g > 0;
            assert sony.tilt.tiltX() == android.tilt.tiltX() && sony.tilt.tiltY() == android.tilt.tiltY();
        }
        assert sony.tilt.tiltX() < -.3f && sony.tilt.tiltY() < -.2f;
        // A late packet cannot change the yaw or shake that was already sampled.
        sony.packet(Sensor.TYPE_ACCELEROMETER, 4, 0, 0, now - 1);
        assert sony.samples(now, null).sample(now) && sony.samples(now, null).x > 0;
        assert sony.samples(now + 500_000_001L, null) == null;
        ControllerSensors.Stream replacement = new ControllerSensors.Stream(false);
        replacement.packet(Sensor.TYPE_ACCELEROMETER, 0, G, 0, now);
        sony.packet(Sensor.TYPE_ACCELEROMETER, G, 0, 0, now + 1);
        assert replacement.samples(now + 1, null).sample(now + 1);
        assert replacement.samples(now, null).y < -.2f && replacement.samples(now, null).x == 1f / 512;
        simultaneous();
        phoneStrength();
        System.out.println("Controller sensor checks passed");
    }

    private static void simultaneous() {
        long t = 1_000_000_000L, tick = 16_666_667L;
        ControllerSensors.Stream pad = new ControllerSensors.Stream(true);
        PadSamples phone = new PadSamples();
        phone.start(0, t);
        assert pad.samples(t, phone) == null;
        pad.packet(Sensor.TYPE_ACCELEROMETER, 0, G, 0, t);
        PadSamples single = pad.samples(t, null), both = pad.samples(t, phone);
        assert both != single && both.sample(t);
        float x = both.x, y = both.y, z = both.z;
        // Phone starts upright, pad lies flat. Attaching must not stir anything.
        phone.acceleration(0, G, 0, t += tick);
        assert both == pad.samples(t, phone) && both.sample(t);
        assert both.x == x && both.y == y && both.z == z;
        // Two ticks in a single frame, first shaking the phone, then the pad.
        phone.acceleration(G, G, 0, t + tick);
        phone.gyro(-1, t + tick);
        pad.packet(Sensor.TYPE_ACCELEROMETER, -G, G, 0, t + 2*tick);
        pad.packet(Sensor.TYPE_GYROSCOPE, 0, 2, 0, t + 2*tick);
        assert both.sample(t += tick) && both.x == x - 113f/512 && both.g < 0;
        assert both.sample(t += tick) && both.x == x && both.g > 0;
        assert both.y == y && both.z == z;
        // Simultaneous identical impulses should count once.
        phone.acceleration(0, G, 0, t += tick);
        pad.packet(Sensor.TYPE_ACCELEROMETER, -2*G, G, 0, t);
        float yaw = (float) Math.PI / 2;
        phone.gyro(yaw, t);
        pad.packet(Sensor.TYPE_GYROSCOPE, 0, yaw, 0, t);
        assert both.sample(t) && both.x == x + 113f/512 && both.g == 124f/512;
        phone.gyro(-yaw, t += tick);
        assert both.sample(t) && both.g == 1f/512;
        // Restart in a new rotation, then lose and regain phone samples.
        phone.start(1, t += tick);
        phone.acceleration(0, G, 0, t);
        assert both.sample(t) && both.x == x + 113f/512;
        t += 510_000_000L;
        pad.packet(Sensor.TYPE_ACCELEROMETER, -2*G, G, 0, t);
        assert both.sample(t);
        phone.acceleration(0, 0, G, t += tick);
        assert both.sample(t) && both.x == x + 113f/512 && both.y == y && both.z == z;
        assert pad.samples(t, null) == single;
        assert pad.samples(t, phone) != both;
        assert pad.samples(t + 500_000_001L, phone) == null;
    }

    private static void phoneStrength() {
        long t = 1_000_000_000L, tick = 16_666_667L;
        ControllerSensors.Stream pad = new ControllerSensors.Stream(true);
        pad.packet(Sensor.TYPE_ACCELEROMETER, 0, G, 0, t);
        PadSamples phone = new PadSamples();
        phone.start(0, t);
        phone.acceleration(0, 0, G, t);
        assert phone.workerStrength(.25f) == .25f && pad.samples(t, null).workerStrength(.25f) == 1;
        PadSamples both = pad.samples(t, phone);
        assert both.workerStrength(.25f) == 1 && both.sample(t);
        float x = both.x, yaw = (float) Math.PI / 2;
        phone.acceleration(-G, 0, G, t += tick);
        phone.gyro(yaw, t);
        assert both.sample(t) && both.x == x + 113f/2048 && both.g == (1 + 123 * .25f)/512;
        // Half a g on the controller wins over a full g on the phone at 25%.
        phone.acceleration(0, 0, G, t += tick);
        pad.packet(Sensor.TYPE_ACCELEROMETER, -.5f*G, G, 0, t);
        pad.packet(Sensor.TYPE_GYROSCOPE, 0, -yaw, 0, t);
        assert both.sample(t) && both.x == x + 113f/2048 + 56f/512 && both.g < 0;
    }
}
