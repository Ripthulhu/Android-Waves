package org.lgxmb.wallpaper;

public final class SensorMotionCheck {
    private static final long START = 1_000_000_000L;
    private static final float G = 9.81f;

    private static void near(float actual, float expected, float tolerance) {
        if (!Float.isFinite(actual) || Math.abs(actual - expected) > tolerance)
            throw new AssertionError(actual + " != " + expected);
    }

    private static void neutral(PhoneMotion motion) {
        near(motion.tiltX(), 0, .0001f);
        near(motion.tiltY(), 0, .0001f);
        near(motion.shake(), 0, .0001f);
    }

    private static float tilted(int rotation, int hz) {
        PhoneMotion motion = new PhoneMotion();
        motion.start(rotation, START);
        motion.gravity(0, 0, G, START);
        float amount = (float) Math.sin(.3), z = (float) Math.cos(.3);
        for (int event = 1; event <= hz; event++) {
            long time = START + Math.round(event * 1_000_000_000d / hz);
            float x = 0, y = 0;
            if (rotation == 0) x = amount;
            else if (rotation == 1) y = amount;
            else if (rotation == 2) x = -amount;
            else y = -amount;
            motion.gravity(x * G, y * G, z * G, time);
            motion.sample(time);
        }
        near(motion.tiltY(), 0, .0001f);
        assert motion.tiltX() > .5f && motion.tiltX() < 1;
        return motion.tiltX();
    }

    private static long hold(PhoneMotion motion, int hz, long start, double seconds, float x, float y, float z) {
        int samples = (int) Math.round(hz * seconds);
        long time = start;
        for (int i = 1; i <= samples; i++) {
            time = start + Math.round(i * 1_000_000_000d / hz);
            motion.gravity(x, y, z, time);
            motion.sample(time);
        }
        return time;
    }

    private static void canyonRest(int hz) {
        PhoneMotion motion = new PhoneMotion(true);
        motion.start(0, START);
        motion.gravity(0, 0, G, START);
        float x = G * (float) Math.sin(.27), z = G * (float) Math.cos(.27);
        long time = hold(motion, hz, START, .20, x, 0, z);
        assert motion.tiltX() > .45f : "A deliberate tilt should steer promptly";
        time = hold(motion, hz, time, .54, x, 0, z);
        float held = motion.tiltX();
        near(held, .52f, .025f);
        time = hold(motion, hz, time, 1.6, x, 0, z);
        float returning = motion.tiltX();
        near(returning / held, .37f, .11f);

        // Steer further while it is easing home. It must respond from the displayed pose.
        time = hold(motion, hz, time, 1d / hz, 4.6f, 0, 8.65f);
        assert motion.tiltX() > returning - .03f && motion.tiltX() < returning + .25f;
        hold(motion, hz, time, .24, 4.6f, 0, 8.65f);
        assert motion.tiltX() > returning + .10f : "Motion resumed during recentering";

        motion.start(0, START);
        motion.gravity(0, 0, G, START);
        for (int i = 1; i <= 3 * hz; i++) {
            double angle = Math.toRadians(5) * i / hz;
            time = START + Math.round(i * 1_000_000_000d / hz);
            motion.gravity((float) Math.sin(angle) * G, 0, (float) Math.cos(angle) * G, time);
            motion.sample(time);
        }
        assert motion.tiltX() > .47f : "A slow continuous turn must not be mistaken for a hold";
    }

    private static void canyonTable(int rotation, boolean faceDown) {
        PhoneMotion motion = new PhoneMotion(true);
        motion.start(rotation, START);
        // Start upright before placing it on a table, or turn face-up all the way to face-down.
        motion.gravity(0, faceDown ? 0 : G, faceDown ? G : 0, START);
        float sign = faceDown ? -1 : 1;
        long time = hold(motion, 50, START, 12, 0, 0, sign * G);
        near(motion.tiltX(), 0, .01f);
        near(motion.tiltY(), 0, .01f);
        // Lift one edge by 15 degrees: the screen-vertical axis should steer from the table pose.
        float y = G * (float) Math.sin(.26);
        hold(motion, 50, time, .40, rotation == 1 ? -y : 0, rotation == 1 ? 0 : y,
                sign * G * (float) Math.cos(.26));
        near(motion.tiltX(), 0, .02f);
        assert sign * motion.tiltY() > .40f : "Camera must steer relative to its new resting pose";
    }

