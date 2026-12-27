// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.nio.FloatBuffer;
import java.util.Random;

/** Three flocks of 64 simulated members. Thirty, fifteen and fifteen leave visible trails. */
final class ConsciousFlock {
    static final int VISIBLE = 60, STAMP_FLOATS = 12;
    // Keep ticks that affect the canvas. A long off-screen flight must not evict visible paint.
    private static final int RETAINED_TICKS = 360, ROW = VISIBLE * STAMP_FLOATS;
    private static final int MEMBERS = 64, TOTAL = 3 * MEMBERS;
    private static final double TICK = 1.0 / 60;
    private static final float[] FIELD = FibreField.generate(94, 2);
    static final int[] BACKGROUNDS = {0x092431, 0xad7d6a, 0x969696, 0x1d1816, 0x3a0d23, 0x2f3030};
    static final float[] ROTATIONS = {0, -3, -2, -1, 1, 2};
    private static final int[][] PALETTES = {
            {0xf19075, 0x95a6ae, 0x5b7e55}, {0xf83456, 0xad7d6a, 0xad7d6a},
            {0x534741, 0xc6385d, 0x17acaf}, {0x2b8892, 0xdb536c, 0x3c3b36},
            {0x585959, 0xd65553, 0xba952f}, {0x4b5e7f, 0xc0cec6, 0x676c6d}
    };
    private final float[] x = new float[TOTAL], y = new float[TOTAL];
    private final float[] dx = new float[TOTAL], dy = new float[TOTAL];
    private final float[] nextDx = new float[TOTAL], nextDy = new float[TOTAL];
    private final float[] stamps = new float[RETAINED_TICKS * ROW];
    private float[] previous = new float[ROW], current = new float[ROW];
    private float pendingClear;
    private final float[] clearAlphas = new float[RETAINED_TICKS];
    private final MusicEnvelope clear = new MusicEnvelope();
    private boolean outsideGate, entering = true;
    private float halfWidth = 960, pixel = 1, cosRotation = 1, sinRotation;
    long paintTick = -1;
    private long firstStamp, lastSolidClear = -1;
    private final Random paletteRandom = new Random(1);
    private static final int[] INTERVALS = {30, 60, 90, 120, 150, 180, 210, 240, 810};
    private final boolean[] gates = new boolean[INTERVALS.length];
    private final MusicEnvelope[] paletteRules = new MusicEnvelope[9];
    final float[] pigments = new float[9];
    final float[] scales = new float[6];
    private final MusicEnvelope wide = new MusicEnvelope(), small = new MusicEnvelope();
    private final MusicEnvelope kick = new MusicEnvelope(), bassScale = new MusicEnvelope();
    private final MusicEnvelope treble = new MusicEnvelope(), bass = new MusicEnvelope(), girlBass = new MusicEnvelope();
    private final MusicEnvelope snare = new MusicEnvelope(), flash = new MusicEnvelope();
    private final MusicEnvelope randomGrid = new MusicEnvelope();
    private final MusicEnvelope fastGoal = new MusicEnvelope(), centre = new MusicEnvelope();
    private final MusicEnvelope momCohesion = new MusicEnvelope(), smallCohesion = new MusicEnvelope();
    private float previousFlash, flashAmount;
    private double goalPhase;
    private double remainder;
    double tickFraction() { return remainder / TICK; }
    float brushFraction() {
        return entering || remainder < TICK*.0001f ? 0 : (float)tickFraction();
    }
    long ticks;
    int variant;
    float gridAmount;
    private float snareGrid, gridX = .015f, gridY = .010f;

    ConsciousFlock() {
        for (int i = 0; i < paletteRules.length; i++) paletteRules[i] = new MusicEnvelope();
        updatePalette(true, 0);
        Random rng = new Random(94);
        for (int i = 0; i < TOTAL; i++) {
            float a = (float) (rng.nextDouble() * 2 * Math.PI);
            x[i] = -1000 + 140 * (rng.nextFloat() - .5f);
            y[i] = 110 * (rng.nextFloat() - .5f);
            dx[i] = (float) Math.cos(a);
            dy[i] = (float) Math.sin(a);
        }
        scales[0] = .7f; scales[1] = .3f; scales[2] = .23f;
        scales[3] = scales[4] = scales[5] = .1f;
    }

