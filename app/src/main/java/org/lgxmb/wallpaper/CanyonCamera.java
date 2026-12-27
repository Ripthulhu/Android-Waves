// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** Coordinates stay relative to the scrolling rows so long sessions retain sub-pixel precision. */
final class CanyonCamera {
    final float[] eye = new float[3], forward = new float[3], right = new float[3], up = new float[3];

    void place(float[] p, float aspect, float tiltX, float tiltY) {
        double yaw = p[CanyonPresets.YAW], pitch = p[CanyonPresets.PITCH];
        float sy = (float) Math.sin(yaw), cy = (float) Math.cos(yaw);
        float sp = (float) Math.sin(pitch), cp = (float) Math.cos(pitch);
        // The stock X projection is forward cross up. Move and steer in that same screen direction.
        right[0] = -cy;
        right[1] = 0;
        right[2] = sy;
        forward[0] = sy * cp;
        forward[1] = sp;
        forward[2] = cy * cp;
        up[0] = -sy * sp;
        up[1] = cp;
        up[2] = -cy * sp;
        steer(p, aspect, tiltX, tiltY);
    }

    void place(float[] p, double[] q, float aspect, float tiltX, float tiltY) {
        double x = q[0], y = q[1], z = q[2], w = q[3];
        right[0] = (float) (1 - 2 * (y*y + z*z));
        right[1] = (float) (2 * (x*y + z*w));
        right[2] = (float) (2 * (x*z - y*w));
        up[0] = (float) (2 * (x*y - z*w));
        up[1] = (float) (1 - 2 * (x*x + z*z));
        up[2] = (float) (2 * (y*z + x*w));
        forward[0] = (float) (-2 * (x*z + y*w));
        forward[1] = (float) (-2 * (y*z - x*w));
        forward[2] = (float) (2 * (x*x + y*y) - 1);
        steer(p, aspect, tiltX, tiltY);
    }

    private void steer(float[] p, float aspect, float tiltX, float tiltY) {
        eye[0] = p[0] + right[0] * 2f * tiltX;
        eye[1] = p[1] + 2f * tiltY;
        eye[2] = p[2] + right[2] * 2f * tiltX;
        if (tiltX == 0 && tiltY == 0) return;

        // Give pitch at least the same angular range as yaw, including on wide screens.
        double halfHeight = Math.tan(Math.toRadians(p[7] * .5));
        double yawTangent = tiltX * Math.min(.70, .75 * halfHeight * aspect);
        double pitchTangent = tiltY * Math.min(.70, .75 * halfHeight * Math.max(1, aspect));
        // Two turns multiply their cosines. Keep the combined turn within 45 degrees.
        double yawFactor = 1 + yawTangent * yawTangent;
        if (yawFactor * (1 + pitchTangent * pitchTangent) > 2) {
            pitchTangent = Math.copySign(Math.sqrt(2 / yawFactor - 1), pitchTangent);
        }
        turn(forward, right, yawTangent);
        turn(forward, up, pitchTangent);
        turn(right, up, .055 * tiltX);
    }

    private static void turn(float[] from, float[] toward, double tangent) {
        if (tangent == 0) return;
        float cosine = (float) (1 / Math.sqrt(1 + tangent * tangent));
        float sine = (float) (tangent * cosine);
        for (int i = 0; i < 3; i++) {
            float a = from[i], b = toward[i];
            from[i] = a * cosine + b * sine;
            toward[i] = b * cosine - a * sine;
        }
    }
}
