// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Arrays;

/** A shared, 60 Hz simulation of the 250 repelling sites in the Alien Contact instrument layers. */
final class AlienCells {
    static final int SITES = 250;
    private static final float LIMIT_X = 1170, LIMIT_Y = 666;
    final float[] x = new float[SITES], y = new float[SITES];
    private final float[] vx = new float[SITES], vy = new float[SITES];
    private final float[] fx = new float[SITES], fy = new float[SITES];
    private final MusicEnvelope[] speed = new MusicEnvelope[4];
    private final boolean background;
    static final int[] NOTE_BANDS = {1,1,7,2};
    int frame;

    AlienCells() {
        this(false);
    }

    AlienCells(boolean background) {
        this.background = background;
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

    /** Sample the actual next repulsion and boundary bounce on a scratch set of sites.
     * Rebuild the Voronoi mesh from these points, since edges can split between ticks. */
    void sample(AlienCells current, MusicBands bands, float phase) {
        System.arraycopy(current.x, 0, x, 0, SITES);
        System.arraycopy(current.y, 0, y, 0, SITES);
        System.arraycopy(current.vx, 0, vx, 0, SITES);
        System.arraycopy(current.vy, 0, vy, 0, SITES);
        for (int i = 0; i < speed.length; i++) speed[i].copyFrom(current.speed[i]);
        step(bands);
        for (int i = 0; i < SITES; i++) {
            float dx = x[i] - current.x[i], dy = y[i] - current.y[i];
            // A close pair can be flung far outside the field and clamped back on the
            // next tick. Interpolating that jump would flash a cell across the image.
            if (Math.abs(dx) > LIMIT_X || Math.abs(dy) > LIMIT_Y) {
                x[i] = current.x[i];
                y[i] = current.y[i];
            } else {
                x[i] = current.x[i] + dx * phase;
                y[i] = current.y[i] + dy * phase;
            }
        }
    }

    // Both layers use the same four rising edges, with separate velocity ranges.
    float advanceSpeed(MusicBands bands) {
        float activation = 0;
        for (int i = 0; i < speed.length; i++) {
            float mapped = Math.min(1, 2 * bands.input(i, NOTE_BANDS[i]));
            float value = speed[i].trigger(mapped, true, 21, 21, 21);
            activation = Math.max(activation, value);
        }
        return background ? 10 + 15 * activation : 21 + 40 * activation;
    }

    void step(MusicBands bands) {
        float distance = .016f * advanceSpeed(bands);
        for (int i = 0; i < SITES; i++) {
            x[i] += distance * vx[i];
            y[i] += distance * vy[i];
            if (Math.abs(x[i]) >= LIMIT_X) { x[i] = Math.copySign(LIMIT_X, x[i]); vx[i] = -vx[i]; }
            if (Math.abs(y[i]) >= LIMIT_Y) { y[i] = Math.copySign(LIMIT_Y, y[i]); vy[i] = -vy[i]; }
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
        static final int STRIDE = 10;
        // Each directed Voronoi edge can emit two triangles at a sweep junction.
        private static final int CAPACITY = 2*(6*SITES+4);
        final FloatBuffer triangles = ByteBuffer.allocateDirect(CAPACITY*STRIDE*4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        private final int[][] neighbors = new int[SITES][12];
        private final int[] nearCount = new int[SITES], used = new int[SITES];
        private final boolean[] inside = new boolean[SITES];
        private final double[][] cx = new double[2][SITES+4], cy = new double[2][SITES+4];
        // Site across the edge ending at each corner, or -1 on the canvas boundary.
        private final int[][] across = new int[2][SITES+4];
        private static final class Ink {
            final int[] start = new int[SITES+1], key = new int[CAPACITY];
            final int[] from = new int[CAPACITY], to = new int[CAPACITY];
            final float[] phase = new float[CAPACITY];
        }
        private Ink previousInk = new Ink(), ink = new Ink();
        private double lastTime;
        private float fade;
        private int count, side;
        private double radiusSq;

        int update(AlienCells cells, float boundX) {
            return update(cells, boundX, cells.frame / 60.);
        }

        int update(AlienCells cells, float boundX, double time) {
            fade = time < lastTime ? 1 : (float) Math.min(1, (time - lastTime) * 10);
            lastTime = time;
            triangles.clear();
            Arrays.fill(used, -1);
            // Pad beyond the visible ground so clipped corners stay offscreen.
            final float boundY = 1000;
            for (int i = 0; i < SITES; i++) {
                float x = cells.x[i], y = cells.y[i];
                inside[i] = Math.abs(x) <= boundX && Math.abs(y) <= boundY;
                // Reflections can clamp two sites onto one corner. Exclude the duplicate
                // as a clipping plane too, or it can split an already shared edge.
                if (!inside[i]) continue;
                for (int j = 0; j < i; j++) {
                    if (x == cells.x[j] && y == cells.y[j]) {
                        inside[i] = false;
                        break;
                    }
                }
            }
            for (int i = 0; i < SITES; i++) {
                ink.start[i] = triangles.position() / STRIDE;
                if (!inside[i]) continue;
                double x = cells.x[i], y = cells.y[i];
                side = 0; count = 4; radiusSq = Double.POSITIVE_INFINITY;
                Arrays.fill(across[0], 0, count, -1);
                // Pad beyond all sites, so even a site outside the canvas lies inside its polygon.
                cx[0][0] = cx[0][3] = -boundX - x; cx[0][1] = cx[0][2] = boundX - x;
                cy[0][0] = cy[0][1] = -boundY - y; cy[0][2] = cy[0][3] = boundY - y;
                int previous = nearCount[i], kept = 0;
                for (int n = 0; n < previous; n++) {
                    int j = neighbors[i][n];
                    used[j] = i;
                    if (inside[j] && clip(cells.x[j]-x, cells.y[j]-y, j)) neighbors[i][kept++] = j;
                }
                for (int j = 0; j < SITES; j++) {
                    if (inside[j] && j != i && used[j] != i && clip(cells.x[j]-x, cells.y[j]-y, j)) {
                        if (kept < neighbors[i].length) neighbors[i][kept++] = j;
                        else neighbors[i][j % kept] = j;
                    }
                }
                nearCount[i] = kept;
                float px = snap(x), py = snap(y);
                float ax = snap(x + cx[side][0]) - px, ay = snap(y + cy[side][0]) - py;
                int first = slot(cells, i, 0), left = first;
                for (int a = 0; a < count; a++) {
                    int b = a+1 == count ? 0 : a+1;
                    float bx = snap(x + cx[side][b]) - px, by = snap(y + cy[side][b]) - py;
                    int right = b == 0 ? first : slot(cells, i, b);
                    int j = across[side][b];
                    float sy = 0;
                    if (j >= 0 && x != cells.x[j]) {
                        // The sweep starts a second segment where the bisector crosses
                        // the right site's Y. Evaluate in the same order from either cell.
                        int r = x > cells.x[j] ? i : j, l = r == i ? j : i;
                        sy = snap(cells.y[r]) - py;
                        if (Math.min(ay,by) < sy && sy < Math.max(ay,by)) {
                            double dx = (double) cells.x[r] - cells.x[l];
                            double dy = (double) cells.y[r] - cells.y[l];
                            float sx = snap(cells.x[r] - .5*(dx + dy*dy/dx)) - px;
                            int middle = r == i ? 1 : 2;
                            emit(px, py, ax, ay, sx, sy, i, left, middle, 2*j + (ay > sy ? 1 : 0));
                            ax = sx; ay = sy; left = middle;
                        }
                    }
                    emit(px, py, ax, ay, bx, by, i, left, right, 2*j + (ay > sy || by > sy ? 1 : 0));
                    ax = bx; ay = by;
                    left = right;
                }
            }
            ink.start[SITES] = triangles.position() / STRIDE;
            Ink swap = previousInk; previousInk = ink; ink = swap;
            triangles.flip();
            return triangles.remaining() / STRIDE;
        }

        // Clip in double, then round in canvas space before forming site-relative
        // offsets. This binary grid lets both sides reconstruct the same float corner.
        private static float snap(double v) { return (float) Math.rint(v * 2048) / 2048; }

        // One-based position of this site in descending polar order around a junction.
        private int slot(AlienCells cells, int i, int corner) {
            int prev = across[side][corner], next = across[side][corner+1 == count ? 0 : corner+1];
            double dx = -cx[side][corner], dy = -cy[side][corner];
            double x = cells.x[i] - dx, y = cells.y[i] - dy;
            return 1 + before(cells, prev, x, y, dx, dy) + before(cells, next, x, y, dx, dy);
        }

        private static int before(AlienCells cells, int other, double x, double y, double dx, double dy) {
            if (other < 0) return 0;
            double ox = cells.x[other] - x, oy = cells.y[other] - y;
            if ((dy < 0) != (oy < 0)) return oy < 0 ? 1 : 0;
            return dx*oy > dy*ox ? 1 : 0;
        }

        private void emit(float x, float y, float ax, float ay, float bx, float by,
                          int i, int left, int right, int key) {
            int swatch = 7 * left * right / 18; // floor(3.5 * left * right / 9)
            // A change in the third site can swap a large triangle's ink in a single
            // tick. Crossfade over 100 ms, tracking each side of the split separately.
            int from = swatch;
            float phase = 1;
            if (key >= 0 && fade < 1) {
                for (int k = previousInk.start[i]; k < previousInk.start[i+1]; k++) {
                    if (previousInk.key[k] != key) continue;
                    if (previousInk.to[k] == swatch) {
                        from = previousInk.from[k];
                        phase = Math.min(1, previousInk.phase[k] + fade);
                    } else if (previousInk.from[k] == swatch) {
                        from = previousInk.to[k];
                        phase = Math.min(1, 1 - previousInk.phase[k] + fade);
                    } else if (previousInk.phase[k] < 1) {
                        // Finish the nearer endpoint first when a third colour enters
                        // mid-fade, so neither of the old contributions vanishes at once.
                        boolean reverse = previousInk.phase[k] < .5f;
                        from = reverse ? previousInk.to[k] : previousInk.from[k];
                        swatch = reverse ? previousInk.from[k] : previousInk.to[k];
                        phase = Math.min(1, Math.max(previousInk.phase[k], 1 - previousInk.phase[k]) + fade);
                    } else {
                        from = previousInk.to[k];
                        phase = fade;
                    }
                    break;
                }
            }
            int k = triangles.position() / STRIDE;
            ink.key[k] = key; ink.from[k] = from; ink.to[k] = swatch; ink.phase[k] = phase;
            triangles.put(x).put(y).put(ax).put(ay).put(bx).put(by).put(i).put(swatch).put(from).put(phase);
        }

        private boolean clip(double dx, double dy, int neighbor) {
            double distanceSq = dx*dx + dy*dy;
            if (distanceSq >= 4*radiusSq || distanceSq < .000001f) return false;
            return clipNear(dx, dy, distanceSq * .5, neighbor);
        }

        private boolean clipNear(double dx, double dy, double mid, int neighbor) {
            double[] xs = cx[side], ys = cy[side];
            boolean intersects = false;
            for (int i = 0; i < count && !intersects; i++) intersects = xs[i]*dx + ys[i]*dy > mid;
            if (!intersects) return false;
            double[] outX = cx[1-side], outY = cy[1-side];
            int[] edges = across[side], outEdges = across[1-side];
            int len = 0, prev = count-1;
            double before = xs[prev]*dx + ys[prev]*dy - mid;
            for (int i = 0; i < count; i++) {
                double after = xs[i]*dx + ys[i]*dy - mid;
                if ((before > 0) != (after > 0)) {
                    double t = before / (before-after);
                    outEdges[len] = before > 0 ? neighbor : edges[i];
                    outX[len] = xs[prev] + t * (xs[i]-xs[prev]);
                    outY[len++] = ys[prev] + t * (ys[i]-ys[prev]);
                }
                if (after <= 0) { outEdges[len] = edges[i]; outX[len] = xs[i]; outY[len++] = ys[i]; }
                prev = i; before = after;
            }
            count = len; side = 1-side; radiusSq = 0;
            for (int i = 0; i < len; i++) radiusSq = Math.max(radiusSq, outX[i]*outX[i] + outY[i]*outY[i]);
            return true;
        }
    }
}
