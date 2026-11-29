// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** The 128×128 mirrored noise field used by the strand and flock workers. */
final class FibreField {
    static final int SIZE = 128;
    private static final float[] KERNEL = {.006f, .061f, .242f, .383f, .242f, .061f, .006f};
    private final int[] permutation = new int[1024];
    private final float[] gx = new float[1024], gy = new float[1024];
    private final int[] shuffle = new int[32];
    private int random, previous;

    private FibreField(int seed) {
        random = seed;
        for (int i = 0; i < 8; i++) advance();
        for (int i = 0; i < shuffle.length; i++) shuffle[i] = advance();
        previous = shuffle[31];
        for (int i = 0; i < permutation.length; i++) {
            permutation[i] = i;
            // The generator also consumes a 1D and a 3D gradient at this point.
            next();
            int x = (next() & 2047) - 1024, y = (next() & 2047) - 1024;
            float inverse = (float) (1 / Math.hypot(x, y));
            gx[i] = x * inverse;
            gy[i] = y * inverse;
            next(); next(); next();
        }
        for (int i = 1023; i > 0; i--) {
            int other = next() & 1023, temp = permutation[i];
            permutation[i] = permutation[other];
            permutation[other] = temp;
        }
    }

    private int advance() { return random = random * 1664525 + 1013904223; }

    private int next() {
        int slot = previous & 31;
        previous = shuffle[slot];
        shuffle[slot] = advance();
        return previous;
    }

    private float noise(float x, float y) {
        int col = (int) x, row = (int) y;
        x -= col;
        y -= row;
        int a = permutation[col & 1023] + row, b = permutation[(col + 1) & 1023] + row;
        int tl = permutation[a & 1023], bl = permutation[(a + 1) & 1023];
        int tr = permutation[b & 1023], br = permutation[(b + 1) & 1023];
        float u = x * x * (3 - 2 * x), v = y * y * (3 - 2 * y);
        float top = (1-u) * (gx[tl]*x + gy[tl]*y) + u * (gx[tr]*(x-1) + gy[tr]*y);
        float bottom = (1-u) * (gx[bl]*x + gy[bl]*(y-1)) + u * (gx[br]*(x-1) + gy[br]*(y-1));
        return top + v * (bottom - top);
    }

    static float[] generate(int seed, int frequency) {
        FibreField generator = new FibreField(seed);
        float[] field = new float[SIZE * SIZE], filtered = new float[field.length];
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                for (int octave = 1; octave <= 8; octave *= 2) {
                    float scale = (float) (frequency * octave) / SIZE;
                    field[y * SIZE + x] += generator.noise(x * scale, y * scale) / octave;
                }
            }
        }
        for (int pass = 0; pass < 8; pass++) {
            System.arraycopy(field, 0, filtered, 0, field.length);
            for (int i = 0; i < SIZE; i++) {
                for (int edge = 0; edge < 7; edge++) {
                    filtered[i * SIZE + edge] = filter(field, i * SIZE, edge, 1);
                    filtered[i * SIZE + 127-edge] = filter(field, i * SIZE, 127-edge, 1);
                }
                filtered[i] = filter(field, i, 0, SIZE);
                filtered[127 * SIZE + i] = filter(field, i, 127, SIZE);
            }
            float[] swap = field; field = filtered; filtered = swap;
        }
        return field;
    }

    private static float filter(float[] field, int offset, int center, int stride) {
        float sum = 0;
        for (int i = 0; i < KERNEL.length; i++) {
            int index = Math.abs(center + i - 3);
            if (index >= SIZE) index = 2 * SIZE - 1 - index;
            sum += KERNEL[i] * field[offset + stride * index];
        }
        return sum;
    }
}
