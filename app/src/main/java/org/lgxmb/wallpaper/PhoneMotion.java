// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** Sensor filtering in screen coordinates; timestamps use elapsed realtime nanoseconds. */
final class PhoneMotion {
    private static final long HOLD_NS = 800_000_000L;
    private static final float STILL_RADIUS_SQUARED = .0003f; // One degree between unit gravity vectors.
    private static final float STILL_ROTATION = .999962f; // cos(half a degree)
    private final boolean recenterWhenHeld;
    private boolean active, poseReady, rotationVector, accelerationReady, rawReady;
    private int rotation;
    private long startedNs, frameNs, poseNs, accelerationNs, rawNs;
    private float axisXX, axisXY, axisXZ, axisYX, axisYY, axisYZ;
    private float referenceX, referenceY, referenceZ, referenceW;
    private float rawGravityX, rawGravityY, rawGravityZ;
    private float targetX, targetY, eventShake;
    private float tiltX, tiltY, shake;
    private float restX, restY, restZ, restW, offsetX, offsetY;
    private long restSinceNs;

    PhoneMotion() { this(false); }

    PhoneMotion(boolean recenterWhenHeld) { this.recenterWhenHeld = recenterWhenHeld; }

    void start(int displayRotation, long nowNs) {
        stop();
        calibrate(displayRotation, nowNs);
    }

    void calibrate(int displayRotation, long nowNs) {
        poseReady = accelerationReady = rawReady = false;
        targetX = targetY = eventShake = 0;
        active = true;
        rotation = displayRotation & 3;
        startedNs = frameNs = nowNs;
    }

    void stop() {
        active = poseReady = accelerationReady = rawReady = false;
        targetX = targetY = eventShake = tiltX = tiltY = shake = 0;
    }

    void gravity(float x, float y, float z, long timestampNs) {
        if (!valid(x, y, z, timestampNs)) return;
        float length = (float) Math.sqrt((double) x * x + (double) y * y + (double) z * z);
        if (!Float.isFinite(length) || length < .01f) return;
        updatePose(screenX(x, y) / length, screenY(x, y) / length, z / length, 0, timestampNs, false);
    }

    void rotationVector(float x, float y, float z, float w, long timestampNs) {
        if (!valid(x, y, z, timestampNs) || !Float.isFinite(w)) return;
        float length = (float) Math.sqrt((double) x * x + (double) y * y + (double) z * z + (double) w * w);
        if (!Float.isFinite(length) || length < .01f) return;
        updatePose(x / length, y / length, z / length, w / length, timestampNs, true);
    }

    private void updatePose(float x, float y, float z, float w, long timestampNs, boolean vector) {
        if (poseReady && timestampNs <= poseNs) return;
        if (!poseReady || rotationVector != vector || timestampNs - poseNs > 500_000_000L) {
            rotationVector = vector;
            setTiltReference(x, y, z, w);
            rememberPose(x, y, z, w, timestampNs);
            targetX = targetY = offsetX = offsetY = 0;
            poseReady = true;
        } else if (!recenterWhenHeld || !settleHeldPose(x, y, z, w, timestampNs)) {
            if (rotationVector) {
                // Express the reference screen normal in the current device frame.
                float qx = w * referenceX - x * referenceW - y * referenceZ + z * referenceY;
                float qy = w * referenceY + x * referenceZ - y * referenceW - z * referenceX;
                float qz = w * referenceZ - x * referenceY + y * referenceX - z * referenceW;
                float qw = w * referenceW + x * referenceX + y * referenceY + z * referenceZ;
                float deviceX = 2 * (qx * qz + qw * qy);
                float deviceY = 2 * (qy * qz - qw * qx);
                setTargets(screenX(deviceX, deviceY), screenY(deviceX, deviceY));
            } else {
                setTargets(x * axisXX + y * axisXY + z * axisXZ, x * axisYX + y * axisYY + z * axisYZ);
            }
        }
        poseNs = timestampNs;
    }

    private float screenX(float x, float y) {
        return switch (rotation) { case 1 -> y; case 2 -> -x; case 3 -> -y; default -> x; };
    }

    private float screenY(float x, float y) {
        return switch (rotation) { case 1 -> -x; case 2 -> -y; case 3 -> x; default -> y; };
    }

    private void setTargets(float x, float y) {
        targetX = clampTilt(offsetX + tilt(x));
        targetY = clampTilt(offsetY + tilt(y));
    }

    private void rememberPose(float x, float y, float z, float w, long timestampNs) {
        restX = x;
        restY = y;
        restZ = z;
        restW = w;
        restSinceNs = timestampNs;
    }

    private boolean settleHeldPose(float x, float y, float z, float w, long timestampNs) {
        float dx = x - restX, dy = y - restY, dz = z - restZ;
        long startOfDrift = restSinceNs + HOLD_NS;
        boolean moved = rotationVector ? Math.abs(x * restX + y * restY + z * restZ + w * restW) < STILL_ROTATION
                : dx * dx + dy * dy + dz * dz > STILL_RADIUS_SQUARED;
        if (moved) {
            if (poseNs >= startOfDrift) {
                // Steer from the held posture, carrying any unfinished return into the next movement.
                setTiltReference(restX, restY, restZ, restW);
                offsetX = targetX;
                offsetY = targetY;
            }
            rememberPose(x, y, z, w, timestampNs);
            return false;
        }
        if (timestampNs < startOfDrift) return false;
        if (targetX != 0 || targetY != 0) {
            float keep = (float) Math.exp(-(timestampNs - Math.max(poseNs, startOfDrift)) / 1_500_000_000d);
            targetX = Math.abs(targetX) < .0001f ? 0 : targetX * keep;
            targetY = Math.abs(targetY) < .0001f ? 0 : targetY * keep;
        }
        return true;
    }

