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
        checkManualFade();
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
        return flight;
    }

    private static double dot(float[] pose, int a, int b) {
        return pose[a] * (double) pose[b] + pose[a + 1] * (double) pose[b + 1]
                + pose[a + 2] * (double) pose[b + 2];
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
        flight.advance(.325);
        assert flight.shot() == incoming && flight.visibility() == 1 : "Tap shortened manual fade-in";
        flight.advance(.325);
        assert flight.shot() == incoming && Math.abs(flight.visibility() - .5f) < .00001f;
        flight.advance(.326);
        assert flight.shot() != incoming && flight.visibility() < .00001f;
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
