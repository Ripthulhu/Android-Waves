package org.lgxmb.wallpaper;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import org.json.JSONArray;
import org.json.JSONObject;

/** Reproject new particles and check that they land on the current render mesh at their emitter coordinates. */
public final class ParticleSourceCheck {
    private static Field candidates(String name) throws ReflectiveOperationException {
        Field field = ParticleSimulation.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static double project(float[] matrix, int row, float[] particle, int offset) {
        return matrix[row] * (double) particle[offset] + matrix[row + 1] * (double) particle[offset + 1]
                + matrix[row + 2] * (double) particle[offset + 2] + matrix[row + 3];
    }

    public static void main(String[] args) throws Exception {
        JSONObject reference = new JSONObject(Files.readString(Path.of(args[0])));
        WaveSimulation wave = new WaveSimulation(reference);
        ParticleSimulation particles = new ParticleSimulation(reference, wave);
        particles.limit = ParticleSimulation.CAPACITY;
        Field countField = candidates("previousCount"), xyField = candidates("previousXY");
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
            for (int p = 0; p < particles.instanceCount; p++) {
                int at = p * 8;
                if (particles.instances[at + 3] != 0 || frame < 2) continue;
                double w = project(view, 12, particles.instances, at);
                double x = project(view, 0, particles.instances, at) / w;
                double y = project(view, 4, particles.instances, at) / w;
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
        }
        if (Math.min(normal, purple) < 100 || transition < 50) throw new AssertionError("Too few emitter samples");
        System.out.printf("Checked %d Home, %d fading and %d Purple wave births against the moving mesh%n",
                normal, transition, purple);
    }
}
