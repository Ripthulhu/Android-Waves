package org.lgxmb.wallpaper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class CanyonCameraCheck {
    public static void main(String[] args) throws Exception {
        float[] preset = Arrays.copyOf(new float[]{0, 10, 30, 0, 10, 110, 20, 60}, CanyonPresets.SIZE);
        CanyonPresets.prepare(preset);
        CanyonCamera camera = new CanyonCamera();
        for (float aspect : new float[]{.45f, 16f / 9f, 2992f / 1344f}) {
            camera.place(preset, aspect, 0, 0);
            require(camera.forward[2] == 1 && camera.right[0] == -1 && camera.up[1] == 1, "neutral");
            checkSteeringRange(preset, aspect);
            checkPhoneTilt(preset, aspect);
            for (int x : new int[]{-1, 1}) for (int y : new int[]{-1, 1}) {
                camera.place(preset, aspect, x, y);
                require(camera.forward[0] * x < 0 && camera.forward[1] * y > 0, "steering direction");
                require(Math.acos(camera.forward[2]) < Math.toRadians(45.01), "bounded steering");
                require(Math.abs(dot(camera.forward, camera.right)) < .00001f &&
                        Math.abs(dot(camera.right, camera.up)) < .00001f &&
                        Math.abs(dot(camera.forward, camera.up)) < .00001f, "orthogonal camera");
                require(Math.abs(1 - dot(camera.up, camera.up)) < .00001f, "normalized camera");
            }
        }
        checkStockTransitions(CanyonPresets.read(Files.readString(Path.of("app/src/main/assets/canyon-presets.csv"))));
        float[][] rows = new float[35][CanyonPresets.SIZE];
        for (int group = 0; group < CanyonPresets.GROUP_NAMES.length; group++) {
            for (int i = 0; i < CanyonPresets.count(group); i++) {
                int row = CanyonPresets.row(group, i);
                rows[row][0] = row;
                rows[row][1] = group;
            }
        }
        for (int fps : new int[]{30, 60, 120, 144}) {
            CanyonFlight flight = new CanyonFlight();
            float x = 0;
            for (int i = 0; i < 11 * fps; i++) x = flight.sample(rows, 6, 0, 1f / fps)[0];
            require(Math.abs(x - 31.5f) < .0001f, "halfway from Blue 01 to 02");
            require(flight.sample(rows, 6, 0, 0)[0] == x, "shared frame redraw");
            require(flight.sample(rows, 3, 0, 0)[0] == x, "manual change starts from current frame");
            for (int i = 0; i < 6 * fps; i++) x = flight.sample(rows, 3, 0, 1f / fps)[0];
            require(Math.abs(x - 21.75f) < .0001f, "authored group-change duration");
            require(flight.sample(rows, 3, 5, 0)[0] == x, "interrupt a manual change");
            for (int i = 0; i < 4 * fps; i++) x = flight.sample(rows, 3, 5, 1f / fps)[0];
            require(Math.abs(x - 17) < .0001f, "four-second preset change");
            flight = new CanyonFlight();
            for (int i = 0; i < 9 * fps; i++) x = flight.sample(rows, 3, 0, 1f / fps)[0];
            require(Math.abs(x - 13) < .0001f, "short Voyage 02 arrival");
            flight = new CanyonFlight();
            for (int i = 0; i < 20 * fps; i++) x = flight.sample(rows, 6, 3, 1f / fps)[0];
            require(Math.abs(x - 31) < .0001f, "group wraps after Blue 04");
        }
        CanyonFlight tapped = new CanyonFlight();
        require(!tapped.nextPreset(), "ignore taps before Canyon is drawn");
        float start = advance(tapped, rows, 6, 0, 5);
        require(tapped.nextPreset() && tapped.sample(rows, 6, 0, 0)[0] == start, "tap blends from visible frame");
        require(advance(tapped, rows, 6, 0, 4) == 32, "tap advances from dominant preset");
        tapped.nextPreset();
        tapped.nextPreset();
        require(advance(tapped, rows, 6, 0, 4) == 34, "two quick taps reach Blue 04");
        tapped.nextPreset();
        require(advance(tapped, rows, 6, 0, 4) == 31, "tap wraps in the same group");
        require(advance(tapped, rows, 6, 0, 34) == 32, "automatic cycling resumes after a tap");
        require(tapped.sample(rows, 3, 2, 0)[0] == 32, "settings take over from the displayed frame");
        require(advance(tapped, rows, 3, 2, 12) == 14, "new group and starting preset take effect");

        CanyonFlight flight = new CanyonFlight();
        require(!flight.changeGroup(), "ignore group gesture before Canyon is drawn");
        start = advance(flight, rows, 3, 0, 6);
        require(flight.changeGroup() && flight.sample(rows, 3, 0, 0)[0] == start, "group gesture blends from visible frame");
        // Leaving Voyage guarantees an 18-second blend, regardless of the random destination.
        int row = (int) advance(flight, rows, 3, 0, 18);
        int group = (int) flight.sample(rows, 3, 0, 0)[1];
        require(group != 3 && group == rows[row][1], "playback stays in the new group");
        int index = row - CanyonPresets.row(group, 0);
        int next = CanyonPresets.row(group, (index + 1) % CanyonPresets.count(group));
        require(advance(flight, rows, 3, 0, 20) == next, "automatic cycle follows the new group");
        require(flight.changeGroup() && flight.nextPreset(), "accept a preset tap during the group blend");
        require(flight.sample(rows, 3, 0, 0)[0] == next, "rapid retarget keeps the visible pose");
        advance(flight, rows, 3, 0, 4);
        require(flight.sample(rows, 3, 0, 0)[1] != group, "preset tap follows the newest group");
        require(advance(flight, rows, 3, 1, 5) == CanyonPresets.row(3, 1), "changed starting preset overrides gesture");
    }

    private static void checkStockTransitions(float[][] rows) {
        checkAutomaticTurns(rows);
        checkGroupHeading(rows);
        checkSkyTransitions(rows);
        CanyonCamera camera = new CanyonCamera();
        // Blue 03 stock projection (RSX draw 917). Wide views retain this centre at the same height.
        float[] blue = rows[CanyonPresets.row(6, 2)];
        for (float aspect : new float[]{16f / 9, 6720f / 2560}) {
            camera.place(blue, aspect, 0, 0);
            double lens = 1 / Math.tan(Math.toRadians(.5 * blue[7]));
            double scale = (16. / 9) / aspect;
            require(Math.abs(camera.right[0] * lens / aspect + 1.177607 * scale) < .001 &&
                    Math.abs(camera.right[2] * lens / aspect + .676308 * scale) < .001 &&
                    Math.abs(camera.up[1] * lens - 2.166184) < .001 &&
                    Math.abs(camera.forward[2] - .778073) < .001, "Blue 03 projection axes");
        }
        for (int[] pair : new int[][]{{3, 2, 3, 9}, {3, 9, 3, 0}, {3, 0, 3, 1}, {5, 2, 3, 1}}) {
            CanyonFlight flight = new CanyonFlight();
            camera.place(flight.sample(rows, pair[0], pair[1], 0), 2, 0, 0);
            int frames = pair[0] == pair[2] ? 240 : 300;
            for (int frame = 0; frame < frames; frame++) {
                float x = camera.right[0], z = camera.right[2];
                float[] pose = flight.sample(rows, pair[2], pair[3], 1f / 60);
                camera.place(pose, 2, 0, 0);
                require(x * camera.right[0] + z * camera.right[2] > Math.cos(Math.toRadians(1.2)),
                        "preset turn should stay smooth at 60 fps");
            }
            float[] target = rows[CanyonPresets.row(pair[2], pair[3])];
            require(Math.abs(camera.right[2] - Math.sin(target[CanyonPresets.YAW])) < .00001,
                    "finish on the authored heading");
        }

        double[] grazingAngles = {0, 1. / 511, 2. / 511, 8. / 511, .1, .6};
        for (int[] pair : new int[][]{{1, 2, 1, 3}, {6, 0, 6, 1}, {4, 2, 6, 1}}) {
            CanyonFlight flight = new CanyonFlight();
            float[] pose = flight.sample(rows, pair[0], pair[1], 0);
            float[][] previous = new float[3][grazingAngles.length];
            int frames = pair[0] == pair[2] ? 240 : 1080;
            for (int frame = 0; frame <= frames; frame++) {
                for (int c = 0; c < 3; c++) {
                    for (int i = 0; i < grazingAngles.length; i++) {
                        float value = CanyonPalette.reflection(pose, c, grazingAngles[i]);
                        require(frame == 0 || Math.abs(value - previous[c][i]) < .012, "Canyon reflection flash");
                        previous[c][i] = value;
                    }
                }
                pose = flight.sample(rows, pair[2], pair[3], 1f / 60);
            }
        }
        for (float[] row : rows) for (int c = 0; c < 3; c++) {
            for (double angle : grazingAngles) {
                double stock = (Math.pow(angle, row[8 + c]) * row[11] + row[12]) * row[45];
                require(CanyonPalette.reflection(row, c, angle) == (float) stock, "retain settled reflection");
            }
            // Sample both endpoints and the steep part of the near-normal curves.
            for (double angle : new double[]{0, 1. / (1<<24), 1. / 1024, .11, .5, .99, .996, 1}) {
                int last = CanyonPalette.WIDTH - 1;
                double x = last * (1 - Math.sqrt(Math.sqrt(angle)));
                int left = Math.min(last - 1, (int) x);
                double a = CanyonPalette.reflection(row, c, CanyonPalette.grazingAt(left));
                double b = CanyonPalette.reflection(row, c, CanyonPalette.grazingAt(left + 1));
                double sampled = a + (b - a) * (x - left);
                require(Math.abs(sampled - CanyonPalette.reflection(row, c, angle)) < .003, "palette interpolation");
            }
        }
    }

    private static void checkGroupHeading(float[][] rows) {
        // Draw 867, 14:19:48. The eye fixes the blend phases independently of the view matrix.
        CanyonFlight flight = new CanyonFlight();
        CanyonCamera camera = new CanyonCamera();
        float[] p = null;
        for (int i = 0; i < 120 + 964; i++) flight.sample(rows, 6, 2, 1f / 60);
        for (int i = 0; i < 154; i++) p = flight.sample(rows, 4, 2, 1f / 60);
        camera.place(p, flight.orientation, 16f / 9, 0, 0);
        require(Math.abs(camera.eye[0] - 85.96225) < .001 && Math.abs(camera.eye[1] - 19.724) < .001 &&
                Math.abs(camera.eye[2] - 88.62279) < .001, "Blue to Volcano eye");
        require(Math.abs(camera.forward[0] + .59712595) < .00001 &&
                Math.abs(camera.forward[1] + .78856432) < .00001 &&
                Math.abs(camera.forward[2] - .1469928) < .00001, "Blue to Volcano heading");
        double[] heading = flight.orientation.clone();
        flight.sample(rows, 4, 2, 0);
        camera.place(p, flight.orientation, .45f, .5f, -.5f);
        require(Arrays.equals(heading, flight.orientation), "tilt and redraw leave flight orientation alone");
    }

    private static void checkAutomaticTurns(float[][] rows) {
        CanyonCamera camera = new CanyonCamera();
        int yaw = CanyonPresets.YAW, pitch = CanyonPresets.PITCH;
        double minDot = Math.cos(Math.toRadians(.4));
        for (int group = 0; group < CanyonPresets.GROUP_NAMES.length; group++) {
            for (int i = 0; i < CanyonPresets.count(group); i++) {
                int next = (i + 1) % CanyonPresets.count(group);
                float[] a = rows[CanyonPresets.row(group, i)], b = rows[CanyonPresets.row(group, next)];
                String name = CanyonPresets.name(group, i);
                boolean arc = group == 5 || (group == 3 && (i == 2 || i == 9));
                CanyonFlight flight = new CanyonFlight();
                camera.place(a, 16f / 9, 0, 0);
                float[] right = camera.right.clone(), forward = camera.forward.clone();
                float[] p = a;
                for (int frame = 1; p != b && frame <= 20 * 60; frame++) {
                    p = flight.sample(rows, group, i, 1f / 60);
                    camera.place(p, 16f / 9, 0, 0);
                    require(dot(right, camera.right) > minDot && dot(forward, camera.forward) > minDot,
                            "automatic turn snapped at " + name);
                    System.arraycopy(camera.right, 0, right, 0, 3);
                    System.arraycopy(camera.forward, 0, forward, 0, 3);
                    if (!flight.moving()) continue;
                    if (!arc) {
                        double length = Math.hypot(Math.hypot(p[3] - p[0], p[4] - p[1]), p[5] - p[2]);
                        for (int axis = 0; axis < 3; axis++)
                            require(Math.abs(forward[axis] - (p[axis + 3] - p[axis]) / length) < .000001,
                                    "missed mixed target at " + name);
                    } else {
                        double t = group == 3 ? (frame / 60. - 4) / 12 : (frame / 60. - 2) / 18;
                        double weight = t * t * (3 - 2 * t);
                        double turn = Math.IEEEremainder(b[yaw] - a[yaw], 2 * Math.PI);
                        require(Math.abs(p[yaw] - a[yaw] - turn * weight) < .00001 &&
                                Math.abs(p[pitch] - a[pitch] - (b[pitch] - a[pitch]) * weight) < .00001,
                                "lost short arc at " + name);
                    }
                }
                require(p == b, "automatic turn did not finish at " + name);
            }
        }

        CanyonFlight flight = new CanyonFlight();
        advance(flight, rows, 6, 0, 11);
        float[] visible = flight.sample(rows, 6, 0, 0).clone();
        require(Math.abs(visible[CanyonPresets.GRAZING_RGB + 2] - .5) < .000001,
                "aiming must retain the Blue 01 to 02 reflection blend");
        require(flight.nextPreset() && Arrays.equals(visible, flight.sample(rows, 6, 0, 0)),
                "retarget from the visible automatic pose");
        advance(flight, rows, 6, 0, 2);
        float[] midway = flight.sample(rows, 6, 0, 0), blue03 = rows[CanyonPresets.row(6, 2)];
        require(Math.abs(midway[yaw] - .5 * (visible[yaw] + blue03[yaw])) < .000001 &&
                Math.abs(midway[pitch] - .5 * (visible[pitch] + blue03[pitch])) < .000001,
                "manual retarget keeps the four-second angle blend");
    }

    private static void checkSkyTransitions(float[][] rows) {
        CanyonCamera camera = new CanyonCamera();
        // Voyage 05/06 keep the whole mesh joined. Volvic 03 looks up at the loose tiles.
        for (int[] path : new int[][]{{3, 4, 5, 2, 18}, {3, 5, 5, 2, 18}, {5, 2, 3, 4, 12}, {5, 2, 3, 5, 12}}) {
            for (int fps : new int[]{60, 144}) {
                CanyonFlight flight = new CanyonFlight();
                CanyonTerrain terrain = new CanyonTerrain();
                float[] pose = flight.sample(rows, path[0], path[1], 0);
                terrain.advance(0, pose[6], pose[42], pose[41], .25f * pose[43], null, 0);
                float previous = pose[CanyonPresets.PITCH];
                float[] delta = new float[3];
                for (int frame = 0; frame < path[4] * fps; frame++) {
                    pose = flight.sample(rows, path[2], path[3], 1f / fps);
                    terrain.advance(1f / fps, pose[6], pose[42], pose[41], .25f * pose[43], null, 0);
                    float pitch = pose[CanyonPresets.PITCH];
                    require(Math.abs(pitch - previous) * fps < Math.toRadians(20), "abrupt Volvic pitch change");
                    previous = pitch;
                    if (pose[44] < 118) continue;
                    // The base of the centre column must stay in view until tiles rise in front of it.
                    // Portrait has the narrowest horizontal field. Wider views share the same vertical field.
                    camera.place(pose, .45f, 0, 0);
                    delta[0] = -terrain.rowSlides[((int) terrain.committed + 116 - 127) & 127] * pose[19] - camera.eye[0];
                    delta[1] = -camera.eye[1];
                    delta[2] = 116 - camera.eye[2];
                    double halfHeight = dot(delta, camera.forward) * Math.tan(Math.toRadians(.5 * pose[7]));
                    require(Math.abs(dot(delta, camera.up)) < halfHeight &&
                            Math.abs(dot(delta, camera.right)) < .45 * halfHeight, "silent terrain left the frame");
                }
                require(pose == rows[CanyonPresets.row(path[2], path[3])], "finish at the authored pose on time");
            }
        }
    }

    private static void checkSteeringRange(float[] preset, float aspect) {
        float[] pose = preset.clone();
        CanyonCamera camera = new CanyonCamera();
        for (int fov : new int[]{42, 60, 76, 149}) {
            pose[7] = fov;
            camera.place(pose, aspect, 1, 0);
            float yaw = -camera.forward[0] / camera.forward[2];
            float sideTravel = pose[0] - camera.eye[0];
            for (int direction : new int[]{-1, 1}) {
                camera.place(pose, aspect, 0, direction);
                float pitch = direction * camera.forward[1] / camera.forward[2];
                require(pitch >= yaw - .00001f && pitch <= .70001f, "vertical range at " + fov + "°");
                if (aspect >= 1) require(Math.abs(pitch - yaw) < .00001f, "matched landscape axes");
                require(direction * (camera.eye[1] - pose[1]) == sideTravel, "matched camera travel");
            }
        }
    }

    private static void checkPhoneTilt(float[] preset, float aspect) {
        float[] steep = preset.clone();
        steep[4] = 745; // Some Volvic shots look almost straight up.
        CanyonPresets.prepare(steep);
        for (float[] pose : new float[][] {preset, steep}) {
            for (boolean sideways : new boolean[] {true, false}) {
                double full = screenShift(pose, aspect, sideways, 1);
                require(full > .13 && full < (sideways ? .21 : .33), "15-degree tilt moves the view");
                require(Math.abs(2 * screenShift(pose, aspect, sideways, .5f) - full) < .001, "half strength");
                require(Math.abs(screenShift(pose, aspect, sideways, 0)) < .00001, "zero strength");
            }
        }
    }

    private static double screenShift(float[] pose, float aspect, boolean sideways, float strength) {
        boolean landscape = aspect > 1;
        float tilt = (float) Math.sin(Math.toRadians(15)), z = (float) Math.cos(Math.toRadians(15));
        float x = sideways ? tilt : 0, y = sideways ? 0 : tilt;
        PhoneMotion motion = new PhoneMotion(true);
        motion.start(landscape ? 1 : 0, 0);
        motion.gravity(0, 0, 1, 0);
        for (int i = 1; i <= 36; i++) {
            long time = i * 16_666_667L;
            motion.gravity(landscape ? -y : x, landscape ? x : y, z, time);
            motion.sample(time, strength);
        }
        CanyonCamera neutral = new CanyonCamera(), steered = new CanyonCamera();
        neutral.place(pose, aspect, 0, 0);
        steered.place(pose, aspect, motion.tiltX(), motion.tiltY());
        double lens = Math.tan(Math.toRadians(pose[7] * .5)) * (sideways ? aspect : 1);
        float[] axis = sideways ? steered.right : steered.up;
        return -dot(neutral.forward, axis) / (2 * lens * dot(neutral.forward, steered.forward));
    }

    private static float advance(CanyonFlight flight, float[][] rows, int group, int index, int seconds) {
        float value = 0;
        for (int i = 0; i < seconds * 60; i++) value = flight.sample(rows, group, index, 1f / 60)[0];
        return value;
    }

    private static float dot(float[] a, float[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static void require(boolean value, String reason) {
        if (!value) throw new AssertionError(reason);
    }
}
