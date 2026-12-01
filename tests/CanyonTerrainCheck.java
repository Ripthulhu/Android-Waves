package org.lgxmb.wallpaper;

import java.nio.ByteBuffer;
import java.util.Arrays;

public final class CanyonTerrainCheck {
    public static void main(String[] args) {
        checkSurfaceDetail();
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
        checkRowSpring();
        checkDetailTravel();
        for (int g = 0; g < CanyonPresets.GROUP_NAMES.length; g++) {
            require(CanyonPresets.otherGroup(g) != g, "group gesture changes groups");
            require(CanyonPresets.randomIndex(g) < CanyonPresets.count(g), "preset range");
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
        require(Math.abs(onTime.rows[128 + 64] - .2949585f) < .00001f,
                "first real row uses the normalized note and starts the spring from rest");
        onTime.advance(0, 10, 0, loud);
        onTime.advance(.1f, 10, 0, null);
        require(onTime.committed == 2 && Math.abs(onTime.rows[256 + 64] - .3103672f) < .00001f,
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

    private static float[] tone(double hz) {
        byte[] samples = new byte[512];
        for (int i = 0; i < samples.length; i++)
            samples[i] = (byte) (128 + Math.round(96 * Math.sin(i * 2 * Math.PI * hz / 48000)));
        float[] output = new float[128];
        new CanyonSpectrum().analyze(samples, 48000, output);
        return output;
    }

    private static void checkDetailTravel() {
        // Voyage 07 to 08 changes the scale from 13.5254 to 1.8 in five seconds.
        for (int hz : new int[]{30, 60, 120}) {
            CanyonTerrain recent = new CanyonTerrain(), old = new CanyonTerrain();
            for (int i = 0; i < 1000; i++) old.advance(.1f, 50, 0, null);
            float start = 13.5254f, end = 1.8f;
            recent.advance(0, 22, 0, start, null);
            old.advance(0, 22, 0, start, null);
            double offset = (5000. * start / CanyonTerrain.SIZE) % 1.;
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
            double expected = (5. * 22 * (start + end) * .5 / CanyonTerrain.SIZE) % 1.;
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