    void setVariant(int index) {
        if (variant == index) return;
        variant = index;
        cosRotation = (float) Math.cos(ROTATIONS[index]);
        sinRotation = (float) Math.sin(ROTATIONS[index]);
        firstStamp = paintTick + 1;
        entering = true;
        outsideGate = false;
        pendingClear = 0;
    }

    void setCanvasSize(int widthPx, int heightPx) {
        int height = Math.min(widthPx, heightPx);
        pixel = 1080f / height;
        float width = 540f * ((float)Math.max(widthPx, heightPx) / height);
        if (width == halfWidth) return;
        halfWidth = width;
        outsideGate = false; // Revealing more paint during a resize must not trigger a wipe.
    }

    // consciousTrail.vert multiplies the column vector by R(angle), including on tall surfaces.
    private boolean onScreen(float x, float y, float margin) {
        return Math.abs(cosRotation*x - sinRotation*y) <= halfWidth + margin
                && Math.abs(sinRotation*x + cosRotation*y) <= 540 + margin;
    }

    boolean onScreen(float x, float y) {
        return onScreen(x, y, 0);
    }

    // A fresh preset has no old trails to show. If the whole formation is beyond the
    // new camera, translate it to the nearest edge without changing relative positions.
    private void frameEntry() {
        float best = Float.POSITIVE_INFINITY, shiftX = 0, shiftY = 0;
        for (int i = 0; i < VISIBLE; i++) {
            int m = member(i);
            if (onScreen(x[m], y[m])) return;
            float px = cosRotation*x[m] - sinRotation*y[m];
            float py = sinRotation*x[m] + cosRotation*y[m];
            float sx = Math.max(32-halfWidth, Math.min(halfWidth-32, px)) - px;
            float sy = Math.max(-508, Math.min(508, py)) - py;
            if (sx*sx + sy*sy < best) {
                best = sx*sx + sy*sy;
                shiftX = cosRotation*sx + sinRotation*sy;
                shiftY = cosRotation*sy - sinRotation*sx;
            }
        }
        for (int i = 0; i < TOTAL; i++) {
            x[i] += shiftX;
            y[i] += shiftY;
        }
    }

    float glareLevel(float base) {
        if (variant == 3) base += (1.4f - base) * (.5f - .5f * (float)Math.cos((ticks % 480 - 1 + brushFraction()) * (Math.PI / 240)));
        return base + glareAudioWeight() * (1.027778f - base);
    }

    float glareAudioWeight() { return previousFlash + (flashAmount - previousFlash) * brushFraction(); }

    private static float weight(float input, float lo, float hi) {
        float t = Math.max(0, Math.min(1, (input - lo) / (hi - lo)));
        return t * t * (3 - 2 * t);
    }

    private float paletteWeight(int flock, int gate, boolean advance) {
        MusicEnvelope rule = paletteRules[flock * 3 + gate];
        if (!advance) return rule.value();
        boolean on = flock == 1 ? !gates[gate] : gates[gate];
        int attack = flock == 0 ? 60 : 30;
        return rule.advance(on ? 1 : 0, 1, attack, attack);
    }

    private void updatePalette(boolean advance, float momSnare) {
        int[] palette = PALETTES[variant];
        for (int gate = 0; gate < gates.length; gate++) {
            if (advance && ticks > 0 && ticks % INTERVALS[gate] == 0) gates[gate] = paletteRandom.nextBoolean();
        }
        // Rules mix simultaneously. Statuses 1..5 have their own always-on first colour.
        for (int flock = 0; flock < 3; flock++) {
            float a = paletteWeight(flock, 0, advance) + (variant == 0 ? 0 : 1);
            float b = paletteWeight(flock, 1, advance);
            float c = paletteWeight(flock, 2, advance);
            float s = flock == 0 ? momSnare : 0;
            float total = a + b + c + s;
            a += Math.max(0, 1 - total);
            float divisor = 255 * Math.max(1, total);
            for (int channel = 0; channel < 3; channel++) {
                int shift = 16 - 8 * channel;
                pigments[flock * 3 + channel] = (a * ((palette[0] >> shift) & 255)
                        + b * ((palette[1] >> shift) & 255)
                        + c * ((palette[2] >> shift) & 255)
                        + s * ((0x5b7e55 >> shift) & 255)) / divisor;
            }
        }
    }

