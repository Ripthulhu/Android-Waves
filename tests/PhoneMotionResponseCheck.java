package org.lgxmb.wallpaper;

import java.nio.file.Files;
import java.nio.file.Path;
import org.json.JSONObject;

/** Phone policy checks plus a retained native rshake input/output fixture. */
public final class PhoneMotionResponseCheck {
    private static void near(double actual, double expected, double tolerance) {
        if (!Double.isFinite(actual) || Math.abs(actual - expected) > tolerance)
            throw new AssertionError(actual + " != " + expected);
    }
    private static void equal(float[] first, float[] second, int count) {
        for (int i = 0; i < count; i++)
            if (Float.floatToRawIntBits(first[i]) != Float.floatToRawIntBits(second[i]))
                throw new AssertionError("Idle changed at " + i);
    }
    private static PhoneMotionResponse ramp(int hz) {
        PhoneMotionResponse response = new PhoneMotionResponse();
        response.configure(true, .35f);
        for (int i = 1; i <= hz; i++) {
            response.setInput((float) i / hz, 0, 0);
            response.advance(1f / hz);
        }
        return response;
    }
    private static void finite(WaveSimulation wave, ParticleSimulation particles) {
        for (float value : wave.controls) assert Float.isFinite(value) && Math.abs(value) < 100;
        for (int i = 0; i < particles.instanceCount * 8; i++) assert Float.isFinite(particles.instances[i]);
    }
    private static void restartWhileStill(JSONObject reference, boolean rotate) throws Exception {
        WaveScene scene = new WaveScene();
        Object owner = new Object();
        PhoneMotion sensor = new PhoneMotion();
        scene.initialize(reference);
        scene.particles.limit = 0;
        scene.activate(owner, WaveScene.Host.WALLPAPER);
        scene.phoneMotion.configure(true, 1);
        long now = 1_000_000_000L;
        scene.advance(owner, now);
        scene.setPhoneMotion(owner, 1, 0, 0);
        for (int i = 0; i < 80; i++) scene.advance(owner, now += 100_000_000L);
        near(scene.phoneMotion.speed(), 1, 0);
        scene.startPhoneMotion(new Object(), new PhoneMotion(), 0, now);
        scene.setPhoneMotion(owner, 1, 0, 0);
        scene.advance(owner, now += 16_666_667L);
        near(scene.phoneMotion.speed(), 1, 0);
        if (!rotate) {
            scene.setVisualizer(owner, WallpaperSettings.MUSIC_GAIA);
            for (int i = 0; i < 100; i++) scene.advance(owner, now += 100_000_000L);
            scene.setVisualizer(owner, WallpaperSettings.MUSIC_OFF);
            scene.advance(owner, now += 16_666_667L);
        }
        scene.startPhoneMotion(owner, sensor, rotate ? 1 : 0, now);
        sensor.rotationVector(0, -.258819f, 0, .965926f, now);
        for (int i = 0; i < 10; i++) {
            sensor.sample(now += 16_666_667L);
            scene.setPhoneMotion(owner, sensor.tiltX(), sensor.tiltY(), sensor.shake());
            scene.advance(owner, now);
            near(scene.phoneMotion.waveX, 0, 0);
            near(scene.phoneMotion.waveY, 0, 0);
            near(scene.phoneMotion.speed(), 1, 0);
        }
        sensor.rotationVector(0, 0, 0, 1, now += 16_666_667L);
        sensor.sample(now);
        scene.setPhoneMotion(owner, sensor.tiltX(), sensor.tiltY(), sensor.shake());
        scene.advance(owner, now);
        assert scene.phoneMotion.speed() > 1 : "New motion must still reach the waves";
    }

