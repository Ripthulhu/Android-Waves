// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.nio.FloatBuffer;
import java.util.Random;

/** Three flocks of 64 simulated members. Thirty, fifteen and fifteen leave visible trails. */
final class ConsciousFlock {
    static final int VISIBLE = 60, HISTORY = 56;
    private static final int MEMBERS = 64, TOTAL = 3 * MEMBERS, TICKS_PER_SAMPLE = 6;
    private static final float TICK = 1f / 60;
    private final float[] x = new float[TOTAL], y = new float[TOTAL];
    private final float[] dx = new float[TOTAL], dy = new float[TOTAL];
    private final float[] nextDx = new float[TOTAL], nextDy = new float[TOTAL];
    private final float[] speed = new float[3];
    private final float[] history = new float[VISIBLE * 2 * HISTORY];
    private float clock, remainder;
    int newest, sampleTick;

    ConsciousFlock() {
        Random rng = new Random(94);
        for (int i = 0; i < TOTAL; i++) {
            float a = (float) (rng.nextDouble() * 2 * Math.PI);
            x[i] = -150 + 140 * (rng.nextFloat() - .5f);
            y[i] = 30 + 110 * (rng.nextFloat() - .5f);
            dx[i] = (float) Math.cos(a);
            dy[i] = (float) Math.sin(a);
        }
        for (int row = 0; row < HISTORY; row++) remember(row);
    }

    void advance(float seconds, MusicBands audio) {
        if (!(seconds > 0)) return;
        remainder += Math.min(seconds, .1f);
        while (remainder + 1e-7f >= TICK) {
            tick(audio);
            remainder = Math.max(0, remainder - TICK);
        }
    }

    private void tick(MusicBands audio) {
        clock += TICK;
        float t = clock * .42f;
        float sine = (float) Math.sin(t);
        float goalX = (float) Math.cos(t) * 720 / (1 + sine*sine);
        float goalY = goalX * sine;
        float cos = (float) Math.cos(.30*t), sin = (float) Math.sin(.30*t);
        float gx = goalX*cos - goalY*sin, gy = .64f * (goalX*sin + goalY*cos);
        for (int flock = 0; flock < 3; flock++) {
            int start = flock * MEMBERS, end = start + MEMBERS;
            float cx = 0, cy = 0;
            for (int i = start; i < end; i++) { cx += x[i]; cy += y[i]; }
            cx /= MEMBERS; cy /= MEMBERS;
            float cohesion = .25f + (flock == 2 ? .43f * audio.bass : 0);
            float separation = .26f + (flock == 1 ? .32f * audio.bass : 0);
            speed[flock] = 94 + 74 * audio.mids + 50 * audio.bass + flock * 11;
            for (int i = start; i < end; i++) {
                float ax = 0, ay = 0;
                // The captured worker visits one of four interleaved neighbour sets.
                for (int k = start + (i & 3); k < end; k += 4) {
                    float nx = x[i] - x[k], ny = y[i] - y[k];
                    float inv = inverseLength(nx, ny);
                    ax += nx * inv; ay += ny * inv;
                }
                float repel = separation * inverseLength(ax, ay);
                float centreX = cx-x[i], centreY = cy-y[i];
                float distance = (float) Math.sqrt(centreX*centreX + centreY*centreY);
                // Keep the bass-sensitive outer flock in frame during sustained bass notes.
                float gather = distance > .1f ? (cohesion + Math.min(.42f, distance*.0016f)) / distance : 0;
                float chase = .19f * inverseLength(gx-x[i],gy-y[i]);
                double field = 3.6 * Math.sin(.004*x[i]) + 2.1 * Math.sin(.006*y[i] - .002*x[i]);
                float steerX = dx[i] + centreX*gather + ax*repel + (gx-x[i])*chase + .08f*(float)Math.cos(field);
                float steerY = dy[i] + centreY*gather + ay*repel + (gy-y[i])*chase + .08f*(float)Math.sin(field);
                float inv = inverseLength(steerX, steerY);
                nextDx[i] = inv > 0 ? steerX * inv : dx[i];
                nextDy[i] = inv > 0 ? steerY * inv : dy[i];
            }
            for (int i = start; i < end; i++) {
                dx[i] = nextDx[i]; dy[i] = nextDy[i];
                x[i] += TICK * speed[flock] * dx[i];
                y[i] += TICK * speed[flock] * dy[i];
            }
        }
        if (++sampleTick == TICKS_PER_SAMPLE) {
            sampleTick = 0;
            newest = (newest + 1) % HISTORY;
            remember(newest);
        }
    }

    private static float inverseLength(float x, float y) {
        float d = x*x + y*y;
        return d > .01f ? (float)(1 / Math.sqrt(d)) : 0;
    }

    private static int member(int visible) {
        if (visible < 30) return visible;
        return visible < 45 ? MEMBERS + visible-30 : 2*MEMBERS + visible-45;
    }

    private void remember(int row) {
        int offset = row * VISIBLE * 2;
        for (int i = 0; i < VISIBLE; i++) {
            int m = member(i);
            history[offset++] = x[m];
            history[offset++] = y[m];
        }
    }

    float sampleFraction() { return (sampleTick + remainder / TICK) / TICKS_PER_SAMPLE; }

    void writeTracks(FloatBuffer dest) {
        dest.clear();
        for (int i = 0; i < VISIBLE; i++) {
            int m = member(i);
            float ahead = remainder * speed[m/MEMBERS];
            dest.put(x[m] + ahead * dx[m]).put(y[m] + ahead * dy[m]);
        }
        dest.put(history).flip();
    }
}
