// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.lang.reflect.Field;
import java.util.Arrays;

public final class GaiaFlightCheck {
    public static void main(String[] args) throws ReflectiveOperationException {
        checkApertures();
        // Held-out camera phases, Earth edge on the center column at 1080p, and unit forward.
        checkCamera(1, 85.975243, 445.938, -.8099270, .0127288, -.5863925); // 0a
        checkCamera(2, 60.078403, 807.956, -.4430428, .0704572, .8937275); // 0b
        checkCamera(4, 54.828945, 1044.010, .1785232, .7235132, -.6668269); // 1a
        checkCamera(5, 59.048702, 161.533, -.3928572, -.5302033, -.7513639); // 1b
        checkCamera(7, 193.255005, 85.709, .8420535, .1630245, -.5141681); // 2a
        checkCamera(11, 146.983292, 431.160, -.4203627, .7203695, .5516910); // 3b
        checkCamera(13, 147.894638, 441.368, -.7628994, -.5979033, -.2459597); // 4a
        checkCamera(18, 36.722202, 549.897, -.6705318, -.6467003, .3635461); // 6
        checkCamera(20, 85.053108, 1049.825, -.1174588, -.3816818, -.9168001); // 6b
        checkCamera(27, 161.498825, 991.545, .4509617, -.5208370, -.7248189); // 9
        // Surface points from held-out 16:9 projections in the shot frame, before daylight rotation.
        checkGround(3, 69.2517014, 0.14514847, -0.52533946, -0.83842136, 960, 240); // 1
        checkGround(6, 92.1494293, -0.59695642, -0.80197656, 0.02183184, 360, 840); // 2
        checkGround(8, 95.1683807, -0.69560475, -0.35260435, 0.62594265, 1560, 540); // 2b
        checkGround(9, 83.2928314, -0.61477820, 0.78795572, -0.03425714, 360, 840); // 3
        checkGround(12, 74.0523834, -0.14489690, 0.55593728, -0.81849779, 960, 840); // 4
        checkGround(14, 74.2791367, -0.14157767, 0.55558868, -0.81931495, 960, 840); // 4b
        checkGround(16, 135.7207947, -0.51094055, 0.02011030, -0.85938079, 1560, 840); // 5a
        checkGround(19, 168.9968719, -0.40518856, 0.08292580, 0.91046446, 360, 540); // 6a
        checkGround(23, 143.6851959, -0.95852447, 0.21389798, -0.18835738, 1560, 240); // 7b
        checkGround(24, 48.2703285, -0.10357447, -0.35378491, -0.92957440, 960, 540); // 8
        // Last full-brightness intervals in the recorded deck, in degrees per wall-clock second.
        checkTurnRate(6, 96.229019, 97.248917, 3.65861); // 2
        checkTurnRate(8, 137.480087, 137.990036, 1.27160); // 2b
        checkTurnRate(16, 156.943985, 157.953812, 2.67738); // 5a
        float[] zoom = poseAt(16, 60.854126); // 5a, vertical field of view
        assert Math.abs(zoom[10] - 45.440876) < .1;
        float[] roll = poseAt(24, 74.434349); // 8, camera up during the final roll
        double up = -.00923187 * roll[6] + .82119008 * roll[7] - .57058008 * roll[8];
        assert up / Math.sqrt(dot(roll, 6, 6)) > Math.cos(Math.toRadians(.2));
        checkManualFade();
        checkTrackDuringFades();
        for (int hz : new int[]{60, 120, 144}) {
            for (int index = 0; index < GaiaPaths.SHOTS.length; index++) checkTrackChange(hz, index);
        }
        for (int hz : new int[]{60, 144}) {
            checkTapAtCut(hz, .1, 2.4);
            checkTapAtCut(hz, 1, .1);
            runDeck(hz, false);
            runDeck(hz, true);
        }
    }

    private static GaiaFlight launch(int... shots) throws ReflectiveOperationException {
        GaiaFlight flight = new GaiaFlight();
        Field order = GaiaFlight.class.getDeclaredField("order");
        order.setAccessible(true);
        System.arraycopy(shots, 0, order.get(flight), 0, shots.length);
        Field exposure = GaiaFlight.class.getDeclaredField("initialExposure");
        exposure.setAccessible(true);
        exposure.setFloat(flight, GaiaPaths.LIGHTS[flight.shotIndex()].exposure());
        return flight;
    }

