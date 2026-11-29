// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Arrays;

/** A shared, 60 Hz simulation of the 250 repelling sites in the Alien Contact instrument layers. */
final class AlienCells {
    static final int SITES = 250;
    final float[] x = new float[SITES], y = new float[SITES];
    private final float[] vx = new float[SITES], vy = new float[SITES];
    private final float[] fx = new float[SITES], fy = new float[SITES];
    private final MusicEnvelope[] speed = new MusicEnvelope[4];
    static final int[] NOTE_BANDS = {1,1,7,2};
    int frame;

    AlienCells() {
        for (int i = 0; i < SITES; i++) {
            x[i] = (float) (1930 * random(3*i+1) - 965);
            y[i] = (float) (1090 * random(3*i+2) - 545);
            double angle = 2 * Math.PI * random(3*i+3);
            vx[i] = (float) Math.cos(angle);
            vy[i] = (float) Math.sin(angle);
        }
        for (int i = 0; i < speed.length; i++) speed[i] = new MusicEnvelope();
    }

    private static double random(int n) {
        n ^= n << 13;
        return 1 - ((n * (n * n * 15731 + 789221) + 1376312589) & 0x7fffffff) / 2147483648.;
    }

    void step(MusicBands bands) {
        float activation = 0;
        for (int i = 0; i < speed.length; i++) {
            boolean on = bands.input(i, NOTE_BANDS[i]) >= .5f;
            float value = speed[i].pulse(on, true, 21, 21, 21, MusicEnvelope.BACK);
            activation = Math.max(activation, value);
        }
        float distance = .016f * (21 + 40 * activation);
        for (int i = 0; i < SITES; i++) {
            x[i] += distance * vx[i];
            y[i] += distance * vy[i];
            if (Math.abs(x[i]) >= 1170) { x[i] = Math.copySign(1170, x[i]); vx[i] = -vx[i]; }
            if (Math.abs(y[i]) >= 666) { y[i] = Math.copySign(666, y[i]); vy[i] = -vy[i]; }
        }
        Arrays.fill(fx,0);
        Arrays.fill(fy,0);
        for (int i = 0; i < SITES; i++) {
            float xi = x[i], yi = y[i], pushX = fx[i], pushY = fy[i];
            for (int j = i+1; j < SITES; j++) {
                float dx = xi - x[j], dy = yi - y[j];
                float square = dx*dx + dy*dy;
                if (square < .001f) continue;
                float weight = 1000000f / (square * square);
                float sx = dx * weight, sy = dy * weight;
                pushX += sx; pushY += sy;
                fx[j] -= sx; fy[j] -= sy;
            }
            fx[i] = pushX; fy[i] = pushY;
        }
        for (int i = 0; i < SITES; i++) {
            float px = x[i] + fx[i], py = y[i] + fy[i];
            float edge = Math.max(Math.abs(px)/960, Math.abs(py)/540);
            float pull = 1000 * edge * edge / Math.max(.001f, px*px + py*py);
            x[i] = px * (1 - pull);
            y[i] = py * (1 - pull);
        }
        frame++;
    }

    /** Clip each cell against bisectors. Last frame's nearest neighbors give a tight bound early. */
    static final class Mesh {
        static final int STRIDE = 7;
        // A clipped planar Voronoi diagram has fewer than 6N + 4 directed edges.
        final FloatBuffer triangles = ByteBuffer.allocateDirect((6*SITES+4)*STRIDE*4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        private final int[][] neighbors = new int[SITES][12];
        private final int[] nearCount = new int[SITES], used = new int[SITES];
        private final boolean[] inside = new boolean[SITES];
        private final float[][] cx = new float[2][SITES+4], cy = new float[2][SITES+4];
        private int count, side;
        private float radiusSq;

        int update(AlienCells cells) {
            triangles.clear();
            Arrays.fill(used, -1);
            // Cell and line masks end at 1200 x 800. A guard band keeps edges outside the image.
            final float boundX = 1440, boundY = 1000;
            for (int i = 0; i < SITES; i++) {
                inside[i] = Math.abs(cells.x[i]) <= boundX && Math.abs(cells.y[i]) <= boundY;
            }
            for (int i = 0; i < SITES; i++) {
                if (!inside[i]) continue;
                float x = cells.x[i], y = cells.y[i];
                // Reflections can clamp two sites onto the same corner for one update.
                boolean duplicate = false;
                for (int j = 0; j < i && !duplicate; j++) {
                    duplicate = x == cells.x[j] && y == cells.y[j];
                }
                if (duplicate) continue;
                side = 0; count = 4; radiusSq = Float.POSITIVE_INFINITY;
                // Pad beyond all sites, so even a site outside the canvas lies inside its polygon.
                cx[0][0] = cx[0][3] = -boundX - x; cx[0][1] = cx[0][2] = boundX - x;
                cy[0][0] = cy[0][1] = -boundY - y; cy[0][2] = cy[0][3] = boundY - y;
                int previous = nearCount[i], kept = 0;
                for (int n = 0; n < previous; n++) {
                    int j = neighbors[i][n];
                    used[j] = i;
                    if (inside[j] && clip(cells.x[j]-x, cells.y[j]-y)) neighbors[i][kept++] = j;
                }
                for (int j = 0; j < SITES; j++) {
                    if (inside[j] && j != i && used[j] != i && clip(cells.x[j]-x, cells.y[j]-y)) {
                        if (kept < neighbors[i].length) neighbors[i][kept++] = j;
                        else neighbors[i][j % kept] = j;
                    }
                }
                nearCount[i] = kept;
                for (int a = 0; a < count; a++) {
                    int b = a+1 == count ? 0 : a+1;
                    triangles.put(x).put(y).put(cx[side][a]).put(cy[side][a])
                            .put(cx[side][b]).put(cy[side][b]).put(i);
                }
            }
            triangles.flip();
            return triangles.remaining() / STRIDE;
        }

        private boolean clip(float dx, float dy) {
            float distanceSq = dx*dx + dy*dy;
            if (distanceSq >= 4*radiusSq || distanceSq < .000001f) return false;
            float mid = distanceSq * .5f;
            float[] xs = cx[side], ys = cy[side];
            boolean intersects = false;
            for (int i = 0; i < count && !intersects; i++) intersects = xs[i]*dx + ys[i]*dy > mid;
            if (!intersects) return false;
            float[] outX = cx[1-side], outY = cy[1-side];
            int len = 0, prev = count-1;
            float before = xs[prev]*dx + ys[prev]*dy - mid;
            for (int i = 0; i < count; i++) {
                float after = xs[i]*dx + ys[i]*dy - mid;
                if ((before > 0) != (after > 0)) {
                    float t = before / (before-after);
                    outX[len] = xs[prev] + t * (xs[i]-xs[prev]);
                    outY[len++] = ys[prev] + t * (ys[i]-ys[prev]);
                }
                if (after <= 0) { outX[len] = xs[i]; outY[len++] = ys[i]; }
                prev = i; before = after;
            }
            count = len; side = 1-side; radiusSq = 0;
            for (int i = 0; i < len; i++) radiusSq = Math.max(radiusSq, outX[i]*outX[i] + outY[i]*outY[i]);
            return true;
        }
    }
}
