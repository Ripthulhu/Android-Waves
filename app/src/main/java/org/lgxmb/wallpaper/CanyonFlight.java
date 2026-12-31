// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** The PS3 music player cycles within a group. Both render surfaces share its playback clock. */
final class CanyonFlight {
    private int group, savedGroup = -1, savedPreset;
    private int manualDuration;
    private boolean aimGroupChange;
    private double seconds;
    final double[] orientation = new double[4];
    private int from, to;
    private float[] departure, mixed, current;

    float[] sample(float[][] presets, int chosenGroup, int chosenIndex, float dt) {
        if (savedGroup == -1) {
            group = savedGroup = chosenGroup;
            from = savedPreset = chosenIndex;
            to = next(from);
            seconds = blendSeconds(from) - totalSeconds(from);
            mixed = new float[presets[0].length];
            departure = new float[mixed.length];
        } else if (savedGroup != chosenGroup || savedPreset != chosenIndex) {
            savedGroup = chosenGroup;
            savedPreset = chosenIndex;
            select(chosenGroup, chosenIndex);
        }
        if (dt > 0) seconds += Math.min(dt, .1f);
        if (seconds >= totalSeconds(to)) {
            seconds -= totalSeconds(to);
            from = to;
            to = next(from);
            manualDuration = 0;
        }
        float t = (float) Math.max(0, Math.min(1, seconds / (manualDuration > 0 ? manualDuration : blendSeconds(to))));
        float[] a = manualDuration > 0 ? departure : presets[CanyonPresets.row(group, from)];
        float[] b = presets[CanyonPresets.row(group, to)];
        current = t == 0 ? a : b;
        if (t > 0 && t < 1) {
            float weight = t * t * (3 - 2 * t);
            for (int i = 0; i < mixed.length; i++) mixed[i] = a[i] + (b[i] - a[i]) * weight;
            // Voyage 03→04 and 10→01 reverse direction too close to the eye.
            // Keep the short arc for those turns, sky views, preset taps and interrupted angle blends.
            boolean reversal = group == CanyonPresets.VOYAGE && (from == 2 || from == 9);
            if (manualDuration == 0 ? group != CanyonPresets.VOLVIC && !reversal : aimGroupChange) {
                CanyonPresets.aim(mixed);
            } else {
                int yaw = CanyonPresets.YAW;
                double turn = Math.IEEEremainder((double) b[yaw] - a[yaw], 2 * Math.PI);
                mixed[yaw] = (float) (a[yaw] + turn * weight);
                blendSkyPitch(a, b, weight);
            }
            // Near-flat reflections brighten too quickly at one end of a linear exponent blend.
            for (int c = 0; c < 3; c++) {
                int exponent = 8 + c, flat = CanyonPresets.GRAZING_RGB + c;
                if (a[flat] < 1 && b[flat] < 1) {
                    double first = a[exponent] / (1. - a[flat]);
                    double last = b[exponent] / (1. - b[flat]);
                    if (first > 0 && last > 0 && Math.min(first, last) < .2) {
                        mixed[exponent] = (float) ((1. - mixed[flat]) * first * Math.pow(last / first, weight));
                    }
                }
            }
            current = mixed;
        }
        followAim(current, Math.min(.1f, dt));
        return current;
    }

    // The camera eases its rotation, leaving the eye and the phone controls responsive.
    // Share that rotation across surfaces. A redraw at the same time leaves it untouched.
    private void followAim(float[] pose, float dt) {
        double[] q = orientation;
        boolean initial = q[0] == 0 && q[1] == 0 && q[2] == 0 && q[3] == 0;
        if (!initial && !(dt > 0)) return;
        // Yaw around world Y, then pitch around local X. The camera looks along local -Z.
        double h = .5 * (pose[CanyonPresets.YAW] + Math.PI), v = .5 * pose[CanyonPresets.PITCH];
        double sh = Math.sin(h), ch = Math.cos(h), sv = Math.sin(v), cv = Math.cos(v);
        double x = ch * sv, y = sh * cv, z = -sh * sv, w = ch * cv;
        if (initial) {
            q[0] = x; q[1] = y; q[2] = z; q[3] = w;
            return;
        }
        // Shortest-arc slerp. At 60 Hz stock uses 0.1, a nine-tick lag on a steady pan.
        // Match that 150 ms moving lag at every frame rate without quantizing the motion.
        double t = dt / (.15 + dt);
        double dot = q[0] * x + q[1] * y + q[2] * z + q[3] * w;
        double a = 1 - t, b = t;
        if (Math.abs(dot) < .999999) {
            double theta = Math.acos(Math.abs(dot)), scale = 1 / Math.sin(theta);
            a = Math.sin((1 - t) * theta) * scale;
            b = Math.sin(t * theta) * scale;
        }
        if (dot < 0) b = -b;
        x = a * q[0] + b * x; y = a * q[1] + b * y;
        z = a * q[2] + b * z; w = a * q[3] + b * w;
        double norm = 1 / Math.sqrt(x*x + y*y + z*z + w*w);
        q[0] = x * norm; q[1] = y * norm; q[2] = z * norm; q[3] = w * norm;
    }