    private static double dot(float[] pose, int a, int b) {
        return pose[a] * (double) pose[b] + pose[a + 1] * (double) pose[b + 1]
                + pose[a + 2] * (double) pose[b + 2];
    }

    private static float[] poseAt(int index, double phase) throws ReflectiveOperationException {
        GaiaFlight flight = launch(index);
        flight.advance(phase / flight.shot().rate());
        float[] p = new float[11];
        flight.pose(p);
        return p;
    }

    private static void checkTurnRate(int index, double start, double end, double expected)
            throws ReflectiveOperationException {
        float[] a = poseAt(index, start), b = poseAt(index, end);
        double cosine = (a[3] * (double) b[3] + a[4] * (double) b[4] + a[5] * (double) b[5])
                / Math.sqrt(dot(a, 3, 3) * dot(b, 3, 3));
        double elapsed = (end - start) / GaiaPaths.SHOTS[index].rate();
        double rate = Math.toDegrees(Math.acos(cosine)) / elapsed;
        assert Math.abs(rate - expected) < .16 : "Turn rate on camera " + index + " was " + rate;
    }

    private static void checkGround(int index, double phase, double x, double y, double z, int sx, int sy)
            throws ReflectiveOperationException {
        float[] p = poseAt(index, phase);
        double radius = p[9] / Math.sqrt(dot(p, 0, 0));
        x -= p[0] * radius;
        y -= p[1] * radius;
        z -= p[2] * radius;
        double length = Math.sqrt(dot(p, 3, 3));
        double fx = p[3] / length, fy = p[4] / length, fz = p[5] / length;
        double rx = fy * p[8] - fz * p[7];
        double ry = fz * p[6] - fx * p[8];
        double rz = fx * p[7] - fy * p[6];
        double right = Math.sqrt(rx * rx + ry * ry + rz * rz);
        double depth = x * fx + y * fy + z * fz;
        double scale = 540 / (Math.tan(Math.toRadians(p[10]) * .5) * depth * right);
        double u = 960 + scale * (x * rx + y * ry + z * rz);
        double v = 540 - scale * (x * (ry * fz - rz * fy) + y * (rz * fx - rx * fz) + z * (rx * fy - ry * fx));
        assert depth > 0 && Math.hypot(u - sx, v - sy) < 3 : "Surface drift on camera " + index;
    }

    private static void checkCamera(int index, double phase, double edge, double fx, double fy, double fz)
            throws ReflectiveOperationException {
        GaiaFlight flight = launch(index);
        flight.advance(phase / flight.shot().rate());
        float[] p = new float[11];
        flight.pose(p);
        double forward = Math.sqrt(dot(p, 3, 3));
        assert (fx * p[3] + fy * p[4] + fz * p[5]) / forward > Math.cos(Math.toRadians(.5))
                : "Look direction drifted on camera " + index;

        // Project the sphere center onto the orthonormal forward and up axes used by gaiaVertex.
        double scale = -p[9] / Math.sqrt(dot(p, 0, 0));
        double z = scale * dot(p, 0, 3) / forward;
        double tilt = dot(p, 6, 3) / forward;
        double y = (scale * dot(p, 0, 6) - z * tilt) / Math.sqrt(dot(p, 6, 6) - tilt * tilt);
        double aperture = Math.tan(Math.toRadians(p[10]) / 2);
        boolean above = hitsEarth(y, z, p[9], aperture * (1 - (edge - 10) / 540));
        boolean below = hitsEarth(y, z, p[9], aperture * (1 - (edge + 10) / 540));
        assert above != below : "Earth's limb missed by over 10 px on camera " + index;
    }

    private static boolean hitsEarth(double y, double z, double distance, double slope) {
        double depth = z + slope * y;
        return depth > 0 && depth * depth >= (distance * distance - 1) * (1 + slope * slope);
    }