    private void setTiltReference(float x, float y, float z, float w) {
        if (rotationVector) {
            referenceX = x;
            referenceY = y;
            referenceZ = z;
            referenceW = w;
            return;
        }
        // A tangent basis avoids Euler-angle jumps when held upright or face up.
        axisXX = 1 - x * x;
        axisXY = -x * y;
        axisXZ = -x * z;
        float norm = (float) Math.sqrt(axisXX * axisXX + axisXY * axisXY + axisXZ * axisXZ);
        if (norm < .01f) {
            axisXX = -x * y;
            axisXY = 1 - y * y;
            axisXZ = -y * z;
            norm = (float) Math.sqrt(axisXX * axisXX + axisXY * axisXY + axisXZ * axisXZ);
        }
        axisXX /= norm;
        axisXY /= norm;
        axisXZ /= norm;
        axisYX = y * axisXZ - z * axisXY;
        axisYY = z * axisXX - x * axisXZ;
        axisYZ = x * axisXY - y * axisXX;
    }

    private static float clampTilt(float value) { return Math.max(-1, Math.min(1, value)); }

    void linearAcceleration(float x, float y, float z, long timestampNs) {
        if (!valid(x, y, z, timestampNs) || (accelerationReady && timestampNs <= accelerationNs)) return;
        float magnitude = (float) Math.sqrt((double) x * x + (double) y * y + (double) z * z);
        if (!Float.isFinite(magnitude)) return;
        if (!accelerationReady || timestampNs - accelerationNs > 500_000_000L) {
            eventShake = shake = 0;
            accelerationReady = true;
        } else {
            // Integrate each accelerometer sample, including bursts between draws.
            float target = Math.max(0, Math.min(1, (magnitude - .8f) / 6));
            long dt = Math.min(timestampNs - accelerationNs, 100_000_000L);
            eventShake = shakeAt(timestampNs - dt);
            if (target != eventShake) {
                double tau = target > eventShake ? 35_000_000d : 180_000_000d;
                eventShake += (target - eventShake) * (1 - (float) Math.exp(-dt / tau));
                if (eventShake < .0001f) eventShake = 0;
            }
        }
        accelerationNs = timestampNs;
    }

    void accelerometer(float x, float y, float z, long timestampNs, boolean forTilt, boolean forShake) {
        if (!valid(x, y, z, timestampNs) || (rawReady && timestampNs <= rawNs)) return;
        if (!rawReady || timestampNs - rawNs > 500_000_000L) {
            rawGravityX = x;
            rawGravityY = y;
            rawGravityZ = z;
            rawReady = true;
        } else {
            float alpha = 1 - (float) Math.exp(-(timestampNs - rawNs) / 350_000_000d);
            rawGravityX += (x - rawGravityX) * alpha;
            rawGravityY += (y - rawGravityY) * alpha;
            rawGravityZ += (z - rawGravityZ) * alpha;
        }
        rawNs = timestampNs;
        if (forTilt) gravity(rawGravityX, rawGravityY, rawGravityZ, timestampNs);
        if (forShake) linearAcceleration(x - rawGravityX, y - rawGravityY, z - rawGravityZ, timestampNs);
    }

    void sample(long nowNs) {
        sample(nowNs, 1);
    }

    void sample(long nowNs, float tiltGain) {
        if (!active || nowNs <= frameNs) return;
        float seconds = Math.min(.1f, (nowNs - frameNs) / 1_000_000_000f);
        frameNs = nowNs;
        if (!poseReady || nowNs - poseNs > 500_000_000L) targetX = targetY = 0;
        float alpha = 1 - (float) Math.exp(-seconds / .08f);
        tiltX += (targetX * tiltGain - tiltX) * alpha;
        tiltY += (targetY * tiltGain - tiltY) * alpha;
        shake = shakeAt(nowNs);
    }

    // Continue releasing a silent sensor without advancing sensor time.
    private float shakeAt(long nowNs) {
        long stale = nowNs - accelerationNs - 150_000_000L;
        if (eventShake == 0 || stale <= 0) return eventShake;
        float value = eventShake * (float) Math.exp(-stale / 180_000_000d);
        return value < .0001f ? 0 : value;
    }

    float tiltX() { return tiltX; }
    float tiltY() { return tiltY; }
    float shake() { return shake; }

    private boolean valid(float x, float y, float z, long timestampNs) {
        return active && timestampNs >= startedNs && Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(z);
    }

    private static float tilt(float component) {
        // Ignore sensor noise and reach full response at roughly a 30-degree tilt.
        float magnitude = Math.max(0, Math.min(1, (Math.abs(component) - .01f) / .49f));
        return Math.copySign(magnitude, component);
    }
}