    void advance(double seconds, MusicBands audio) {
        if (!(seconds > 0)) return;
        // A preset can open between two worker ticks. Paint its starting pose on
        // the first display frame without consuming a palette gate or audio sample.
        if (paintTick < firstStamp) {
            frameEntry();
            updatePalette(false, snare.value());
            sampleStamps(current);
            commitPaint();
        }
        remainder += Math.min(seconds, .1);
        while (remainder + 1e-7f >= TICK) {
            tick(audio);
            remainder = Math.max(0, remainder - TICK);
        }
    }

    private void tick(MusicBands audio) {
        ticks++;
        float momSnare = snare.tick(audio.input(MusicBands.S, 6), 10, 0, MusicEnvelope.BOTH);
        updatePalette(true, momSnare);
        if (!entering) commitPaint();
        entering = false;
        float[] swap = previous;
        previous = current;
        current = swap;
        float regroup = fastGoal.pulse(!gates[8] && gates[7] && gates[6], false, 60, 10, 0);
        float pull = centre.tick(!gates[3] && gates[8] && gates[7] ? 1 : 0, 85, 0, MusicEnvelope.BOTH);
        float momGather = momCohesion.pulse(gates[8], false, 55, 2, 0);
        float smallGather = smallCohesion.pulse(gates[7], false, 55, 2, 0);
        double t = goalPhase;
        float sine = (float) Math.sin(t);
        float goalX = (float) Math.cos(t) * 1800 / (1 + sine*sine);
        float goalY = goalX * sine;
        float cos = (float) Math.cos(.30*t), sin = (float) Math.sin(.30*t);
        float gx = 500 * (1 - regroup) + goalX*cos - goalY*sin, gy = goalX*sin + goalY*cos;
        boolean far = !onScreen(gx, gy, 100);
        float goalSpeed = far ? 2f : .05f + 1.95f*regroup;
        // The figure eight uses t and its orientation uses 0.3*t. Wrap only when both repeat.
        goalPhase += .016 * goalSpeed;
        if (goalPhase >= 20 * Math.PI) goalPhase -= 20 * Math.PI;
        float bassSteer = weight(audio.input(MusicBands.B, 6), 0, 1);
        float kickSpeed = audio.input(MusicBands.K, 6);
        float trebleSpeed = treble.tick(Math.max(0, (audio.input(MusicBands.H, 7) - .4f) / .6f), 1, 0, MusicEnvelope.BOTH);
        float bassInput = Math.max(0, (audio.input(MusicBands.B, 4) - .3f) / .7f);
        float bassSpeed = bass.tick(bassInput, 1, 0, MusicEnvelope.BOTH);
        float girlBassSpeed = girlBass.tick(bassInput, 1, 26.460001f, MusicEnvelope.BOTH);
        // Both smaller flocks share random_inv_9 * random_7. Apply S7 second,
        // so a full snare selects its own grid without interrupting the slow ramp.
        float random = randomGrid.tick(!gates[8] && gates[6] ? 1 : 0, 85, 0, MusicEnvelope.BOTH);
        snareGrid = weight(audio.input(MusicBands.S, 7), .1f, .2f);
        float base = (1 - snareGrid) * (1 - random);
        float coarse = (1 - snareGrid) * random;
        gridX = .015f * base + .20f * coarse;
        gridY = .010f * base + .08f * coarse;
        gridAmount = .67f * coarse + snareGrid;
        previousFlash = flashAmount;
        flashAmount = flash.trigger(audio.input(MusicBands.H, 3), MusicEnvelope.EITHER, 90, 10, 200);
        float grow = wide.tick(gates[7] && gates[6] && !gates[8] ? 1 : 0, 50, 0, MusicEnvelope.BOTH);
        float shrink = small.advance(gates[8] && gates[7] && !gates[6] ? 1 : 0, 1, 75, 0);
        float momKick = kick.tick(Math.max(0, (audio.input(MusicBands.K, 2)-.4f)/.6f), 50, 0, MusicEnvelope.BOTH);
        float boyBass = bassScale.tick(Math.max(0, (audio.input(MusicBands.B, 3)-.3f)/.7f), 1, 0, MusicEnvelope.BOTH);
        boolean allOutside = true;
        for (int flock = 0; flock < 3; flock++) {
            float sx = flock == 0 ? .7f : (flock == 1 ? .23f : .1f);
            float sy = flock == 0 ? .3f : .1f;
            float wideTarget = flock == 0 ? 10 : 5;
            sx += grow * (wideTarget - sx); sy += grow * (wideTarget - sy);
            if (flock == 0) { sx += momKick * (10-sx); sy += momKick * (10-sy); }
            float tiny = flock == 0 ? .2f : .1f;
            sx += shrink * (tiny-sx); sy += shrink * (tiny-sy);
            if (flock == 1) { sx += boyBass * (3-sx); sy += boyBass * (.5f-sy); }
            if (flock == 0) {
                sx += momSnare * (2.59284f - sx);
                sy += momSnare * (2.06965f - sy);
            }
            scales[2*flock] = sx;
            scales[2*flock+1] = sy;
            int start = flock * MEMBERS, end = start + MEMBERS;
            float cx = 0, cy = 0;
            boolean outside = true;
            for (int i = start; i < end; i++) {
                cx += x[i]; cy += y[i];
                if (onScreen(x[i], y[i])) outside = false;
            }
            cx /= MEMBERS; cy /= MEMBERS;
            allOutside &= outside;
            float cohesion = outside ? .022222f : (flock == 2 ? .28f : .25f);
            cohesion += flock == 0 ? momGather * (.019444f - cohesion) : smallGather * (.02f - cohesion);
            if (flock == 2) cohesion += bassSteer * (1 - cohesion);
            float separation = outside ? .041667f : .255556f;
            if (flock == 1) separation += bassSteer * (1 - separation);
            float attraction = outside ? 1 : .15f;
            attraction += regroup * (.783333f - attraction);
            attraction += pull * (.855556f - attraction);
            float velocity = outside ? 500 : 69.44445f;
            velocity += regroup * (1000 - velocity);
            if (flock == 1) velocity += weight(kickSpeed, .1f, .4f) * (1000 - velocity);
            velocity += trebleSpeed * (600 - velocity);
            velocity += (flock == 2 ? girlBassSpeed : bassSpeed) * (600 - velocity);
            if (flock == 2) velocity += weight(kickSpeed, 0, 1) * (700 - velocity);
            for (int i = start; i < end; i++) {
                float ax = 0, ay = 0, alignX = 0, alignY = 0;
                // The captured worker visits one of four interleaved neighbour sets.
                for (int k = start + (i & 3); k < end; k += 4) {
                    float nx = x[i] - x[k], ny = y[i] - y[k];
                    float inv = inverseLength(nx, ny);
                    ax += nx * inv; ay += ny * inv;
                    if (outside) {
                        alignX += dx[k] * inv;
                        alignY += dy[k] * inv;
                    }
                }
                float repel = separation * inverseLength(ax, ay);
                float centreX = cx-x[i], centreY = cy-y[i];
                float gather = cohesion * inverseLength(centreX, centreY);
                float chase = attraction * inverseLength(gx-x[i],gy-y[i]);
                float align = outside ? inverseLength(alignX, alignY) : 0;
                double field = 7.853981018 * sampleField(.0002f*x[i], .0002f*y[i]);
                float noise = flock == 0 ? .1f : .08f;
                float steerX = dx[i] + align*alignX + centreX*gather + ax*repel + (gx-x[i])*chase + noise*(float)Math.cos(field);
                float steerY = dy[i] + align*alignY + centreY*gather + ay*repel + (gy-y[i])*chase + noise*(float)Math.sin(field);
                float inv = inverseLength(steerX, steerY);
                nextDx[i] = inv > 0 ? steerX * inv : dx[i];
                nextDy[i] = inv > 0 ? steerY * inv : dy[i];
            }
            for (int i = start; i < end; i++) {
                dx[i] = nextDx[i]; dy[i] = nextDy[i];
                x[i] += .016f * velocity * dx[i];
                y[i] += .016f * velocity * dy[i];
            }
        }
        boolean gate = allOutside && !gates[2]; // boids_single_outside * random_inv_3
        pendingClear = clear.pulse(outsideGate && !gate, true, 100, .1f, 0, MusicEnvelope.BOTH);
        outsideGate = gate;
        sampleStamps(current);
    }

