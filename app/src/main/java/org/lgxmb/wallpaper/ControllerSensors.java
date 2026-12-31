// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Handler;
import android.util.Log;
import android.view.InputDevice;
import java.util.concurrent.Executor;

/** Sensor service calls run on the serial worker. Only the render handler reads or writes samples. */
final class ControllerSensors {
    private static final String TAG = "ControllerSensors";
    private final Handler handler;
    private final Executor worker;
    private Device device;
    private volatile Stream stream;
    private SensorManager manager; // Worker only.

    ControllerSensors(Handler handler, Executor worker) {
        this.handler = handler;
        this.worker = worker;
    }

    record Device(int id, boolean sony, SensorManager sensors, Sensor accel) {}

    static Device discover(InputDevice device) {
        if (device == null || Build.VERSION.SDK_INT < 31) return null;
        try {
            SensorManager sensors = device.getSensorManager();
            Sensor accel = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            return accel == null ? null : new Device(device.getId(), device.getVendorId() == 0x054c, sensors, accel);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    void setDevice(Device device) {
        // Android can recycle the previous pad's numeric ID after reconnect.
        if (this.device == device) return;
        stop();
        if (device == null) return;
        this.device = device;
        Stream next = new Stream(device.sony);
        stream = next;
        worker.execute(() -> register(device, next));
    }

    private void register(Device device, Stream next) {
        if (stream != next) return;
        try {
            if (!device.sensors.registerListener(next, device.accel, 10_000, handler)) return;
            manager = device.sensors;
            if (stream != next) return;
            Sensor gyro = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
            if (gyro != null) manager.registerListener(next, gyro, 10_000, handler);
        } catch (RuntimeException unavailable) {
            // A disconnect can race discovery. Accelerometer-only input is still useful.
            Log.w(TAG, "Controller sensor unavailable", unavailable);
        }
    }

    void stop() {
        device = null;
        Stream previous = stream;
        if (previous == null) return;
        // Drop its samples now. Unregister after any in-flight registration returns.
        stream = null;
        worker.execute(() -> unregister(previous));
    }

    private void unregister(Stream previous) {
        if (manager == null) return;
        try {
            manager.unregisterListener(previous);
        } catch (RuntimeException disconnected) {
            Log.w(TAG, "Controller sensor disconnected", disconnected);
        }
        manager = null;
    }

    PadSamples samples(long sensorTimeNs, PadSamples phone) {
        return stream == null ? null : stream.samples(sensorTimeNs, phone);
    }

    void sample(long sensorTimeNs) {
        if (stream != null) stream.tilt.sample(sensorTimeNs);
    }

    float tiltX() { return stream == null ? 0 : stream.tilt.tiltX(); }
    float tiltY() { return stream == null ? 0 : stream.tilt.tiltY(); }

    // One listener per binding so queued events from a removed pad can never
    // change the replacement's resting pose or inject an old shake.
    static final class Stream implements SensorEventListener {
        final PhoneMotion tilt = new PhoneMotion(true);
        private final PadSamples pad = PadSamples.forController();
        private PadSamples combined;
        private final boolean sony;
        private boolean yUp;
        private long firstNs, lastNs;

        Stream(boolean sony) { this.sony = sony; }

        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

        @Override public void onSensorChanged(SensorEvent event) {
            // Android timestamps input sensors in the same elapsed-realtime
            // domain as the phone sensors. Never rotate a pad with the display.
            float[] v = event.values;
            if (v.length >= 3) packet(event.sensor.getType(), v[0], v[1], v[2], event.timestamp);
        }

        void packet(int type, float x, float y, float z, long ns) {
            if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)) return;
            if (type == Sensor.TYPE_GYROSCOPE) {
                if (firstNs != 0) pad.gyro(yUp ? y : z, ns);
                return;
            }
            if (type != Sensor.TYPE_ACCELEROMETER || ns <= lastNs) return;
            if (firstNs == 0) {
                if (x * x + y * y + z * z < .01f) return;
                // AOSP's DualShock/DualSense layouts pass through right, up,
                // toward the player. Other drivers can expose Android's Z-up
                // convention. Choose once at rest so steering never swaps axes.
                yUp = sony || y > Math.abs(z);
                firstNs = ns;
                tilt.start(0, ns);
                pad.start(0, ns);
            }
            lastNs = ns;
            float away = yUp ? -z : y;
            float up = yUp ? y : z;
            tilt.accelerometer(x, away, up, ns, true, false);
            pad.acceleration(x, away, up, ns);
        }

        PadSamples samples(long ns, PadSamples phone) {
            boolean live = firstNs != 0 && ns >= firstNs && ns - lastNs <= 500_000_000L;
            if (!live || phone == null) {
                combined = null;
                return live ? pad : null;
            }
            if (combined == null || combined.phone != phone) combined = new PadSamples(pad, phone);
            return combined;
        }
    }
}
