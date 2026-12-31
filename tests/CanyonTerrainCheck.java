package org.lgxmb.wallpaper;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class CanyonTerrainCheck {
    public static void main(String[] args) throws Exception {
        checkSurfaceDetail();
        int halfWide = SceneProjection.filterExtent(1280, 540);
        require(CanyonRenderer.seedMip(halfWide, 512) == 1, "prefilter 540 rows before the 288-row cone");
        require(CanyonRenderer.seedMip(halfWide, 640) == 1, "prefilter 540 rows before the 360-row cone");
        require(CanyonRenderer.seedMip(640, 640) == 0, "native cone should keep full resolution");
        require(CanyonRenderer.seedMip(3840, 512) == 3, "prefilter 4K highlights");
        CanyonTerrain low = new CanyonTerrain(), high = new CanyonTerrain();
        float[] stereo = new float[128];
        // The bass bins meet at the two outer walls. Treble meets in the centre.
        stereo[0] = 1;
        stereo[64] = 1;
        for (int i = 0; i < 60; i++) low.advance(1f / 60, 20, .9f, stereo);
        Arrays.fill(stereo, 0);
        stereo[63] = stereo[127] = 1;
        for (int i = 0; i < 30; i++) high.advance(1f / 30, 20, .9f, stereo);
        require(low.committed == 20 && high.committed == 20, "rows per second");
        int base = 20 * 128;
        require(low.rows[base] > 0 && low.rows[base + 127] > 0, "left and right bass");
        require(Math.abs(low.rows[base + 64]) < 1e-8f, "isolated walls");
        require(high.rows[base + 64] > .1f && Math.abs(high.rows[base + 127]) < 1e-8f, "treble floor");
        // A long frame can commit several rows from the same spectrum.
        CanyonTerrain batched = new CanyonTerrain(), regular = new CanyonTerrain();
        for (int i = 0; i < 5; i++) batched.advance(.1f, 40, .9f, stereo);
        for (int i = 0; i < 20; i++) regular.advance(.025f, 40, .9f, stereo);
        require(Arrays.equals(batched.rows, regular.rows), "capture cadence");
        CanyonTerrain sixty = new CanyonTerrain(), oneTwenty = new CanyonTerrain();
        for (int frame = 0; frame < 120; frame++) {
            Arrays.fill(stereo, frame % 18 < 9 ? .7f : .05f);
            sixty.advance(1f / 60, 20, .9f, stereo);
            oneTwenty.advance(1f / 120, 20, .9f, stereo);
            oneTwenty.advance(1f / 120, 20, .9f, stereo);
        }
        require(sixty.committed == oneTwenty.committed && Math.abs(sixty.fraction - oneTwenty.fraction) < .0001f,
                "120 Hz changes terrain travel");
        for (int i = 0; i < sixty.rows.length; i++) {
            require(Math.abs(sixty.rows[i] - oneTwenty.rows[i]) < .00001f, "120 Hz changes a spectrum ridge");
        }
        Arrays.fill(stereo, .02f);
        CanyonTerrain wide = new CanyonTerrain(), narrow = new CanyonTerrain();
        for (int i = 0; i < 60; i++) {
            wide.advance(1f / 60, 20, 5f, stereo);
            narrow.advance(1f / 60, 20, -1f, stereo);
        }
        require(wide.rows[base + 64] > narrow.rows[base + 64] * 8, "preset spectrum shaping");
        float energy = high.rows[base + 64];
        for (int i = 0; i < 60; i++) high.advance(1f / 60, 20, .9f, null);
        require(high.rows[40 * 128 + 64] < energy * .01f, "silence settles");
        checkSlowStart();
        checkResume();
        checkInterruptedSeed();
        checkRowRevisions();
        checkRowSlides();
        checkRowSpring();
        checkTimedRows();
        checkStalledRows();
        checkStartupHistory();
        checkSeedReveal();
        checkDetailTravel();
        float[][] presets = CanyonPresets.read(Files.readString(Path.of("app/src/main/assets/canyon-presets.csv")));
        checkRowTargets(presets);
        checkRipples();
        checkAudioLead(presets);
        checkPresetTravel(presets);
        for (int g = 0; g < CanyonPresets.GROUP_NAMES.length; g++) {
            require(CanyonPresets.otherGroup(g) != g, "group gesture changes groups");
            require(CanyonPresets.randomIndex(g) < CanyonPresets.count(g), "preset range");
        }
    }

    private static void checkAudioLead(float[][] presets) {
        int positive = 0;
        FloatBuffer image = FloatBuffer.allocate(4 * 128 * 128);
        for (int group = 0; group < CanyonPresets.GROUP_NAMES.length; group++) {
            for (int index = 0; index < CanyonPresets.count(group); index++) {
                CanyonTerrain terrain = new CanyonTerrain();
                float[] p = terrain.flight.sample(presets, group, index, 0).clone();
                int lead = terrain.flight.audioLeadMs(0);
                if (lead > 0) positive++;
                // A constant-speed time ruler with a full wrap. A nonzero
                // marker on the first frame keeps the startup fill separate.
                p[6] = 40;
                p[42] = 0;
                float[] levels = new float[128];
                for (int i = 1; i <= 192; i++) {
                    levels[127] = i / 256f;
                    terrain.advance(.025f, p, levels, 0);
                }
                image.clear();
                terrain.writeRows(image, 0, 128);
                float last = Float.POSITIVE_INFINITY;
                for (int age = 0; age < 128; age++) {
                    int slot = (192 - age) & 127;
                    float heard = 256 * image.get(4 * (128 * slot + 64) + 1);
                    require(heard < last && heard >= 192 - age && heard <= 192, "out-of-order Canyon audio");
                    if (age == 0) require(heard == 192, "latest live sound was delayed");
                    if (age * 25 >= 2 * lead)
                        require(Math.abs(heard - (192 - age + lead / 25f)) < .0001f, "Canyon row missed lead");
                    last = heard;
                }
            }
        }
        require(positive == 29, "29 presets have a music lead");
        CanyonFlight turn = new CanyonFlight();
        turn.sample(presets, 3, 0, 0);
        require(turn.audioLeadMs(0) == 0, "Voyage 01 holds its own timing");
        turn.nextPreset();
        require(turn.audioLeadMs(0) == 904, "manual turn selects Voyage 02 immediately");
        turn.sample(presets, 6, 3, 0);
        require(turn.audioLeadMs(0) == 1000, "Blue 04 on group switch");
        turn.sample(presets, 5, 0, 0);
        require(turn.audioLeadMs(0) == 0, "Volvic has no lead");
        checkDelayedOnset(presets, image);
        checkHorizonCrossing(presets, image);
        checkFastHorizon(presets, image);
    }

    private static void checkHorizonCrossing(float[][] presets, FloatBuffer image) {
        // Bir B 04 crosses one row every 60 frames at 144 Hz. Follow the first
        // live row as a loud neighbour arrives, then as it leaves the horizon.
        CanyonTerrain terrain = new CanyonTerrain();
        float[] p = terrain.flight.sample(presets, 1, 3, 0).clone();
        p[42] = 0;
        float[] levels = new float[128];
        int centre = 64 * 4;
        float height = 0, target = 0;
        for (int frame = 1; frame <= 240; frame++) {
            Arrays.fill(levels, frame == 120 ? 1f : .1f);
            terrain.advance(1f / 144, p, levels, 0);
            image.clear();
            terrain.writeRows(image, 1, 1);
            float nextHeight = image.get(centre), nextTarget = image.get(centre + 1);
            if (frame == 120 || frame == 180) {
                require(Math.abs(nextHeight - height) < .001f && Math.abs(nextTarget - target) < .001f,
                        "A new sample moved the horizon abruptly at frame " + frame);
            }
            if (frame == 150) require(nextTarget > .2f && nextTarget < .95f, "Lead must ease in between crossings");
            height = nextHeight;
            target = nextTarget;
        }
        float offset = terrain.flight.audioLeadMs(0) * .001f * p[6];
        require(Math.abs(target - (1 - .9f * (offset - 1))) < .00001f, "Slow rows must reach their full lead");
    }

    private static void checkFastHorizon(float[][] presets, FloatBuffer image) {
        // Blue 01 reveals its second row between frames 13 and 20 at 144 Hz.
        // The first row should accelerate into the note for the first half
        // of that reveal, without a one-frame spike when the lead cap lifts.
        CanyonTerrain terrain = new CanyonTerrain();
        float[] p = terrain.flight.sample(presets, 6, 0, 0).clone();
        p[42] = 0;
        float[] levels = new float[128];
        float previous = 0, step = 0;
        for (int frame = 1; frame <= 16; frame++) {
            Arrays.fill(levels, frame < 14 ? .1f : .9f);
            terrain.advance(1f / 144, p, levels, 0);
            if (frame < 13) continue;
            image.clear();
            terrain.writeRows(image, 1, 1);
            float target = image.get(64 * 4 + 1);
            if (frame > 13) {
                require(target - previous > step, "Blue 01 horizon jerk at frame " + frame);
                step = target - previous;
            }
            previous = target;
        }
    }

    private static void checkDelayedOnset(float[][] presets, FloatBuffer image) {
        CanyonTerrain terrain = new CanyonTerrain();
        float[] p = terrain.flight.sample(presets, 6, 3, 0).clone();
        p[6] = 20;
        p[42] = 0;
        float[] levels = new float[128], last = new float[128];
        for (int i = 0; i < 900; i++) terrain.advance(1f / 120, p, levels, 0);
        int partial = 0;
        for (int i = 1; i <= 360; i++) {
            long uploaded = terrain.revision, row = terrain.committed;
            levels[127] = i / 512f;
            terrain.advance(1f / 120, p, levels, 0);
            image.clear();
            terrain.writeRows(image, 0, 128);
            for (int slot = 0; slot < 128; slot++) {
                float value = image.get((slot * 128 + 64) * 4 + 1);
                if (value != last[slot]) {
                    require(terrain.rowRevisions[slot] > uploaded, "Stale upload on first sound after silence");
                    if (i > 260 && row == terrain.committed) partial++;
                }
                last[slot] = value;
            }
        }
        require(partial > 0, "Music must travel between slow row crossings");
    }

    private static void checkPresetTravel(float[][] presets) {
        FloatBuffer a = FloatBuffer.allocate(4 * 128), b = FloatBuffer.allocate(4 * 128);
        for (int group = 0; group < CanyonPresets.GROUP_NAMES.length; group++) {
            CanyonTerrain stock = new CanyonTerrain(), fast = new CanyonTerrain();
            // Compare every twelfth of a second through a complete automatic cycle,
            // then switch groups mid-blend.
            int cycle = 20 * CanyonPresets.count(group);
            for (int i = 0; i < (cycle + 8) * 12; i++) {
                int target = i < cycle * 12 ? group : i < (cycle + 3) * 12 ? 3 : 5;
                travel(stock, presets, target, 60);
                travel(fast, presets, target, 144);
                double gap = stock.committed - fast.committed + (double) stock.fraction - fast.fraction;
                require(Math.abs(gap) < .001, "terrain speed changed during a blend");
                int common = (int) Math.min(stock.committed, fast.committed) & 127;
                require(Math.abs(stock.rowSlides[common] - fast.rowSlides[common]) < .002f,
                        "slide at a row crossing changed with refresh rate");
                a.clear();
                b.clear();
                stock.writeRows(a, common, 1);
                fast.writeRows(b, common, 1);
                for (int k = 2; k < a.position(); k += 4) {
                    require(Math.abs(a.get(k) - b.get(k)) < .0002f && Math.abs(a.get(k + 1) - b.get(k + 1)) < .0004f,
                            "valley or scan target slipped during a blend");
                }
                require(Math.abs(Math.IEEEremainder(stock.detailPhase - fast.detailPhase, 1)) < .0002,
                        "surface detail slipped during a blend");
            }
        }
    }

    private static void travel(CanyonTerrain terrain, float[][] presets, int group, int hz) {
        for (int frame = 0; frame < hz / 12; frame++) {
            float[] p = terrain.flight.sample(presets, group, 0, 1f / hz);
            double previous = terrain.committed + (double) terrain.fraction;
            terrain.advance(1f / hz, p, null, 0);
            require(terrain.committed + (double) terrain.fraction > previous, "terrain held a frame");
        }
    }

    private static void checkRowSlides() {
        CanyonTerrain terrain = new CanyonTerrain();
        terrain.advance(0, 40, 0, 1, 2.125f, null, 0);
        for (float slide : terrain.rowSlides) require(slide == 2.125f, "starting pose fills the path");
        // Cross the row ring in a single draw. Each new row samples its own point on the ramp.
        for (int i = 0; i < 63; i++) terrain.advance(.05f, 40, 0, 1, 2.125f, null, 0);
        terrain.advance(.1f, 40, 0, 1, 4.125f, null, 0);
        for (int i = 0; i <= 4; i++) {
            require(Math.abs(terrain.rowSlides[(126 + i) & 127] - (2.125f + .5f * i)) < .00001f,
                    "historical slide at crossing " + i);
        }
        float[] path = terrain.rowSlides.clone();
        terrain.advance(0, 40, 0, 1, 9, null, 0);
        terrain.advance(.01f, 40, 0, 1, 4.325f, tone(187.5), 0);
        require(Arrays.equals(path, terrain.rowSlides), "redraws and music startup must preserve older offsets");
    }

    private static void checkTimedRows() {
        // The note lasts just one packet. A 30 Hz draw spans two crossings,
        // while a 120 Hz draw can see the note and commit no row at all.
        float[] reference = null;
        for (int fps : new int[]{60, 30, 120, 144}) {
            CanyonTerrain terrain = new CanyonTerrain();
            MusicSnapshots history = new MusicSnapshots();
            float[] sample = new float[128], frame = new float[128];
            long previous = 0;
            int packet = 0;
            for (int f = 1; f <= 3 * fps; f++) {
                long now = Math.round(f * 1e9 / fps);
                while ((packet + 1) * 10_000_000L <= now) {
                    packet++;
                    sample[36] = packet == 1 || packet == 231 || packet == 300 ? 1 : 0;
                    history.record(packet * 10_000_000L, sample);
                }
                history.readFrame(previous, now, frame);
                terrain.setCapture(history, previous);
                terrain.advance((now - previous) * 1e-9f, 49, -.439908f, 13.5254f, 0, frame, now);
                previous = now;
            }
            // 2.31 s lands on row 114 and the final packet lands exactly on row 147.
            require(terrain.committed == 147 && terrain.rows[114 * 128 + 36] > .03f
                    && height(terrain, 127, 36) > .03f, "short and boundary notes reach the terrain");
            if (reference == null) reference = terrain.rows;
            else require(Arrays.equals(reference, terrain.rows), "timestamped row samples at " + fps + " Hz");
        }
    }

    private static void checkStalledRows() {
        // After a 200 ms hitch the flight simulates only 100–200 ms. The first
        // row at 125 ms must not pull the discarded 70 ms packet back in.
        MusicSnapshots history = new MusicSnapshots();
        float[] bands = new float[128];
        bands[36] = 1;
        history.record(70_000_000L, bands);
        bands[36] = 0;
        history.record(80_000_000L, bands);
        bands[38] = 1;
        history.record(135_000_000L, bands);
        bands[38] = 0;
        history.record(145_000_000L, bands);
        CanyonTerrain terrain = new CanyonTerrain(), reference = new CanyonTerrain();
        history.readFrame(0, 200_000_000L, bands);
        terrain.setCapture(history, 0);
        terrain.advance(.1f, 40, 0, 1, 0, bands, 200_000_000L);
        reference.setCapture(history, 100_000_000L);
        reference.advance(.1f, 40, 0, 1, 0, bands, 200_000_000L);
        require(terrain.committed == 4 && Arrays.equals(terrain.rows, reference.rows), "Expired beat affected the terrain");
        require(terrain.rows[2 * 128 + 38] > 0, "Recent beat missed the second row");
    }

    private static void checkStartupHistory() {
        // Include first notes before, at and after the very first 16 Hz terrain crossing.
        // Compare the provisional rows as well as the ones the flight has already reached.
        for (long onset : new long[]{1_000_000L, 44_000_000L, 62_500_000L, 73_000_000L}) {
            float[] reference = null;
            for (int fps : new int[]{64, 30, 60, 90, 120, 144}) {
                CanyonTerrain terrain = new CanyonTerrain();
                MusicSnapshots history = new MusicSnapshots();
                float[] sample = new float[128], frame = new float[128];
                history.record(0, sample);
                long previous = 0;
                int packet = 0;
                for (int f = 1; f <= 2 * fps; f++) {
                    long now = Math.round(f * 1e9 / fps);
                    while (onset + packet * 10_000_000L <= now) {
                        Arrays.fill(sample, 0);
                        sample[5 + packet * 7 % 40] = .25f;
                        history.record(onset + packet * 10_000_000L, sample);
                        packet++;
                    }
                    history.readFrame(previous, now, frame);
                    terrain.setCapture(history, previous);
                    terrain.advance((now - previous) * 1e-9f, 16, 0, 1, 0, frame, now);
                    previous = now;
                }
                float sum = 0;
                for (int x = 0; x < 128; x++) sum += terrain.rows[85 * 128 + x];
                require(terrain.committed == 32 && sum > .20f, "startup rows missing");
                FloatBuffer data = FloatBuffer.allocate(4 * 128 * 128);
                terrain.writeRows(data, 0, 128);
                if (reference == null) reference = data.array();
                else require(Arrays.equals(reference, data.array()), "startup history at " + fps + " Hz, onset " + onset);
            }
        }
    }

    private static void checkSeedReveal() {
        // Follow the very last provisional row across the ring. At 2 s the
        // seed writer stops, but the live flight is still far from this row.
        for (int hz : new int[]{30, 60, 90, 120, 144}) {
            CanyonTerrain terrain = new CanyonTerrain();
            MusicSnapshots history = new MusicSnapshots();
            float[] levels = new float[128];
            FloatBuffer image = FloatBuffer.allocate(4 * 128);
            for (int i = 0; i < 127; i++) terrain.advance(.0625f, 16, 0, levels);
            long previous = 0, packet = 5_000_000L;
            float last = .1f;
            long settled = 0;
            for (int f = 1; f <= 3 * hz; f++) {
                long now = Math.round(f * 1e9 / hz);
                while (packet <= now) {
                    Arrays.fill(levels, packet < 1_000_000_000L ? .1f : .9f);
                    history.record(packet, levels);
                    packet += 10_000_000L;
                }
                terrain.setCapture(history, previous);
                terrain.advance((now - previous) * 1e-9f, 16, 0, 1, 0, levels, now);
                previous = now;
                image.clear();
                terrain.writeRows(image, 127, 1);
                float y = image.get(0);
                require(Math.abs(y - image.get(1)) < .00001f, "scan and seeded surface separated");
                require(y >= last && y - last <= 5f / hz, "provisional ridge jumped at " + hz + " Hz");
                if (f == 2 * hz) require(y == .1f, "preview changed before its note");
                if (f * 5 >= 12 * hz) {
                    require(y == .9f, "last seeded note did not finish");
                    if (settled == 0) settled = terrain.rowRevisions[127];
                    require(terrain.rowRevisions[127] == settled, "finished seed still uploads");
                }
                last = y;
            }
        }
    }

    private static void checkSurfaceDetail() {
        int size = 128;
        ByteBuffer normals = CanyonRenderer.surfaceNormals(size);
        double total = 0;
        for (int line = 0; line < size; line++) {
            double across = 0, along = 0;
            for (int i = 0; i < size; i++) {
                double dx = (normals.get(2 * (i * size + line)) & 255) - 127.5;
                double dy = (normals.get(2 * (line * size + i) + 1) & 255) - 127.5;
                across += dx * dx;
                along += dy * dy;
            }
            require(Math.min(across, along) > 9 * size, "Canyon grain contains a flat grid line");
            total += across + along;
        }
        double rms = Math.sqrt(total / (2 * size * size));
        require(rms > 9 && rms < 10.3, "Canyon ripple contrast outside captured range");
        ByteBuffer fine = CanyonRenderer.surfaceNormals(512);
        double energy = 0, error = 0;
        int detailSteps = 0;
        for (int y = 0; y < 512; y++) for (int x = 0; x < 512; x++) {
            for (int c = 0; c < 2; c++) {
                int at = 2 * (y * 512 + x) + c;
                int value = fine.get(at) & 255;
                energy += (value - 127.5) * (value - 127.5);
                if (x % 4 == 0 && y % 4 == 0) {
                    int old = normals.get(2 * (y / 4 * size + x / 4) + c) & 255;
                    error += (value - old) * (value - old);
                } else if (x % 4 != 0 && value != (fine.get(at - 2) & 255)) {
                    detailSteps++;
                }
            }
        }
        require(Math.sqrt(energy / fine.capacity()) > 9 && Math.sqrt(energy / fine.capacity()) < 11,
                "finer grain keeps the material contrast");
        require(Math.sqrt(error / normals.capacity()) < 2.5 && detailSteps > fine.capacity() / 4,
                "finer grain keeps the original pattern and adds intermediate detail");
    }

    private static void checkSlowStart() {
        CanyonTerrain terrain = new CanyonTerrain();
        float[] bass = tone(187.5), treble = tone(6000);
        for (int i = 0; i < 180; i++) terrain.advance(1f / 60, 1.1f, -1.15f, null);
        require(terrain.revision == terrain.committed && height(terrain, 50, 3) == 0, "silent launch stays flat");
        long before = terrain.committed;
        terrain.advance(1f / 60, 1.1f, -1.15f, bass);
        require(terrain.committed == before && height(terrain, 50, 3) > .1f && terrain.audioHeightGain() == 0,
                "the first sample seeds the slow camera without a visible jump");
        for (int i = 1; i < 120; i++) terrain.advance(1f / 60, 1.1f, -1.15f, i < 60 ? bass : treble);
        require(terrain.audioHeightGain() == 1, "the terrain recovers its full height");
        require(terrain.committed == before + 2, "priming keeps the preset's travel speed");
        require(height(terrain, 42, 3) > 8 * height(terrain, 42, 36)
                && height(terrain, 80, 36) > 8 * height(terrain, 80, 3),
                "near and far ridges retain successive notes");
        // Finish the final provisional row before checking for redundant writes.
        for (int i = 0; i < 15; i++) terrain.advance(1f / 60, 1.1f, -1.15f, treble);
        long seededWrites = terrain.revision - terrain.committed;
        for (int i = 0; i < 12; i++) terrain.advance(.1f, 20, 0, null);
        terrain.advance(.1f, 20, 0, bass);
        require(terrain.revision - terrain.committed == seededWrites, "a short rest keeps the terrain history");
        for (int i = 0; i < 65; i++) terrain.advance(.1f, 20, 0, null);
        terrain.advance(1f / 60, 1.1f, 0, treble);
        require(terrain.revision - terrain.committed > seededWrites && height(terrain, 50, 36) > .1f,
                "music returning to a silent grid reaches the camera again");
        terrain.advance(.1f, 1.1f, 0, treble);
        require(terrain.audioHeightGain() > 0 && terrain.audioHeightGain() < .3f,
                "new ridges rise gradually after genuine silence");
    }

    private static void checkResume() {
        CanyonTerrain terrain = new CanyonTerrain(), hardSwitch = new CanyonTerrain();
        float[] quiet = new float[128], loud = new float[128], silence = new float[128];
        Arrays.fill(quiet, .4f);
        Arrays.fill(loud, .9f);
        for (int i = 0; i < 60; i++) {
            terrain.advance(.1f, 10, 0, 2, quiet);
            hardSwitch.advance(.1f, 10, 0, 2, quiet);
        }
        long committed = terrain.committed;
        double phase = terrain.detailPhase;
        float before = height(terrain, 127, 64);
        terrain.advance(.1f, 10, 0, 2, null);
        require(terrain.committed == committed + 1 && terrain.detailPhase != phase
                        && height(terrain, 127, 64) > .9f * before,
                "reconnecting keeps the terrain moving without losing the last ridges");
        for (int i = 1; i < 40; i++) terrain.advance(.1f, 10, 0, 2, null);
        for (int i = 0; i < 40; i++) hardSwitch.advance(.1f, 10, 0, 2, silence);
        require(height(terrain, 127, 64) < .02f, "a long gap lets old levels settle");
        terrain.advance(.1f, 10, 0, 2, loud);
        hardSwitch.advance(.1f, 10, 0, 2, loud);
        require(height(terrain, 127, 64) < .4f * height(hardSwitch, 127, 64),
                "the first live sample blends in after a cold reconnect");
        for (int i = 0; i < 15; i++) terrain.advance(.1f, 10, 0, 2, loud);
        require(Math.abs(height(terrain, 127, 64) - .9f) < .01f,
                "reconnecting restores the full response");
    }

    private static void checkInterruptedSeed() {
        CanyonTerrain terrain = new CanyonTerrain();
        float[] bass = tone(187.5), treble = tone(6000), silence = new float[128];
        terrain.advance(.1f, 1.1f, -1.15f, bass);
        float seeded = height(terrain, 50, 3);
        long seededWrites = terrain.revision - terrain.committed;
        for (int i = 0; i < 25; i++) terrain.advance(.1f, 1.1f, -1.15f, i % 2 == 0 ? null : silence);
        require(seeded > .1f && height(terrain, 50, 3) == seeded && terrain.revision - terrain.committed == seededWrites,
                "a capture gap must not erase the primed ridges");
        terrain.advance(.1f, 1.1f, -1.15f, treble);
        require(terrain.revision - terrain.committed == seededWrites, "an expired seed must not resume after a gap");

        Arrays.fill(silence, 1e-8f);
        for (int i = 0; i < 40; i++) terrain.advance(.1f, 40, 10.3f, silence);
        require(terrain.revision - terrain.committed == seededWrites, "numerical noise must not restart seeding");
        Arrays.fill(treble, .0005f);
        terrain.advance(.1f, 1.1f, 0, treble);
        require(terrain.revision - terrain.committed > seededWrites && height(terrain, 50, 36) > .0004f,
                "quiet music returning after an empty grid must seed the camera");
    }

    private static void checkRowRevisions() {
        CanyonTerrain terrain = new CanyonTerrain();
        for (int i = 0; i < 63; i++) terrain.advance(.1f, 20, 0, null);
        long beforeWrap = terrain.revision;
        terrain.advance(.1f, 40, 0, null);
        for (int row = 0; row < CanyonTerrain.SIZE; row++) {
            require((terrain.rowRevisions[row] > beforeWrap) == (row == 127 || row <= 2),
                    "ordinary commits mark only the rows written across the wrap");
        }
        long beforeSeed = terrain.revision;
        float[] bass = tone(187.5), treble = tone(6000);
        terrain.advance(.1f, 1.1f, 0, bass);
        for (long rowRevision : terrain.rowRevisions)
            require(rowRevision > beforeSeed, "the initial seed replaces every row");
        long betweenSeeds = terrain.revision;
        terrain.advance(.1f, 1.1f, 0, treble);
        for (int row = 0; row < CanyonTerrain.SIZE; row++) {
            require((terrain.rowRevisions[row] > betweenSeeds) == (row >= 9 && row <= 14),
                    "later seeds mark only the newly seeded rows");
        }
    }

    private static void checkRowSpring() {
        float[] loud = new float[128];
        Arrays.fill(loud, 2);
        CanyonTerrain early = new CanyonTerrain();
        early.advance(.05f, 10, 0, loud);
        early.advance(.05f, 10, 0, null);
        require(early.rows[128 + 64] == 0, "a note between commits must not drive the next row");

        CanyonTerrain onTime = new CanyonTerrain();
        onTime.advance(.05f, 10, 0, null);
        onTime.advance(.05f, 10, 0, loud);
        require(Math.abs(onTime.rows[128 + 64] - .2935775f) < .000001f,
                "first real row uses the normalized note and starts the spring from rest");
        require(Math.abs(onTime.rows[128] - .00924137f) < 1e-7f
                && Math.abs(onTime.rows[255] - .01385076f) < 1e-7f, "five passes clamp both ends");
        onTime.advance(0, 10, 0, loud);
        onTime.advance(.1f, 10, 0, null);
        require(onTime.committed == 2 && Math.abs(onTime.rows[256 + 64] - .30902177f) < .000001f,
                "the next row carries velocity and the previous filtered height");
        for (int i = 0; i < 240; i++) {
            onTime.advance(.1f, 10, 0, i % 40 < 20 ? loud : null);
            int offset = ((int) onTime.committed & 127) * 128;
            for (int x = 0; x < 128; x++) {
                float y = onTime.rows[offset + x];
                require(y > -.05f && y < 1.05f, "a sustained beat must keep the spring bounded");
            }
        }
    }

    private static void checkRipples() {
        float[] p = new float[CanyonPresets.SIZE], levels = new float[128];
        p[6] = 40;
        FloatBuffer a = FloatBuffer.allocate(4 * 128 * 4), b = FloatBuffer.allocate(a.capacity());
        for (float level : new float[]{1e-8f, .001f, 1}) {
            Arrays.fill(levels, level);
            CanyonTerrain single = new CanyonTerrain(), split = new CanyonTerrain();
            single.advance(.1f, p, levels, 0);
            for (int i = 0; i < 4; i++) split.advance(.025f, p, levels, 0);
            single.writeRows(a.clear(), 1, 4);
            split.writeRows(b.clear(), 1, 4);
            float limit = level < 1e-5f ? 0 : Math.min(.02f, level), sum = 0;
            for (int i = 3; i < a.capacity(); i += 4) {
                float ripple = a.get(i);
                require(ripple >= 0 && ripple <= limit && ripple == b.get(i), "Ripple must follow the terrain row");
                sum += ripple;
            }
            require(Math.abs(sum / 512 - .5f * limit) <= .05f * limit, "Captured ripple mean");
        }
    }

    private static void checkRowTargets(float[][] presets) {
        FloatBuffer data = FloatBuffer.allocate(4 * 128 * 4);
        CanyonTerrain steady = new CanyonTerrain();
        steady.advance(0, presets[CanyonPresets.row(0, 0)], null, 0);
        steady.writeRows(data, 127, 1);
        require(Math.abs(data.get(2) - 2.9078366f) < .00001f && Math.abs(data.get(3) - 3.3122562f) < .00001f,
                "Bir A 01 starts with a settled wall and its independent scan target");

        CanyonTerrain terrain = new CanyonTerrain();
        float[] p = new float[CanyonPresets.SIZE], levels = new float[128];
        p[6] = 40;
        p[21] = 3;
        p[23] = 1;
        terrain.advance(0, p, levels, 0);
        // Sweep a uniform valley from zero to four in one long draw.
        p[20] = 4;
        terrain.advance(.1f, p, levels, 0);
        data.clear();
        terrain.writeRows(data, 1, 4);
        require(data.position() == 4 * 128 * 4, "four channels per sample");
        for (int i = 0; i < 4; i++) {
            int at = 4 * (128 * i + 64);
            require(Math.abs(data.get(at + 3) - (i + 1)) < .00001f, "sample the valley at each crossing");
            require(data.get(at) == 0 && data.get(at + 1) == 0, "the valley cannot seed the audio");
        }
        int centre = 4 * 64;
        float wall = data.get(centre + 2);
        require(Math.abs(wall - .2935775f) < .000001f, "profile enters the spring before smoothing");
        p[20] = 0;
        levels[127] = 2;
        terrain.advance(.025f, p, levels, 0);
        data.clear();
        terrain.writeRows(data, 1, 1);
        require(terrain.audioHeightGain() == 0 && data.get(centre + 2) == wall
                && Math.abs(data.get(centre + 3) - 1) < .00001f, "music startup keeps the earlier valley");
        require(data.get(centre + 1) == 1, "the startup fill preserves the undamped target");
        data.clear();
        terrain.writeRows(data, 5, 1);
        require(data.get(centre + 1) == 1 && data.get(centre - 3) == 0 && data.get(centre + 5) == 0,
                "the scan sees the normalized note before damping and smoothing");
        require(Math.abs(data.get(centre - 4) - .065402985f) < 1e-7f
                && Math.abs(data.get(centre) - .06789036f) < 1e-7f
                && Math.abs(data.get(centre + 4) - .050088644f) < 1e-7f,
                "the asymmetric impulse uses the updated left neighbour");
    }

    private static float[] tone(double hz) {
        byte[] samples = new byte[512];
        for (int i = 0; i < samples.length; i++)
            samples[i] = (byte) (128 + Math.round(96 * Math.sin(i * 2 * Math.PI * hz / 48000)));
        float[] output = new float[128];
        new CanyonSpectrum().analyze(samples, 48000, output);
        return output;
    }

    private static void checkDetailTravel() {
        // Stock UV reaches 1 at row 127. Crossing the ring must not restart the pattern.
        CanyonTerrain wrap = new CanyonTerrain();
        for (int i = 0; i < 128; i++) wrap.advance(.0625f, 16, 0, 1, null);
        require(Math.abs(wrap.detailPhase - 1. / 127) < 1e-8, "one full ring spans 128/127 texture repeats");
        // Voyage 07 to 08 changes the scale from 13.5254 to 1.8 in five seconds.
        for (int hz : new int[]{30, 60, 120}) {
            CanyonTerrain recent = new CanyonTerrain(), old = new CanyonTerrain();
            for (int i = 0; i < 1000; i++) old.advance(.1f, 50, 0, null);
            float start = 13.5254f, end = 1.8f;
            recent.advance(0, 22, 0, start, null);
            old.advance(0, 22, 0, start, null);
            double offset = (5000. * start / (CanyonTerrain.SIZE - 1)) % 1.;
            require(Math.abs(old.detailPhase - offset) < 1e-7, "fixed-scale detail matches the original phase");
            for (int i = 1; i <= 5 * hz; i++) {
                float t = i / (5f * hz);
                float scale = start + (end - start) * (t * t * (3 - 2 * t));
                recent.advance(1f / hz, 22, 0, scale, null);
                old.advance(1f / hz, 22, 0, scale, null);
                double difference = old.detailPhase - recent.detailPhase - offset;
                require(Math.abs(difference - Math.rint(difference)) < 1e-6, "old travel changes the blend's UV speed");
                double hold = old.detailPhase;
                old.advance(0, 22, 0, scale, null);
                require(old.detailPhase == hold, "a second surface advanced the texture");
            }
            double expected = (5. * 22 * (start + end) * .5 / (CanyonTerrain.SIZE - 1)) % 1.;
            require(Math.abs(recent.detailPhase - expected) < .00002, "texture travel changes with refresh rate");
        }
    }

    private static float height(CanyonTerrain terrain, int z, int x) {
        int row = ((int) terrain.committed + z - 127) & 127;
        return terrain.rows[row * 128 + x];
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
