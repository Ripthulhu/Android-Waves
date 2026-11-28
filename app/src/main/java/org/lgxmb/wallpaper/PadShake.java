package org.lgxmb.wallpaper;

import java.util.Arrays;

/** Directional shake in the 3.01 particle host (0x6a838). One sample per host tick. */
final class PadShake {
    private final Axis acceleration = new Axis(), yaw = new Axis();
    float rotationY, brownianImpulse;

    void reset(float x, float g) {
        acceleration.reset(x);
        yaw.reset(g);
        rotationY = brownianImpulse = 0;
    }

    void step(float x, float g) {
        float sign = g > 0 ? -1 : 1;
        float xSpeed = acceleration.step(x, sign);
        float gSpeed = yaw.step(g, sign);
        rotationY = xSpeed * .000124431f * .402735f + gSpeed * .000124431f * .444397f;
        brownianImpulse = Math.abs(acceleration.envelope * .061702f) + Math.abs(yaw.envelope * .061702f);
    }

    private static final class Axis {
        private final float[] history = new float[16];
        private int next, ticksSinceEdge;
        private float lastError, priorError, previousSign, envelope, velocity;
        private boolean aboveThreshold;

        void reset(float baseline) {
            Arrays.fill(history, baseline);
            next = ticksSinceEdge = 0;
            lastError = priorError = envelope = velocity = 0;
            previousSign = 1;
            aboveThreshold = false;
        }

        float step(float sample, float sign) {
            // The host sums successive differences newest first. The cumulative
            // sum to age i is exactly the current sample minus that older sample.
            float sum = 0, weighted = 0;
            for (int i = 0; i < 16; i++) {
                float difference = sample - history[(next - i - 1) & 15];
                sum += difference;
                weighted += i * difference;
            }
            // Least-squares line over ages 0..15 (sum i = 120, sum i² = 1240).
            float slope = (120 * sum - 16 * weighted) / -5440;
            float intercept = (120 * weighted - 1240 * sum) / -5440;
            float error = 0;
            for (int i = 0; i < 16; i++) {
                float difference = sample - history[(next - i - 1) & 15];
                error += Math.abs(difference - (slope * i + intercept));
            }
            history[next] = sample;
            next = (next + 1) & 15;

            float excess = (error + lastError + priorError) / 3 - .722145f;
            priorError = lastError;
            lastError = error;
            envelope *= .6f;
            if (excess > 0 && !aboveThreshold) {
                envelope = sign * excess * 10;
                if (sign != previousSign && ticksSinceEdge < 120) envelope *= 2;
                previousSign = sign;
                ticksSinceEdge = 0;
            }
            aboveThreshold = excess > 0;
            if (ticksSinceEdge < 120) ticksSinceEdge++;
            velocity += -velocity * .2f + envelope * .513834f;
            return Math.max(-1, Math.min(1, velocity));
        }
    }
}