    public static void main(String[] args) throws Exception {
        // outputs/ps3-shake-response-review-2026-09-19.md: newest sensor
        // difference 1/512, retained rshake output 0.014646874740719795.
        near(ParticleSimulation.agitation(0, 0, .001953125f), .014646874740719795, 0);
        near(ParticleSimulation.agitation(-.001953125f, 0, 0), .014646874740719795, 0);
        near(ParticleSimulation.agitation(0, 0, 0), 0, 0);

        PhoneMotionResponse response = new PhoneMotionResponse();
        response.configure(true, .35f);
        response.setInput(1, -.5f, 0);
        response.advance(1f / 60);
        assert response.waveX > 0 && response.waveY < 0;
        for (int i = 0; i < 360; i++) response.advance(1f / 60);
        near(response.waveX, 0, 0);
        near(response.waveY, 0, 0);
        assert response.speed() < 1.002f : "A held pose must settle to base speed";
        response.setInput(100, -100, 100);
        for (int i = 0; i < 120; i++) response.advance(1f / 60);
        near(response.waveX, 0, 0); near(response.waveY, 0, 0);
        near(response.waveShake, .35f, .0001);
        response.setInput(Float.NaN, 0, 0);
        response.advance(1f / 60);
        response.reset();
        near(response.waveX + response.waveY + response.waveShake, 0, 0);
        response.configure(false, 1);
        response.setInput(1, 1, 1); response.advance(.1f);
        near(response.waveX + response.waveY + response.waveShake, 0, 0);
        response.configure(true, 0);
        response.setInput(1, 1, 1); response.advance(.1f);
        near(response.waveX + response.waveY + response.waveShake, 0, 0);
        PhoneMotionResponse slow = ramp(30), fast = ramp(60);
        near(slow.waveX, fast.waveX, .003);

        // Exercise sensor filtering and scene response together: shake, then hold still.
        for (int hz : new int[]{30, 60}) {
            PhoneMotion sensor = new PhoneMotion();
            PhoneMotionResponse burst = new PhoneMotionResponse();
            burst.configure(true, 1);
            long start = 1_000_000_000L;
            sensor.start(0, start);
            sensor.gravity(0, 0, 9.81f, start);
            sensor.linearAcceleration(0, 0, 0, start);
            for (int frame = 1; frame <= hz; frame++) {
                long stamp = start + Math.round(frame * 1_000_000_000d / hz);
                sensor.linearAcceleration(frame % 2 == 0 ? 8 : -8, 0, 0, stamp);
                sensor.gravity(0, 0, 9.81f, stamp);
                sensor.sample(stamp);
                burst.setInput(sensor.tiltX(), sensor.tiltY(), sensor.shake());
                burst.advance(1f / hz);
            }
            assert burst.speed() > 1.5f && burst.speed() <= 1.75f : "Shaking must briefly accelerate the scene";
            float peak = burst.speed();
            for (int frame = 1; frame <= hz * 6; frame++) {
                long stamp = start + 1_000_000_000L + Math.round(frame * 1_000_000_000d / hz);
                sensor.linearAcceleration(0, 0, 0, stamp);
                sensor.gravity(0, 0, 9.81f, stamp);
                sensor.sample(stamp);
                burst.setInput(sensor.tiltX(), sensor.tiltY(), sensor.shake());
                burst.advance(1f / hz);
                assert burst.speed() <= peak && burst.speed() >= 1;
            }
            near(burst.speed(), 1, .0002);
            near(burst.waveShake, 0, .0002);
            burst.configure(false, 1);
            near(burst.speed(), 1, 0);
        }

        JSONObject reference = new JSONObject(Files.readString(Path.of(args[0])));
        restartWhileStill(reference, true);
        restartWhileStill(reference, false);
        WaveSimulation plain = new WaveSimulation(reference), wave = new WaveSimulation(reference);
        ParticleSimulation plainParticles = new ParticleSimulation(reference, plain);
        ParticleSimulation particles = new ParticleSimulation(reference, wave);
        response.configure(true, .35f);
        for (int frame = 0; frame < 120; frame++) {
            response.advance(1f / 60);
            wave.setPhoneMotion(response.waveX, response.waveY, response.waveShake);
            plain.advance(1f / 60); wave.advance(1f / 60);
            plainParticles.advance(1f / 60); particles.advance(1f / 60);
            equal(plain.controls, wave.controls, wave.controls.length);
            assert plainParticles.instanceCount == particles.instanceCount;
            equal(plainParticles.instances, particles.instances, particles.instanceCount * 8);
        }

        float[] band = new float[2];
        int alignedBirths = 0;
        var records = ParticleSimulation.class.getDeclaredField("state");
        records.setAccessible(true);
        double[] state = (double[]) records.get(particles);
        var step = ParticleSimulation.class.getDeclaredField("dt");
        step.setAccessible(true);
        double dtY = ((double[]) step.get(particles))[1];
        double deformationRange = 0;
        for (int frame = 0; frame < 1800; frame++) {
            // Deliberately stronger and more abrupt than filtered default phone input.
            wave.setPhoneMotion(frame % 120 < 60 ? 1 : -1, frame % 90 < 45 ? 1 : -1, 1);
            particles.advanceWithWave(1, 1, null, 0, 16_666_667, 0);
            finite(wave, particles);
            SceneProjection.waveBand(wave.controls, .2f, 2404, band);
            for (int i = 0; i < wave.controls.length; i += 4) {
                float y = (wave.controls[i + 1] / wave.controls[i + 3] + 1.2f) * .5f;
                if (y >= 0 && y <= 1) assert y >= band[0] && y <= band[1] : "Motion clipped by wave band";
            }
            int drawn = 0;
            for (int at = 0; at < state.length; at += 12) {
                if (state[at + 3] == -666) continue;
                int i = drawn++;
                if (state[at + 3] == state[at + 7]) {
                    // First draw follows the integration step, even under abrupt motion.
                    double exact = particles.birthHeights[i] + state[at + 5] * dtY;
                    float firstY = (float) exact;
                    if (Math.abs(firstY) > Math.abs(exact)) firstY = Math.nextAfter(firstY, 0d);
                    near(particles.instances[i * 8 + 1], firstY, 0);
                    alignedBirths++;
                }
            }
            assert drawn == particles.instanceCount;
            if (frame == 119) {
                for (int i = 0; i < 120; i++) plain.advance(1f / 60);
                double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
                for (int i = 0; i < wave.controls.length; i += 4) {
                    double difference = wave.controls[i + 1] / wave.controls[i + 3]
                        - plain.controls[i + 1] / plain.controls[i + 3];
                    low = Math.min(low, difference); high = Math.max(high, difference);
                }
                deformationRange = high - low;
            }
        }
        assert deformationRange > .0001 : "Response must deform the sheet, not just translate it";
        assert alignedBirths > 500 : "Check fresh births under continuous motion";
        wave.setPhoneMotion(0, 0, 0);
        for (int frame = 0; frame < 120; frame++) {
            wave.advance(1f / 60); particles.advance(1f / 60); finite(wave, particles);
        }
        System.out.println("Phone response checks passed: recovered gain, idle parity, 30/60 fps, spring stability, clipping and "
            + alignedBirths + " aligned births");
    }
}
