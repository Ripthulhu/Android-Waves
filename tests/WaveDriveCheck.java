// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.json.JSONObject;

/** Compare the spring sheet before GPU deformation with the 3.01 captures. */
public final class WaveDriveCheck {
    private static double[] points(WaveSimulation wave, String name) throws Exception {
        var field = WaveSimulation.class.getDeclaredField(name);
        field.setAccessible(true);
        return (double[]) field.get(wave);
    }

    private static String hash(ByteBuffer buffer) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(buffer.array()));
    }

    public static void main(String[] args) throws Exception {
        JSONObject ref = new JSONObject(Files.readString(Path.of("app/src/main/assets/reference.json")));
        // output.bin, all 361 interpolated and tapered XYZW points in guest byte order.
        double[] output = points(new WaveSimulation(ref), "output");
        ByteBuffer sheet = ByteBuffer.allocate(output.length * Float.BYTES);
        for (double value : output) sheet.putFloat((float) value);
        assert hash(sheet).equals("11e140c72076ed50bb6ed268f6f9115dbb86a589c13ab5c9a667042389425cbf")
                : "Tapered sheet differs from the capture";

        // Smoothed clock at wave+0x2c4 and the 19 pinned Y,Z pairs from
        // the Home seed, active and paused music, then Home after playback.
        float[] clocks = {.53500253f, 3.6663308f, 4.717999f, 5.821641f};
        String[] pins = {
            "fc9614d2cc5418b35ff99b4f7f38ce296da3c2a4851efecf1438f45c5942d3c4",
            "05a3ea8e41233d7f447cba015e4192f95d61581d8d9752b441be48a6d7261b9e",
            "f9b824135c97434c586afcab6f2647f26a90d1882e2de3e78c06cc813a0b55d8",
            "048b4b207f5141202af4d7a80f3605be0c4954529d5d59ae3af5035b7eff3460"
        };
        float dt = (float) ref.getJSONObject("settings").getDouble("TIMESTEP") * .0001f;
        for (int i = 0; i < clocks.length; i++) {
            // Arrange for the first tick to drive the pins at the captured clock.
            ref.getJSONObject("wave").put("smoothedClock", clocks[i]).put("clock", clocks[i] - dt);
            WaveSimulation wave = new WaveSimulation(ref);
            wave.advance(1f / 60);
            double[] p = points(wave, "p");
            ByteBuffer edge = ByteBuffer.allocate(19 * 2 * Float.BYTES);
            for (int at = 18 * 4; at < p.length; at += 19 * 4)
                edge.putFloat((float) p[at+1]).putFloat((float) p[at+2]);
            assert hash(edge).equals(pins[i]) : "Pinned edge differs at " + clocks[i];
        }
    }
}
