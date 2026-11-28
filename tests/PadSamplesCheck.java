package org.lgxmb.wallpaper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.json.JSONObject;

public final class PadSamplesCheck {
    private static final long START = 1_000_000_000L;
    private static final float GRAVITY = 9.80665f;

    private static void packet(PadSamples pad, long time, int x, int y, int z, int g) {
        assert pad.sample(time);
        assert pad.x == (x-511)/512f && pad.y == (y-511)/512f
                && pad.z == (z-511)/512f && pad.g == (g-511)/512f : "Pad packet at " + time;
    }

    private static void channels() {
        PadSamples pad = new PadSamples();
        int[] x = {399, 512, 625, 512}, z = {512, 399, 512, 625};
        for (int rotation = 0; rotation < 4; rotation++) {
            pad.start(rotation, START);
            pad.gyro(1, START);
            assert !pad.sample(START) : "Gyro alone cannot supply a pad packet";
            pad.acceleration(GRAVITY, 0, GRAVITY, START + 1);
            pad.gyro((float)(Math.PI / 2), START + 1);
            packet(pad, START + 1, x[rotation], 399, z[rotation], 635);
        }
        pad.start(0, START);
        pad.acceleration(0, 0, GRAVITY, START);
        packet(pad, START, 512, 399, 512, 512);
        pad.acceleration(60, 0, 0, START + 1);
        pad.gyro(-100, START + 1);
        packet(pad, START + 1, 512, 399, 512, 512); // X=0 holds G too.
        pad.acceleration(-60, -60, -60, START + 2);
        packet(pad, START + 2, 1023, 1023, 0, 0); // G=0 is a valid reading.
        pad.gyro(100, START + 3);
        packet(pad, START + 3, 1023, 1023, 0, 1023);
        assert !pad.sample(START + 500_000_003L) : "Stale acceleration";
        pad.acceleration(0, 0, 0, START + 600_000_000L);
        packet(pad, START + 600_000_000L, 512, 512, 512, 512); // Old yaw expired.
        pad.start(0, START + 700_000_000L);
        pad.acceleration(0, 0, 0, START + 600_000_000L);
        pad.acceleration(Float.NaN, 0, 0, START + 700_000_001L);
        assert !pad.sample(START + 700_000_001L) : "Discard samples from before resume or with NaN";
    }

    private static ParticleSimulation run(JSONObject reference, int ticksPerFrame, boolean moving, boolean sensors)
            throws Exception {
        // Keep the emitter mesh still to isolate the input path in existing particles.
        ParticleSimulation particles = new ParticleSimulation(reference, new WaveSimulation(reference));
        PadSamples pad = new PadSamples();
        pad.start(0, START);
        for (int tick = 1; tick <= 48; tick++) {
            long frameTime = START + Math.round(tick * (1_000_000_000d / 60));
            int pulse = moving && tick >= 10 && tick < 18 ? (tick < 14 ? 1 : -1) : 0;
            pad.acceleration(pulse * 24, 0, GRAVITY, frameTime - 1_000_000L);
            pad.gyro(pulse * 4, frameTime - 1_000_000L);
            if (tick % ticksPerFrame == 0) {
                float seconds = ticksPerFrame / 60f;
                particles.advance(seconds, sensors ? pad : null, frameTime, seconds, 1);
            }
        }
        return particles;
    }

    private static boolean same(ParticleSimulation a, ParticleSimulation b) {
        int length = a.instanceCount * 8;
        return a.instanceCount == b.instanceCount
                && Arrays.equals(a.instances, 0, length, b.instances, 0, length);
    }

    public static void main(String[] args) throws Exception {
        channels();
        JSONObject reference = new JSONObject(Files.readString(Path.of(args[0])));
        ParticleSimulation idle = run(reference, 1, false, false);
        assert same(idle, run(reference, 1, false, true)) : "A stationary pad changed the particles";
        ParticleSimulation moving = run(reference, 1, true, true);
        assert !same(idle, moving) : "Shake never reached the particle worker";
        assert same(moving, run(reference, 2, true, true)) : "30 fps dropped intermediate sensor samples";
        System.out.println("Pad calibration, packet history and particle motion at 30/60 fps passed");
    }
}