    private static float mirror(float x) {
        int cell = (int) Math.floor(x);
        return ((cell & 1) == 0 ? x - cell : 1 - (x - cell)) * 127;
    }

    private static float sampleField(float x, float y) {
        x = mirror(x); y = mirror(y);
        int left = (int) x, top = (int) y;
        int right = Math.min(left + 1, 127), bottom = Math.min(top + 1, 127);
        float tx = x-left, ty = y-top;
        float a = FIELD[top*128+left] + tx*(FIELD[top*128+right] - FIELD[top*128+left]);
        float b = FIELD[bottom*128+left] + tx*(FIELD[bottom*128+right] - FIELD[bottom*128+left]);
        return a + ty*(b-a);
    }

    private static float inverseLength(float x, float y) {
        float d = x*x + y*y;
        return d > .01f ? (float)(1 / Math.sqrt(d)) : 0;
    }

    private static int member(int visible) {
        if (visible < 30) return visible;
        return visible < 45 ? MEMBERS + visible-30 : 2*MEMBERS + visible-45;
    }

    private void sampleStamps(float[] stamps) {
        int offset = 0;
        for (int i = 0; i < VISIBLE; i++) {
            int m = member(i), flock = m / MEMBERS;
            stamps[offset++] = x[m]; stamps[offset++] = y[m];
            stamps[offset++] = dx[m]; stamps[offset++] = dy[m];
            stamps[offset++] = scales[2*flock]; stamps[offset++] = scales[2*flock+1];
            stamps[offset++] = pigments[3*flock]; stamps[offset++] = pigments[3*flock+1];
            stamps[offset++] = pigments[3*flock+2]; stamps[offset++] = gridAmount;
            stamps[offset++] = gridX + snareGrid * (flock == 2 ? .03f : .01f);
            stamps[offset++] = gridY + snareGrid * (flock == 2 ? .20f : .01f);
        }
    }

