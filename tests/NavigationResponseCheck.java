package org.lgxmb.wallpaper;

import java.nio.file.Files;
import java.nio.file.Path;
import org.json.JSONArray;
import org.json.JSONObject;

public final class NavigationResponseCheck {
    private static int direction(JSONArray events, int tick) {
        for (int i = 0; i < events.length(); i++) {
            JSONArray event = events.getJSONArray(i);
            if (event.getInt(0) == tick) return event.getInt(1);
        }
        return 4;
    }
    private static void exact(double actual, double expected, String label) {
        if (actual != expected) throw new AssertionError(label + ": " + actual + " != " + expected);
    }

    private static void windDelay(JSONObject reference) throws Exception {
        ParticleSimulation particles = new ParticleSimulation(reference, new WaveSimulation(reference));
        particles.setNavigationEnabled(true);
        var responseField = ParticleSimulation.class.getDeclaredField("navigation");
        var windField = ParticleSimulation.class.getDeclaredField("iconWind");
        responseField.setAccessible(true);
        windField.setAccessible(true);
        NavigationResponse response = (NavigationResponse) responseField.get(particles);
        IconWind wind = (IconWind) windField.get(particles);
        particles.navigate(1);
        particles.advanceWithWave(1, 1, null, 0, 16_666_667L, 0);
        exact(response.strength, .03f, "Right impulse on the first worker tick");
        if (wind.active) throw new AssertionError("Icon wind started on the impulse tick");
        particles.navigate(2);
        particles.advanceWithWave(1, 1, null, 0, 16_666_667L, 0);
        exact(response.strength, .0594f, "Up impulse on the second worker tick");
        exact(wind.field[3 * (11 * 32 + 8) + 1], -61, "Right wind on the second worker tick");
        exact(wind.field[28], 0, "Up wind has not started yet");
        particles.advanceWithWave(1, 1, null, 0, 16_666_667L, 0);
        exact(wind.field[28], -124, "Up wind on the third worker tick");
    }

    public static void main(String[] args) throws Exception {
        // 3.01 guest instructions 0x6669c and 0x64a78, mixed-direction case.
        NavigationResponse mixed = new NavigationResponse();
        mixed.step(1); mixed.step(2);
        exact(mixed.strength, 0.05939999967813492, "up keeps building strength");
        exact(mixed.rotationY, 0, "up clears the horizontal axis");
        exact(mixed.brownian, 0.06384000182151794, "up adds no Brownian impulse");
        mixed.step(0);
        exact(mixed.rotationY, -0.000010290282261848915, "left uses strength accumulated by up");
        mixed.reset();
        mixed.step(2); mixed.step(3);
        exact(mixed.strength, 0.05939999967813492, "down keeps building strength");
        exact(mixed.brownian, 0, "vertical presses alone cause no Brownian impulse");

        JSONObject reference = new JSONObject(Files.readString(Path.of(args[0])));
        windDelay(reference);
        // The JS fixture covers the d-pad response alone. The live moving-icon
        // field has its own capture check.
        for (int i = 0; i < 4; i++) reference.getJSONArray("particleParams").put(0x8a0 + i, 0);
        JSONObject golden = new JSONObject(Files.readString(Path.of(args[1])));
        JSONArray responses = golden.getJSONArray("responseCases");
        for (int c = 0; c < responses.length(); c++) {
            JSONObject test = responses.getJSONObject(c);
            NavigationResponse response = new NavigationResponse();
            JSONArray samples = test.getJSONArray("samples"), events = test.getJSONArray("events");
            for (int tick = 0; tick < test.getInt("ticks"); tick++) {
                if (tick == test.optInt("reset", -1)) response.reset();
                response.step(direction(events, tick));
                exact(response.strength, samples.getDouble(tick * 3), test.getString("name") + " strength");
                exact(response.rotationY, samples.getDouble(tick * 3 + 1), "rotation");
                exact(response.brownian, samples.getDouble(tick * 3 + 2), "Brownian response");
                if (test.getString("name").equals("single right and decay"))
                    assert !response.rotating : "One original press stays under the rotation threshold";
            }
            System.out.println(test.getString("name") + ": exact direction response");
        }
        JSONArray cases = golden.getJSONArray("particleCases");
        for (int c = 0; c < cases.length(); c++) {
            JSONObject test = cases.getJSONObject(c);
            WaveSimulation wave = new WaveSimulation(reference);
            ParticleSimulation particles = new ParticleSimulation(reference, wave);
            particles.limit = 4096;
            particles.setNavigationEnabled(true);
            float seconds = (float) test.getDouble("seconds");
            for (int frame = 0; frame < test.getInt("frames"); frame++) {
                if (frame == test.optInt("reset", -1)) particles.resetNavigation();
                if (frame == test.optInt("disable", -1)) particles.setNavigationEnabled(false);
                particles.navigate(direction(test.getJSONArray("events"), frame));
                wave.advance(seconds); particles.advance(seconds);
            }
            if (particles.instanceCount != test.getInt("count")) throw new AssertionError(test.getString("name") + " particle count differs");
            JSONArray expected = test.getJSONArray("instances");
            double error = 0;
            for (int i = 0; i < expected.length(); i++) {
                if (!Float.isFinite(particles.instances[i])) throw new AssertionError("Non-finite particle at " + i);
                error = Math.max(error, Math.abs(particles.instances[i] - expected.getDouble(i)));
            }
            if (error > .000001) throw new AssertionError(test.getString("name") + " particle error " + error);
            System.out.println(test.getString("name") + ": particle error " + error);
        }
        System.out.println("Navigation response checks passed");
    }
}
