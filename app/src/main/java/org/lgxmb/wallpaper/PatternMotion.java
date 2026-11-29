// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** Angles and envelope positions are shared between the visible Android surfaces. */
final class PatternMotion {
    // k02, b01, b02, b03, k01, b04. Each pair is global then local radians.
    final float[] turns = new float[12];
    private static final float[] REST = {-.4f,-.4f, .03f,.03f, -.03f,-.03f, -.01f,-.01f,
            .361111f,1.027778f, .01f,.01f};
    private static final float[] ACTIVE = {.1f,.1f, -5,5, -.4f,-.4f, -.4f,-.4f,
            .361111f,1.027778f, .01f,.01f};
    private final MusicEnvelope kick = new MusicEnvelope(), bass = new MusicEnvelope();
    private final MusicEnvelope bassAccent = new MusicEnvelope();
    float accentTurn, accentOpacity;
    private final MusicEnvelope[] alienSpread = new MusicEnvelope[4];
    private final MusicEnvelope[] alienHeight = new MusicEnvelope[4], alienDot = new MusicEnvelope[4];
    private final MusicEnvelope[] alienCentre = new MusicEnvelope[4];
    private final MusicEnvelope bassWidth = new MusicEnvelope();
    final float[] spreads = new float[4], heights = new float[4], centres = new float[4];
    final float[] dotRadii = {3, 3, 3, 3};
    float bassWidthAmount;
    private static final float[] DOT_TARGETS = {3, 4, 6, 6};
    private static final int[] ALIEN_WIDE = {5,5,7,4};
    private static final int[] ALIEN_CENTRE = {2,3,0,0};
    AlienCells alien;
    private double allseeingTicks, alienTicks;
    final float[] hatPhase = new float[512];
    private static final float[] HAT_STEP = new float[512];
    static {
        int[] stride = {115,172,172,229};
        for (int i = 0; i < HAT_STEP.length; i++) {
            int counter = i / 4 * stride[i % 4] + i % 4;
            float seed = (float) ((1 - WaveSimulation.noise(counter)) * .5);
            HAT_STEP[i] = .0166f * (.044444f + seed * (.061111f - .044444f));
        }
    }
    private int jumpCooldown;
    private boolean hatHigh;
    double allseeingFraction() { return allseeingTicks; }
    double alienFraction() { return alienTicks; }

    PatternMotion() {
        for (int i = 0; i < 4; i++) {
            alienSpread[i] = new MusicEnvelope();
            alienHeight[i] = new MusicEnvelope();
            alienDot[i] = new MusicEnvelope();
            alienCentre[i] = new MusicEnvelope();
        }
    }

    void advanceAllseeing(float seconds, MusicBands bands) {
        allseeingTicks += seconds * 60.0;
        while (allseeingTicks >= 1) {
            boolean high = bands.input(2,7) >= .5f;
            boolean spawn = high && !hatHigh && jumpCooldown == 0;
            hatHigh = high;
            if (spawn) jumpCooldown = 7;
            if (jumpCooldown > 0) jumpCooldown--;
            for (int i = 0; i < hatPhase.length; i++) {
                if (hatPhase[i] == 0 && !spawn) continue;
                hatPhase[i] += HAT_STEP[i];
                if (hatPhase[i] >= 1) hatPhase[i] = 0;
            }
            float kickSpeed = kick.tick(bands.input(0,1), 1, 1, MusicEnvelope.BACK);
            float bassSpeed = bass.tick(bands.input(1,3), 1, 1, MusicEnvelope.BOTH);
            float accent = (bands.input(MusicBands.B,3) - .58f) / (1 - .58f);
            accentOpacity = bassAccent.advance(accent, 1, 10, 40);
            accentTurn = (accentTurn + .016f * .3f) % 6.2831855f;
            for (int i = 0; i < turns.length; i++) {
                float input = i < 2 ? kickSpeed : bassSpeed;
                float speed = REST[i] + input * (ACTIVE[i] - REST[i]);
                turns[i] = (turns[i] + .016f * speed) % 6.2831855f;
            }
            allseeingTicks--;
        }
    }

    void advanceAlien(float seconds, MusicBands bands) {
        if (alien == null) alien = new AlienCells();
        alienTicks += seconds * 60.0;
        while (alienTicks >= 1) {
            for (int i = 0; i < 4; i++) {
                spreads[i] = alienSpread[i].tick(bands.input(i,1), i == MusicBands.S ? 5 : 1, 60, MusicEnvelope.LINEAR);
                heights[i] = alienHeight[i].tick(bands.input(i,ALIEN_WIDE[i]), i == MusicBands.S ? 10 : 1, 60, MusicEnvelope.LINEAR);
                if (i == MusicBands.B || i == MusicBands.S)
                    centres[i] = alienCentre[i].tick(bands.input(i,ALIEN_CENTRE[i]), 5, 90, MusicEnvelope.BACK);
                float dot = alienDot[i].tick(bands.input(i, AlienCells.NOTE_BANDS[i]), 1, 30, MusicEnvelope.LINEAR);
                dotRadii[i] = 3 + dot * (DOT_TARGETS[i] - 3);
            }
            bassWidthAmount = bassWidth.tick(bands.input(MusicBands.B,7), 1, 30, MusicEnvelope.BACK);
            alien.step(bands);
            alienTicks--;
        }
    }
}