    private static void checkTapAtCut(int hz, double before, double after) throws ReflectiveOperationException {
        // Recorded sequence 1b -> 1a -> 7b. 1a takes four seconds to reach full light.
        GaiaFlight tapped = launch(5, 4, 23), natural = launch(5, 4, 23);
        double start = (double) tapped.shot().duration() / tapped.shot().rate() - before;
        tapped.advance(start);
        natural.advance(start);
        tapped.nextAngle();
        int frames = (int) Math.ceil((before + 4) * hz);
        for (int frame = 1; frame <= frames; frame++) {
            double dt = Math.min(1. / hz, before + 4 - (frame - 1.) / hz);
            tapped.advance(dt);
            natural.advance(dt);
            double sinceTap = (double) frame / hz - before - after;
            if (sinceTap >= 0 && sinceTap < .2) tapped.nextAngle();
            assert tapped.shot() == natural.shot() : "Tap moved the automatic cut";
            assert tapped.visibility() == natural.visibility() : "Tap interrupted the scripted fade";
        }
        assert tapped.shotIndex() == 4 && tapped.visibility() == 1;
        assert !tapped.tryQueuedAngle() : "Desktop command replaced a pending tap";
        tapped.advance(.325);
        assert tapped.shotIndex() == 4 && Math.abs(tapped.visibility() - .5f) < .00001f;
        tapped.nextAngle();
        tapped.advance(.326);
        assert tapped.shotIndex() == 23 && tapped.visibility() < .00001f : "Expected a dark manual cut";
        tapped.advance(1.5);
        assert tapped.shotIndex() == 23 && tapped.visibility() == 1 : "Rapid taps queued multiple cuts";
    }

    private static void checkManualFade() {
        GaiaFlight flight = new GaiaFlight();
        flight.nextAngle();
        flight.advance(.65 + .325);
        GaiaFlight.Shot incoming = flight.shot();
        assert Math.abs(flight.visibility() - .5f) < .00001f;
        flight.nextAngle();
        flight.onTrackChanged(); // Keep the tap queued during the manual fade-in.
        flight.advance(.325);
        assert flight.shot() == incoming && flight.visibility() == 1 : "Tap shortened manual fade-in";
        flight.advance(.325);
        assert flight.shot() == incoming && Math.abs(flight.visibility() - .5f) < .00001f;
        flight.advance(.326);
        assert flight.shot() != incoming && flight.visibility() < .00001f;
    }

    private static void checkTrackChange(int hz, int index) throws ReflectiveOperationException {
        int count = GaiaPaths.SHOTS.length;
        int previous = (index + count - 1) % count, next = (index + 1) % count;
        GaiaFlight flight = launch(previous, index, next), control = launch(previous, index, next);
        double start = (double) flight.shot().duration() / flight.shot().rate() + 5;
        flight.advance(start);
        control.advance(start);
        double rate = flight.shot().rate(), incomingRate = GaiaPaths.SHOTS[next].rate();
        double cut = 2 / rate, dt = 1. / hz;
        float[] actual = new float[11], expected = new float[11];
        flight.onTrackChanged();
        assert !flight.tryQueuedAngle() : "Desktop command replaced the track fade";
        boolean switched = false;
        for (int frame = 0; frame <= Math.ceil((cut + 2 / incomingRate) * hz); frame++) {
            double elapsed = frame * dt;
            if (frame == 1) flight.onTrackChanged();
            if (frame == 2) flight.nextAngle();
            double distance = elapsed < cut ? (cut - elapsed) * rate : (elapsed - cut) * incomingRate;
            double x = Math.max(0, Math.min(1, (distance - .4) / 1.6));
            assert Math.abs(flight.visibility() - x * x * (3 - 2 * x)) < .000001 : "Wrong track fade";
            if (flight.shotIndex() == index) {
                assert !switched && elapsed <= cut + 1e-8;
                flight.pose(actual);
                control.pose(expected);
                assert Arrays.equals(actual, expected) && flight.shotProgress() == control.shotProgress();
                assert flight.exposure() == control.exposure() : "Track event retimed exposure";
            } else {
                assert flight.shotIndex() == next;
                if (!switched) {
                    assert elapsed >= cut - 1e-8 && elapsed <= cut + dt + 1e-8 && flight.visibility() == 0;
                    switched = true;
                }
            }
            flight.advance(dt);
            control.advance(dt);
        }
        assert switched && flight.visibility() == 1 && control.shotIndex() == index;
        assert flight.tryQueuedAngle() : "Track change kept desktop queue blocked";
    }

