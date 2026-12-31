package org.lgxmb.wallpaper;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.json.JSONArray;
import org.json.JSONObject;

/** Reverse each newborn's first step and reproject its launch point onto the current mesh. */
public final class ParticleSourceCheck {
    private static Field candidates(String name) throws ReflectiveOperationException {
        Field field = ParticleSimulation.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static double project(float[] matrix, int row, double[] origin) {
        return matrix[row] * origin[0] + matrix[row + 1] * origin[1]
                + matrix[row + 2] * origin[2] + matrix[row + 3];
    }

    private static void capturedBirth(JSONObject reference) throws Exception {
        // Desktop slot 1868 is the sole age-zero input. The original worker's
        // one-count accelerometer delta gives Brownian gain 0.239957869.
        ParticleSimulation particles = new ParticleSimulation(reference, new WaveSimulation(reference));
        assert particles.limit == 2048 && particles.instanceCount == 2025;
        particles.setPadSensors(0, 0, 0, 0, 1);
        particles.setPadSensors(0, 1f / 512, 0, 0, 1);
        particles.advanceWithWave(1, 1, null, 16_666_667, 16_666_667, 0);
        double[] state = (double[]) candidates("state").get(particles);
        assert particles.instanceCount == 2016;
        // The entire post-worker stack from dead_indices.bin, including this tick's retirements.
        int[] slots = (int[]) candidates("free").get(particles);
        assert slots.length == 2048 && candidates("freeCount").getInt(particles) == 32;
        assert Arrays.hashCode(Arrays.copyOf(slots, 32)) == 0x38f4518f : "Captured slot order changed";
        // Exact first surviving record and two lifetime scalars captured from
        // the worker. They differ from Java's default nearest float rounding.
        int[] first = {0xc116c344,0x3e27d654,0xc0136627,0x3f084d4d,0xbea5e1ad,0xbe795283,0x3f1f0c3d};
        for (int i=0; i<first.length; i++)
            assert Float.floatToRawIntBits((float)state[i]) == first[i] : "Worker component " + i;
        assert Float.floatToRawIntBits(particles.instances[3]) == 0x3f7fffff;
        assert Float.floatToRawIntBits(particles.instances[1837 * 8 + 3]) == 0x3dd8fcff;
        // Desktop draw 1091 sits on a half-float boundary. Check it and the
        // entire 2,016-record stream (0x204a0f00, packed XYZW expanded to float).
        assert Float.floatToRawIntBits(particles.instances[1091 * 8 + 7]) == 0x3d09e000;
        assert Arrays.hashCode(Arrays.copyOf(particles.instances, particles.instanceCount * 8))
                == 0x4059731f : "Captured sparkle stream changed";
        assert Math.abs(state[1868 * 12 + 3] - .00211902615) < 1e-9;
        float[] draw = {-5.3124638f, 1.2133522f, -6.8278317f, .105951302f};
        for (int i = 0; i < draw.length; i++)
            assert Math.abs(particles.instances[1837 * 8 + i] - draw[i]) < 1e-6 : "First compact draw " + i;
    }

    // Each age / age increment locates the worker tick when this particle
    // emerged. Replay the host schedule and check all surviving increments.
    // Unknown older births and spatial culls are allowed, missing survivors
    // are not. Exact historical wave positions are not needed for this test.
    private static void birthHistory(JSONObject reference) throws Exception {
        WaveSimulation wave = new WaveSimulation(reference);
        ParticleSimulation particles = new ParticleSimulation(reference, wave);
        Field count = candidates("previousCount"), freeCount = candidates("freeCount");
        Field counter = candidates("randomCounter"), trailX = candidates("trailX");
        Field trailY = candidates("trailY"), remaining = candidates("trailRemaining");
        var emit = ParticleSimulation.class.getDeclaredMethod("emit", int.class);
        emit.setAccessible(true);
        double[] state = (double[]) candidates("state").get(particles);
        double[] recorded = state.clone();
        int[] free = (int[]) candidates("free").get(particles);
        int available = freeCount.getInt(particles);
        assert counter.getInt(particles) == 158514 && count.getInt(particles) == 0;
        int verified = 0;
        // Two oldest alignments fit the single survivor at age 664 and
        // converge on draw 119090. Six more trail points before expiration.
        counter.setInt(particles, 118973);
        candidates("emitterTick").setInt(particles, 1);
        count.setInt(particles, 16);
        remaining.setInt(particles, 6);
        for (int tick = 664; tick >= 0; tick--) {
            freeCount.setInt(particles, available);
            wave.advance(1f / 60);
            emit.invoke(particles, 1);
            // Replay births reuse slots from the original capture.
            for (int i = 0; i < 2048; i++) {
                double age = recorded[i * 12 + 3], increment = recorded[i * 12 + 7];
                if (age < 0 || Math.round(age / increment) != tick) continue;
                boolean found = false;
                for (int j = freeCount.getInt(particles); j < available; j++)
                    if (state[free[j] * 12 + 7] == increment) found = true;
                assert found : "Unmatched age increment at tick " + tick + ", slot " + i;
                verified++;
            }
        }
        assert verified == 2025 && counter.getInt(particles) == 158514;
        assert remaining.getInt(particles) == 112 && trailX.getInt(particles) == 72
                && trailY.getInt(particles) == 0 && count.getInt(particles) == 0;
        // Project the next two batches from the recovered counter.
        for (int tick = 1; tick <= 2; tick++) {
            wave.advance(1f / 60);
            emit.invoke(particles, 1);
            int[] xy = (int[]) candidates("previousXY").get(particles);
            if (tick == 1) assert count.getInt(particles) == 1 && xy[0] == 72 && xy[1] == 0;
            else assert count.getInt(particles) == 16 && xy[0] == 39 && xy[1] == 57;
        }
    }


    private static void lifetime(JSONObject reference) throws Exception {
        ParticleSimulation particles = new ParticleSimulation(reference, new WaveSimulation(reference));
        double[] state = (double[]) candidates("state").get(particles);
        // Truncate every addition of the captured age increment. This is a
        // projection from the recorded input, not a second capture.
        for (int i = 0; i < 108; i++) particles.advanceWithWave(1, 1, null, 16_666_667, 16_666_667, 0);
        assert Float.floatToRawIntBits((float)state[1890 * 12 + 3]) == 0x3f7fff05;
        particles.advanceWithWave(1, 1, null, 16_666_667, 16_666_667, 0);
        assert state[1890 * 12 + 3] == -666;
    }

    private static void iridescence(JSONObject image) throws Exception {
        int width = image.getInt("width"), height = image.getInt("height");
        JSONArray rgba = image.getJSONArray("rgba");
        ByteBuffer pixels = WaveRenderer.iridescencePixels(width, height, rgba);
        assert pixels.isDirect() && pixels.remaining() == 128 * 128 * 4;
        // Off-axis body and glare samples share this map in Home (7652/8667) and Purple (7441/8445).
        assert pixels.getInt(4 * (108 * width + 23)) == 0xcf32c2ff : "Home sparkle colour";
        assert pixels.getInt(4 * (29 * width + 41)) == 0xd28437ff : "Purple sparkle colour";
        assert pixels.equals(WaveRenderer.iridescencePixels(width, height, rgba)) : "Texture changed on reload";
    }

    private static void lightingChange(JSONObject reference) throws Exception {
        WaveSimulation wave = new WaveSimulation(reference);
        ParticleSimulation particles = new ParticleSimulation(reference, wave);
        Field pending = candidates("previousCount");
        for (int frame = 0; frame < 60 && pending.getInt(particles) == 0; frame++) {
            wave.advance(1f / 60);
            particles.advance(1f / 60);
        }
        int count = pending.getInt(particles);
        assert count > 0;
        double[] positions = (double[]) candidates("previousPositions").get(particles);
        double[] original = positions.clone();
        BackgroundClock clock = new BackgroundClock();
        clock.update(0, java.util.TimeZone.getTimeZone("UTC"), 1, 2);
        particles.syncHomeProfile(clock);
        assert !Arrays.equals(original, positions) : "Night launches still came from the day sheet";
        clock.update(0, java.util.TimeZone.getTimeZone("UTC"), 1, 1);
        particles.syncHomeProfile(clock);
        assert count == pending.getInt(particles) && Arrays.equals(original, positions)
                : "A lighting toggle changed the emitter's motion or lost pending births";
    }

    public static void main(String[] args) throws Exception {
        JSONObject reference = new JSONObject(Files.readString(Path.of(args[0])));
        iridescence(reference.getJSONObject("iridescence"));
        capturedBirth(reference);
        lifetime(reference);
        birthHistory(reference);
        lightingChange(reference);
        interpolatedLight(reference);
        for (int hz : new int[]{90, 120, 144}) {
            subframes(reference, hz, 100, 0);
            subframes(reference, hz, 100, 1);
        }
        subframes(reference, 144, 133, 0);
        subframes(reference, 60, 75, 1);
        subframes(reference, 30, 200, 0);
        for (int limit : new int[]{500, 1000}) density(reference, limit);
        stockDensity(reference);
        WaveSimulation wave = new WaveSimulation(reference);
        ParticleSimulation particles = new ParticleSimulation(reference, wave);
        Field countField = candidates("previousCount"), xyField = candidates("previousXY");
        double[] state = (double[]) candidates("state").get(particles);
        double[] dt = (double[]) candidates("dt").get(particles);
        double[] origin = new double[3];
        double[] basis = WaveSimulation.array(reference.getJSONArray("basis"), 512);
        JSONArray projection = reference.getJSONArray("viewProjection");
        float[] view = new float[16];
        for (int r = 0; r < 4; r++) for (int c = 0; c < 4; c++)
            view[4*r + c] = (float) projection.getDouble(4*c + r);
        float[][] sources = new float[17][4]; // One batch and one train point per host tick.
        int normal = 0, transition = 0, purple = 0;
        for (int frame = 0; frame < 360; frame++) {
            float blend = Math.min(1f, Math.max(0f, (frame - 120) / 30f));
            wave.setMusicBlend(blend);
            wave.advance(1f / 60);
            int count = countField.getInt(particles);
            int[] xy = (int[]) xyField.get(particles);
            for (int i = 0; i < count; i++) wave.meshPoint(xy[i*2], xy[i*2+1], basis, sources[i]);
            particles.advance(1f / 60);
            int drawn = 0;
            for (int slot = 0; slot < state.length; slot += 12) {
                if (state[slot + 3] == -666) continue;
                int at = drawn++ * 8;
                if (frame == 0 || state[slot + 3] != state[slot + 7]) continue;
                double exact = 50 * state[slot + 7];
                float expected = (float) exact;
                if (expected > exact) expected = Math.nextDown(expected);
                assert particles.instances[at + 3] == expected : "First tick opacity";
                for (int k = 0; k < 3; k++)
                    origin[k] = particles.instances[at + k] - state[slot + 4 + k] * dt[k];
                double w = project(view, 12, origin);
                double x = project(view, 0, origin) / w;
                double y = project(view, 4, origin) / w;
                double nearest = Double.POSITIVE_INFINITY;
                for (int i = 0; i < count; i++) {
                    float[] s = sources[i];
                    // Error on the 1920x1080 reference screen. Both X and Y matter.
                    nearest = Math.min(nearest, Math.hypot((x - s[0] / s[3]) * 960, (y - s[1] / s[3]) * 540));
                }
                if (!(nearest < .25)) throw new AssertionError("Birth missed the moving sheet by " + nearest + " px");
                if (blend == 0) normal++;
                else if (blend == 1) purple++;
                else transition++;
            }
            assert drawn == particles.instanceCount;
        }
        if (Math.min(normal, purple) < 100 || transition < 50) throw new AssertionError("Too few emitter samples");
        System.out.printf("Checked %d Home, %d fading and %d Purple wave births against the moving mesh%n",
                normal, transition, purple);
    }

    private static void interpolatedLight(JSONObject reference) throws Exception {
        // A newborn, a fully lit particle and one fading away. All survive a
        // complete tick, so their two packed endpoints can be compared directly.
        JSONObject fixture = new JSONObject(reference.toString());
        JSONArray records = new JSONArray();
        for (double age : new double[]{0, .5, .99}) {
            for (double component : new double[]{0, 0, -5, age, .2, .1, 0, .004, 0, 0, 0, 1})
                records.put(component);
        }
        fixture.put("particles", records);
        ParticleSimulation fixed = new ParticleSimulation(fixture, new WaveSimulation(fixture));
        ParticleSimulation smooth = new ParticleSimulation(fixture, new WaveSimulation(fixture));
        float[] start = fixed.instances.clone();
        fixed.advance(1f / 60);
        assert fixed.instanceCount == 3 && fixed.instances[3] > 0 && fixed.instances[19] < start[19];
        for (int draw = 1; draw <= 4; draw++) {
            smooth.advanceWithWave(.25, 1, null, 0, 4_166_667, 0);
            assert smooth.instanceCount == 3;
            for (int at = 0; at < 24; at += 8) {
                assert !Arrays.equals(start, at+4, at+8, smooth.instances, at+4, at+8) : "Frozen spin";
                for (int k = at+3; k < at+8; k++) {
                    double expected = start[k] + (fixed.instances[k] - start[k]) * (draw / 4.);
                    assert Math.abs(smooth.instances[k] - expected) < 1e-6 : "Stepped glitter at draw " + draw;
                }
            }
            assert smooth.instances[0] > start[0] : "Newborn froze during its fade-in";
        }
        assert Arrays.equals(fixed.instances, smooth.instances) : "Subframes changed the next worker tick";
    }

    private static void stockDensity(JSONObject reference) throws Exception {
        // Leave one free slot. The trail fills it before the next batch arrives.
        JSONObject fixture = new JSONObject(reference.toString());
        JSONArray records = new JSONArray();
        for (int i = 0; i < 2047; i++)
            for (double component : new double[]{0, 0, -5, .5, 0, 0, 0, .001, 0, 0, 0, 1})
                records.put(component);
        fixture.put("particles", records);
        for (int blend : new int[]{0, 1}) {
            WaveSimulation wave = new WaveSimulation(fixture);
            wave.setMusicBlend(blend);
            ParticleSimulation particles = new ParticleSimulation(fixture, wave);
            particles.advanceWithWave(2, 1, null, 0, 33_333_333, 0);
            assert particles.instanceCount == 2048 : "Final sparkle slot unused";
            particles.advanceWithWave(1, 1, null, 0, 16_666_667, 0);
            assert particles.instanceCount == 2048 : "Batch exceeded stock density";
        }
    }

    private static void density(JSONObject reference, int limit) throws Exception {
        ParticleSimulation particles = new ParticleSimulation(reference, new WaveSimulation(reference));
        particles.advanceWithWave(.5, 1, null, 0, 8_333_333, 0);
        float[] visible = Arrays.copyOf(particles.instances, limit * 8);
        float[] anchors = Arrays.copyOf(particles.birthHeights, limit);
        particles.limit = limit;
        particles.advanceWithWave(0, 1, null, 0, 0, 0);
        assert particles.instanceCount == limit : "Hidden particles retained at startup";
        assert Arrays.equals(anchors, 0, limit, particles.birthHeights, 0, limit);
        assert Arrays.equals(visible, 0, visible.length, particles.instances, 0, visible.length)
                : "Density change replaced a visible particle";
        int births = 0;
        double[] state = (double[]) candidates("state").get(particles);
        Field previousCount = candidates("previousCount");
        // The 500-slot seed fills the pool until tick two retires two records.
        // Check the first candidate batch that finds space before integration.
        for (int frame = 0; frame < 4; frame++) {
            boolean available = particles.instanceCount < limit && previousCount.getInt(particles) > 0;
            particles.advanceWithWave(frame == 0 ? .5 : 1, 1, null, 0, 16_666_667, 0);
            assert particles.instanceCount <= limit;
            if (!available) continue;
            for (int i = 0; i < state.length; i += 12)
                if (state[i + 3] == state[i + 7]) births++;
            break;
        }
        assert births > 0 : "Hidden records blocked births at density " + limit;
        particles.limit = 500;
        particles.advanceWithWave(.25, 1, null, 0, 4_166_667, 0);
        assert particles.instanceCount <= 500 : "Lowering density retained hidden particles";
    }

    private static void subframes(JSONObject reference, int hz, int speed, float blend) throws Exception {
        WaveSimulation wave = new WaveSimulation(reference);
        wave.setMusicBlend(blend);
        // Independent meshes catch births that sample the end of a display frame
        // instead of the precise worker boundary within it.
        WaveSimulation stock = new WaveSimulation(reference);
        stock.setMusicBlend(blend);
        ParticleSimulation fixed = new ParticleSimulation(reference, stock);
        fixed.advance(0); // Apply the default density before the first partial frame.
        ParticleSimulation smooth = new ParticleSimulation(reference, wave);
        float[] previous = smooth.instances.clone();
        Field state = candidates("state");
        double[] fixedState = (double[]) state.get(fixed), smoothState = (double[]) state.get(smooth);
        long last = 0;
        int completed = 0;
        // Five seconds is an exact number of worker ticks at any integer speed percentage.
        for (int frame = 1; frame <= 5 * hz; frame++) {
            long now = Math.round(frame * 1e9 / hz);
            int tick = frame * 60 * speed / (hz * 100);
            int rev = smooth.revision;
            smooth.advanceWithWave((now-last) * 60e-9 * (speed / 100d), 1, null, now, now-last, 0);
            last = now;
            while (completed < tick) {
                stock.advance(1f / 60);
                fixed.advance(1f / 60);
                completed++;
            }
            int count = smooth.instanceCount;
            assert smooth.revision != rev && !Arrays.equals(previous, 0, count*8, smooth.instances, 0, count*8)
                    : "Repeated glitter frame at " + hz + " Hz, frame " + frame;
            assert fixed.instanceCount == count && Arrays.equals(fixed.birthHeights, 0, count, smooth.birthHeights, 0, count)
                    : "Births changed at " + hz + " Hz, " + speed + "%, frame " + frame;
            boolean aligned = frame * 60 * speed % (hz * 100) == 0;
            assert !aligned || Arrays.equals(wave.controls, stock.controls)
                    : "Mesh changed at " + hz + " Hz, " + speed + "%, frame " + frame;
            assert Arrays.equals(fixedState, smoothState) : "Changed worker state at " + hz + " Hz";
            assert !aligned || Arrays.equals(smooth.instances, 0, count*8, fixed.instances, 0, count*8)
                    : "Changed native sample at " + hz + " Hz";
            rev = smooth.revision;
            System.arraycopy(smooth.instances, 0, previous, 0, count*8);
            smooth.advance(0);
            assert rev == smooth.revision && Arrays.equals(previous, 0, count*8, smooth.instances, 0, count*8);
        }
    }
}
