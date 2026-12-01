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
            require(camera.forward[2] == 1 && camera.right[0] == 1 && camera.up[1] == 1, "neutral");
            checkSteeringRange(preset, aspect);
            checkPhoneTilt(preset, aspect);
            for (int x : new int[]{-1, 1}) for (int y : new int[]{-1, 1}) {
                camera.place(preset, aspect, x, y);
                require(camera.forward[0] * x > 0 && camera.forward[1] * y > 0, "steering direction");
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
        for (int fps : new int[]{30, 60, 120}) {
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
        CanyonCamera camera = new CanyonCamera();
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
            require(Math.abs(camera.right[2] + Math.sin(target[CanyonPresets.YAW])) < .00001,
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
        }
    }

    private static void checkSteeringRange(float[] preset, float aspect) {
        float[] pose = preset.clone();
        CanyonCamera camera = new CanyonCamera();
        for (int fov : new int[]{42, 60, 76, 149}) {
            pose[7] = fov;
            camera.place(pose, aspect, 1, 0);
            float yaw = camera.forward[0] / camera.forward[2];
            float sideTravel = camera.eye[0] - pose[0];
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