    private boolean touchesCanvas() {
        for (int at = 0; at < ROW; at += STAMP_FLOATS) {
            // Conservatively include the grid displacement and the antialias fringe.
            float radius = 13.461f * Math.max(current[at+4], current[at+5]);
            if (onScreen(current[at], current[at+1], radius * (1 + .5f * current[at+9]) + 2 * pixel)) return true;
        }
        return false;
    }

    private void commitPaint() {
        if (pendingClear == 0 && !touchesCanvas()) return;
        int row = (int) (++paintTick % RETAINED_TICKS);
        clearAlphas[row] = pendingClear;
        if (pendingClear >= 1f - .5f/255f) lastSolidClear = paintTick;
        System.arraycopy(current, 0, stamps, row * ROW, ROW);
    }

    long oldestStamp() { return Math.max(Math.max(firstStamp,lastSolidClear), paintTick - RETAINED_TICKS + 1); }
    boolean clearedSince(long tick) { return lastSolidClear > tick || firstStamp > tick; }
    long replayStart() {
        long oldest = oldestStamp();
        float remaining = 1;
        for (long t = paintTick; t > oldest; t--) {
            remaining *= 1-clearAlpha(t);
            if (remaining * 255 < .5f) return t;
        }
        return oldest;
    }
    float clearAlpha(long tick) { return clearAlphas[(int) (tick % RETAINED_TICKS)]; }
    void writeStamps(FloatBuffer dest, long tick) {
        dest.put(stamps, (int) (tick % RETAINED_TICKS) * ROW, ROW);
    }

    float pendingClear() { return pendingClear; }

    // Both rows use one grid weight per tick. The shader needs the two endpoints
    // even on the first frame after the grid switches off.
    boolean gridActive() { return previous[9] > 0 || current[9] > 0; }

    // Display one tick behind the worker. A kick can end on the next sample, so even
    // the fastest brush must stay between two known points on its actual path.
    void writeBrushes(FloatBuffer dest, float fraction) {
        if (fraction <= 0 || fraction >= 1) {
            dest.put(fraction <= 0 ? previous : current);
            return;
        }
        // The new heading follows this segment and stays a unit vector even in a U-turn.
        int base = dest.position();
        dest.put(current);
        for (int at = 0; at < ROW; at += STAMP_FLOATS) {
            dest.put(base+at, previous[at] + fraction * (current[at] - previous[at]));
            dest.put(base+at+1, previous[at+1] + fraction * (current[at+1] - previous[at+1]));
        }
    }
}