    private static void checkTrackDuringFades() throws ReflectiveOperationException {
        // The middle shot (1a) runs at half speed, so a natural fade takes four seconds.
        for (boolean manual : new boolean[]{true, false}) {
            GaiaFlight flight = launch(5, 4, 23);
            if (manual) flight.nextAngle();
            else flight.advance((double) flight.shot().duration() / flight.shot().rate() - .65);
            flight.advance(.2);
            flight.onTrackChanged(); // An outgoing fade already owns this cut.
            flight.advance(.451);
            assert flight.shotIndex() == 4 && flight.visibility() < .00001f;
            flight.onTrackChanged(); // Wait for the incoming fade to finish.
            flight.advance((manual ? .65 : 4) - .001);
            assert flight.shotIndex() == 4 && flight.visibility() == 1;
            flight.advance(1.6);
            assert Math.abs(flight.visibility() - .5f) < .00001f;
            flight.advance(2.401);
            assert flight.shotIndex() == 23 && flight.visibility() == 0;
        }
        // Carry a large elapsed time across both the shortened and next full-length shot.
        GaiaFlight flight = launch(17, 4, 23);
        flight.onTrackChanged();
        flight.advance(2. / flight.shot().rate() + 300 + 5);
        assert flight.shotIndex() == 23 && flight.visibility() == 1;
        assert Math.abs(flight.shotProgress() - 5. * flight.shot().rate() / flight.shot().duration()) < 1e-7;

        // Exposure is still approaching the target on 2. The next lens (5b) can keep that value.
        flight = launch(7, 6, 17);
        flight.advance((double) flight.shot().duration() / flight.shot().rate() + 2.5);
        flight.onTrackChanged();
        flight.advance(2. / flight.shot().rate() - .000001);
        float outgoing = flight.exposure();
        assert flight.shotIndex() == 6 && outgoing < GaiaPaths.LIGHTS[6].exposure() - .001f;
        flight.advance(.000002);
        assert flight.shotIndex() == 17 && Math.abs(flight.exposure() - outgoing) < .00001f;
    }

    private static void checkApertures() {
        float[] aperture = new float[3];
        float fov = GaiaPaths.SHOTS[2].poses()[0][10]; // 0b starts outside the narrow crop.
        float reference = (float) Math.tan(Math.toRadians(fov) * .5);
        for (float aspect : new float[]{.45f, .999f, 1, 4f / 3, 16f / 9, 32f / 9}) {
            GaiaFlight.projection(fov, aspect, aperture);
            assert Math.abs(aperture[0] / aperture[1] - aspect) < .000001f;
            assert Math.abs(aperture[0] - reference * Math.max(.70f, aspect)) < .000001f;
            assert Math.abs(aperture[2] - reference * 16 / 9) < .000001f;
            assert (aperture[2] > aperture[0]) == (aspect < 16f / 9) : "Lost crop limit at " + aspect;
        }
    }

    private static void runDeck(int hz, boolean manual) {
        GaiaFlight flight = new GaiaFlight();
        float[] before = new float[11], after = new float[11];
        double deadline = 0;
        int frame = 0;
        for (int i = 0; i < GaiaPaths.SHOTS.length; i++) {
            GaiaFlight.Shot shot = flight.shot();
            if (manual) {
                flight.advance(1);
                assert flight.visibility() == 1;
                flight.nextAngle();
                deadline = frame + .65 * hz;
            } else {
                deadline += hz * (double) shot.duration() / shot.rate();
            }
            flight.pose(before);
            while (flight.shot() == shot) {
                flight.advance(1. / hz);
                if (++frame > deadline + 1.001) throw new AssertionError("Late camera cut at " + hz + " Hz");
                flight.pose(after);
                if (flight.visibility() > .01f)
                    assert !Arrays.equals(before, after) : "Held pose on camera " + flight.shotIndex();
                float[] swap = before;
                before = after;
                after = swap;
            }
            assert frame >= deadline - .001 : "Early camera cut at " + hz + " Hz";
            assert flight.visibility() < .003f : "Visible camera cut";
        }
    }
}