    private static void uprightRotation(int rotation) {
        float half = (float) Math.sqrt(.5);
        double roll = -rotation * Math.PI / 4;
        float[] upright = multiply(new float[]{half, 0, 0, half},
                new float[]{0, 0, (float) Math.sin(roll), (float) Math.cos(roll)});
        float[] screenRight = {1, 0, -1, 0}, screenUp = {0, 1, 0, -1};
        float turn = (float) Math.sin(Math.toRadians(10)), scalar = (float) Math.cos(Math.toRadians(10));
        float[] yaw = {screenUp[rotation] * turn, -screenRight[rotation] * turn, 0, scalar};
        float[] pitch = {screenRight[rotation] * turn, screenUp[rotation] * turn, 0, scalar};

        PhoneMotion motion = new PhoneMotion(true);
        motion.start(rotation, START);
        holdRotation(motion, upright, START, 1);
        float[] turned = multiply(upright, yaw);
        long time = holdRotation(motion, turned, START + 20_000_000L, 20);
        near(motion.tiltX(), .673f, .02f);
        near(motion.tiltY(), 0, .001f);
        time = holdRotation(motion, turned, time, 820);
        neutral(motion);

        holdRotation(motion, multiply(turned, pitch), time, 20);
        near(motion.tiltX(), 0, .002f);
        near(motion.tiltY(), .673f, .02f);
    }

    private static long holdRotation(PhoneMotion motion, float[] q, long start, int samples) {
        for (int i = 0; i < samples; i++) {
            long time = start + i * 20_000_000L;
            // Consecutive reports can use opposite quaternion signs for the same pose.
            int sign = i % 2 == 0 ? 1 : -1;
            motion.rotationVector(sign * q[0], sign * q[1], sign * q[2], sign * q[3], time);
            motion.sample(time);
        }
        return start + samples * 20_000_000L;
    }

