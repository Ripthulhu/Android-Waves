package org.lgxmb.wallpaper;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.HexFormat;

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
        System.out.println("Wave mesh matches every stock triangle and both detail levels");
    }
}