    private void blendSkyPitch(float[] a, float[] b, float weight) {
        // TIME AHEAD (44) sets the first row that can lift off. In some Voyage/Volvic
        // blends the entire mesh is still on the ground halfway through the turn.
        int lastRow = CanyonTerrain.SIZE - 1, pitch = CanyonPresets.PITCH;
        if (a[44] + b[44] < 2 * lastRow) return;
        float[] sky = a[44] < b[44] ? a : b;
        if (sky[44] >= lastRow || sky[pitch] <= Math.toRadians(.5 * sky[7])) return;

        // Ease up once the tiles start rising. The reverse flight follows the same arc.
        float groundPitch = sky == a ? b[pitch] : a[pitch];
        float rise = sky == a ? 1 - weight : weight;
        rise *= rise;
        mixed[pitch] = groundPitch + (sky[pitch] - groundPitch) * rise * rise;
    }

    boolean moving() { return current == mixed; }

    int audioLeadMs(double secondsAgo) {
        if (current == null) return 0;
        // A draw can straddle the start of an automatic turn.
        boolean beforeTurn = manualDuration == 0 && seconds - secondsAgo < -1e-5;
        return CanyonPresets.audioLeadMs(group, beforeTurn ? from : to);
    }

    boolean groupUsesTrails(float[][] presets) {
        for (int i = 0; i < CanyonPresets.count(group); i++) {
            if (presets[CanyonPresets.row(group, i)][34] > 0) return true;
        }
        return false;
    }

    boolean nextPreset() { return stepPreset(1); }
    boolean previousPreset() { return stepPreset(-1); }

    private boolean stepPreset(int direction) {
        if (current == null) return false;
        // During an automatic blend, step from the view that is more visible.
        int active = manualDuration == 0 && seconds < blendSeconds(to) * .5 ? from : to;
        retarget(Math.floorMod(active + direction, CanyonPresets.count(group)), 4, false);
        return true;
    }

    boolean changeGroup() {
        if (current == null) return false;
        int nextGroup = CanyonPresets.otherGroup(group);
        select(nextGroup, CanyonPresets.randomIndex(nextGroup));
        return true;
    }

    private void select(int newGroup, int index) {
        boolean sameGroup = group == newGroup;
        // In the captured Blue to Volcano switch the target continues moving with the eye.
        // An interrupted short arc can point elsewhere. Keep that visible heading on retarget.
        boolean aimed = manualDuration == 0 || seconds >= manualDuration || aimGroupChange;
        boolean follow = !sameGroup && aimed && groundGroup(group) && groundGroup(newGroup);
        group = newGroup;
        retarget(index, sameGroup ? 4 : blendSeconds(index), follow);
    }

    private static boolean groundGroup(int g) {
        return g != CanyonPresets.VOYAGE && g != CanyonPresets.VOLVIC;
    }

    private void retarget(int index, int duration, boolean follow) {
        aimGroupChange = follow;
        System.arraycopy(current, 0, departure, 0, current.length);
        to = index;
        manualDuration = duration;
        seconds = 0;
    }

    private int next(int index) { return (index + 1) % CanyonPresets.count(group); }
    private int blendSeconds(int index) {
        if (group != 3) return 18;
        return index == 1 || index == 7 ? 5 : 12;
    }
    private int totalSeconds(int index) {
        if (group != 3) return 20;
        return index == 1 || index == 7 ? 7 : 16;
    }
}