    private static float[] multiply(float[] a, float[] b) {
        return new float[]{
                a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
                a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
                a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
                a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]
        };
    }

    private static void briefShake(int hz) {
        PhoneMotion motion = new PhoneMotion();
        motion.start(0, START);
        int event = 0;
        // A 10 ms acceleration pulse at 210 ms falls between 30 Hz draws.
        for (int frame = 1; frame <= hz / 3; frame++) {
            long time = START + Math.round(frame * 1_000_000_000d / hz);
            while (START + event * 10_000_000L <= time) {
                motion.accelerometer(event == 21 ? 8 : 0, 0, G,
                        START + event * 10_000_000L, false, true);
                event++;
            }
            motion.sample(time);
        }
        // Twelve quiet intervals follow the pulse by t=333 ms at every rate.
        near(motion.shake(), (float) ((1 - Math.exp(-10d / 35)) * Math.exp(-120d / 180)), .0001f);
    }

    public static void main(String[] args) {
        for (int hz : new int[]{30, 60, 90, 120, 144}) briefShake(hz);
        for (int rotation = 0; rotation < 4; rotation++) uprightRotation(rotation);
        for (int hz : new int[]{25, 50, 100}) canyonRest(hz);
        canyonTable(0, false);
        canyonTable(1, true);
        PhoneMotion motion = new PhoneMotion();
        motion.gravity(G, 0, 0, START);
        motion.linearAcceleration(30, 0, 0, START);
        motion.sample(START + 1_000_000_000L);
        neutral(motion); // Dormant filters cannot react to queued callbacks.

        motion.start(0, START);
        motion.gravity(0, 0, G, START);
        motion.linearAcceleration(10, 0, 0, START);
        motion.sample(START + 20_000_000L);
        neutral(motion); // First samples define neutral, even while picking up the phone.
        for (int event = 1; event <= 50; event++) {
            long time = START + event * 20_000_000L;
            motion.gravity(.02f, -.02f, G, time);
            motion.linearAcceleration(.2f, .2f, 0, time);
            motion.sample(time);
        }
        neutral(motion);

        float portrait = tilted(0, 60);
        for (int rotation = 1; rotation < 4; rotation++) near(tilted(rotation, 60), portrait, .0001f);
        near(tilted(0, 30), portrait, .0001f);
        near(tilted(0, 50), portrait, .0001f);

        // Forward tilt must respond in the usual upright holding pose, using gravity Z.
        motion.start(0, START);
        motion.gravity(0, G, 0, START);
        for (int event = 1; event <= 50; event++) {
            long time = START + event * 20_000_000L;
            motion.gravity(0, G * (float) Math.cos(.3), G * (float) Math.sin(.3), time);
            motion.sample(time);
        }
        near(motion.tiltX(), 0, .0001f);
        near(motion.tiltY(), -portrait, .0001f);
        float held = motion.tiltY();
        for (int event = 51; event <= 550; event++) {
            long time = START + event * 20_000_000L;
            motion.gravity(0, G * (float) Math.cos(.3), G * (float) Math.sin(.3), time);
            motion.sample(time);
        }
        near(motion.tiltY(), held, .0001f); // Holding a pose cannot integrate into drift.

        motion.stop();
        neutral(motion);
        motion.gravity(G, 0, 0, START + 20_000_000_000L);
        motion.sample(START + 21_000_000_000L);
        neutral(motion);
        long resumed = START + 30_000_000_000L;
        motion.start(1, resumed);
        motion.gravity(G, 0, 0, resumed - 1); // Old session callback must not set the new neutral pose.
        motion.linearAcceleration(30, 0, 0, resumed - 1);
        motion.gravity(0, 0, G, resumed);
        motion.linearAcceleration(0, 0, 0, resumed);
        motion.sample(resumed + 20_000_000L);
        neutral(motion);
        motion.gravity(Float.NaN, 0, 1, resumed + 21_000_000L);
        motion.gravity(0, 0, 0, resumed + 22_000_000L);
        motion.linearAcceleration(Float.POSITIVE_INFINITY, 0, 0, resumed + 23_000_000L);
        motion.sample(resumed + 40_000_000L);
        neutral(motion);

        for (int event = 1; event <= 10; event++) {
            long time = resumed + event * 20_000_000L;
            motion.linearAcceleration(30, 0, 0, time);
            motion.sample(time);
        }
        assert motion.shake() > .8f && motion.shake() <= 1;
        for (int frame = 11; frame <= 110; frame++) motion.sample(resumed + frame * 20_000_000L);
        near(motion.shake(), 0, .0001f); // A silent sensor cannot leave shake stuck on.

        motion.start(0, START);
        for (int event = 0; event < 50; event++) {
            long time = START + event * 20_000_000L;
            motion.accelerometer(0, 0, G, time, true, true);
            motion.sample(time);
        }
        neutral(motion); // Accelerometer-only phones subtract stationary gravity.
        for (int event = 50; event < 55; event++) {
            long time = START + event * 20_000_000L;
            motion.accelerometer(8, 0, G, time, true, true);
            motion.sample(time);
        }
        assert motion.shake() > .5f && motion.shake() <= 1;
        for (int event = 55; event < 255; event++) {
            long time = START + event * 20_000_000L;
            motion.accelerometer(0, 0, G, time, true, true);
            motion.sample(time);
        }
        near(motion.shake(), 0, .001f);
        near(motion.tiltX(), 0, .001f);
        System.out.println("Phone motion checks passed");
    }
}
