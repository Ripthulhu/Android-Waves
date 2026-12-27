package org.lgxmb.wallpaper;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.json.JSONArray;
import org.json.JSONObject;

public final class WaveMeshCheck {
    public static void main(String[] args) throws Exception {
        for (int grid : new int[]{64, 128}) {
            short[] indices = WaveRenderer.meshIndices(grid);
            int cells = grid - 1, a = -1, b = -1, count = 0;
            boolean[] triangles = new boolean[cells * cells * 2];
            ByteBuffer bytes = ByteBuffer.allocate(indices.length * 2);
            for (short index : indices) {
                bytes.putShort(index);
                int c = index & 0xffff;
                if (c == 0xffff) { a = -1; b = -1; continue; }
                assert c < grid * grid;
                if (a >= 0) {
                    int corner, half;
                    if (b == a + grid && c == a + 1) { corner = a; half = 0; }
                    else if (a == b + grid - 1 && c == b + grid) { corner = b - 1; half = 1; }
                    else throw new AssertionError("Unexpected strip diagonal");
                    int triangle = 2 * (corner / grid * cells + corner % grid) + half;
                    assert !triangles[triangle];
                    triangles[triangle] = true;
                    count++;
                }
                a = b; b = c;
            }
            assert count == triangles.length;
            if (grid == 128) {
                // RSX command 1371, after converting its 35,306 indices to unsigned shorts.
                String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.array()));
                assert hash.equals("82eaf6d865bdf1090ec45e4c5c3d7b1b0664d22a30ae7c2851036cf4debcd10d");
            }
        }
        verifyEveningGeometry();
        System.out.println("Wave mesh matches every stock triangle, both detail levels and the evening transform");
    }

    private static void verifyEveningGeometry() throws Exception {
        JSONObject ref = new JSONObject(Files.readString(Path.of("app/src/main/assets/reference.json")));
        double[] basis = WaveSimulation.array(ref.getJSONArray("basis"), 512);
        WaveSimulation wave = new WaveSimulation(ref);
        wave.setHomeProfile(1.2f, 3f, -1.83395f, 18.1208f - 8.1208f * .082455f, .1f);

        // Replay the same sheet with the saved xmb-after model and FFD settings.
        // The captured matrix is independent of the runtime axis-angle rotation.
        ref.getJSONObject("wave").put("matrix", new JSONArray(new float[]{
                1.1275878f, .03135193f, .02901242f, .02900662f,
                -.02659178f, 1.9140682f, .29791775f, .2978582f,
                .025977504f, .59845805f, -.9543601f, -.9541694f,
                -9.251244f, -2.183073f, 8.20453f, 8.40287f}));
        ref.getJSONObject("settings").put("FFD SCALE2 Y", 1.2).put("FFD SCALE2 Z", 3)
                .put("FFD PARAM 1", -1.83395).put("PERTURBATION", .1);
        WaveSimulation expected = new WaveSimulation(ref);
        float[] a = new float[4], b = new float[4];
        for (float seconds : new float[]{0, .5f}) {
            wave.advance(seconds);
            expected.advance(seconds);
            int visible = 0;
            for (int y = 0; y < 128; y++) for (int x = 0; x < 128; x++) {
                wave.meshPoint(x, y, basis, a);
                expected.meshPoint(x, y, basis, b);
                if (Math.abs(b[0]) > b[3] || Math.abs(b[1]) > b[3]) continue;
                visible++;
                double dx = 960 * (a[0]/a[3] - b[0]/b[3]);
                double dy = 540 * (a[1]/a[3] - b[1]/b[3]);
                assert Math.hypot(dx, dy) < .001 : "Evening projection drift at " + x + "," + y;
            }
            assert visible > 8000;
        }
    }
}
