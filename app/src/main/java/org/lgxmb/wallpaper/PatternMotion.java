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
    private final MusicEnvelope kickSpin = new MusicEnvelope(), bass = new MusicEnvelope();
    private final MusicEnvelope kick01Scale = new MusicEnvelope(), kick02Scale = new MusicEnvelope();
    private final MusicEnvelope kickGrid = new MusicEnvelope(), kickWidth = new MusicEnvelope();
    private final MusicEnvelope bassAccent = new MusicEnvelope();
    private final MusicEnvelope dotSize = new MusicEnvelope(), dotColour = new MusicEnvelope();
    private final MusicEnvelope dotGrid = new MusicEnvelope(), ballAccent = new MusicEnvelope();
    float dotScale, dotTint, dotSnap, ballOpacity;
    private final MusicEnvelope snare = new MusicEnvelope(), snareSpin = new MusicEnvelope();
    private double tickSnareOrbit, tickSnareTurn;
    private float lastS7, sustainedS7;
    float snareOpacity, snareOrbit, snareTurn, snareWobble;
    // The two H5 layers share 21 positions for each of three outline sizes.
    static final int BALLS = 3 * 21;
    final float[] ballCentres = new float[128]; // two xy pairs per vec4, last pair unused
    private static final double[] BALL_VELOCITY = new double[2 * BALLS];
    private final MusicEnvelope scratch = new MusicEnvelope();
    // Both kick layers see K0, but only k01 filters it. Keep all four kick controls on the same tick.
    final float[] audio = new float[6]; // k02 K0, S3, B4, k01 K0, k02 K5 grid, k02 K7 width
    private final float[] previousAudio = new float[audio.length], tickAudio = new float[audio.length];
    private final float[] subTurns = new float[12], subHats = new float[512];
    float[] displayTurns = turns, displayHats;
    private float tickAccentTurn;
    float accentTurn, accentOpacity;
    private final MusicEnvelope[] alienSpread = new MusicEnvelope[4];
    private final MusicEnvelope[] alienHeight = new MusicEnvelope[4], alienDot = new MusicEnvelope[4];
    private final MusicEnvelope[] alienCentre = new MusicEnvelope[4];
    private final MusicEnvelope bassWidth = new MusicEnvelope();
    final float[] spreads = new float[4], heights = new float[4], centres = new float[4];
    final float[] dotRadii = {3, 3, 3, 3}, slowDotRadii = {3, 3, 3, 3};
    float bassWidthAmount;
    private static final float[] DOT_TARGETS = {3, 4, 6, 6};
    private static final float[] SLOW_DOT_TARGETS = {8, 10, 12, 6};
    private static final int[] ALIEN_WIDE = {5,5,7,4};
    private static final int[] ALIEN_CENTRE = {2,3,0,0};
    AlienCells alien, slowAlien;
    private AlienCells subCells, subSlowAlien;
    AlienCells displayCells, displaySlowAlien;
    private double allseeingTicks, alienTicks;
    final float[] hatPhase = new float[512];
    private static final float[] HAT_STEP = new float[512];
    private static final int LAUNCH_INTERVAL = 7;
    private static final double[] JUMP_STEP = new double[128];
    private final int[] jumpAge = new int[JUMP_STEP.length];
    private long jumpTick;
    final float[] jumpPhase = new float[JUMP_STEP.length];
    float ringAngle, hatAngle;
    static {
        for (int i = 0; i < BALLS; i++) {
            double angle = 2 * Math.PI * WaveSimulation.noiseFraction(3 * i + 2);
            // Recorded speed is 100 scene units per second at .01666 seconds per update.
            BALL_VELOCITY[2*i] = Math.cos(angle) * 100 * .01666 * 60;
            BALL_VELOCITY[2*i+1] = Math.sin(angle) * 100 * .01666 * 60;
        }
        int[] stride = {115,172,172,229};
        for (int i = 0; i < HAT_STEP.length; i++) {
            int counter = i / 4 * stride[i % 4] + i % 4;
            float seed = (float) ((1 - WaveSimulation.noise(counter)) * .5);
            HAT_STEP[i] = .0166f * (.044444f + seed * (.061111f - .044444f));
            if (i < JUMP_STEP.length) {
                JUMP_STEP[i] = .0166 * (.05 + WaveSimulation.noiseFraction(counter) * (.094444 - .05));
            }
        }
    }
    private int jumpCooldown;
    private final MusicEnvelope hatTrigger = new MusicEnvelope();
    double allseeingFraction() { return allseeingTicks; }
    double alienFraction() { return alienTicks; }

    PatternMotion() {
        displayHats = hatPhase;
        for (int i = 0; i < 4; i++) {
            alienSpread[i] = new MusicEnvelope();
            alienHeight[i] = new MusicEnvelope();
            alienDot[i] = new MusicEnvelope();
            alienCentre[i] = new MusicEnvelope();
        }
    }

    void sampleOrbits(double seconds) {
        ringAngle = (float) ((seconds * .0288) % (2 * Math.PI));
        hatAngle = (float) ((seconds * .026667) % (2 * Math.PI));
        snareWobble = (float) ((seconds * 3.722) % (2 * Math.PI));
    }

    // s01 has 128 lanes and s02 shares the first 120. At each seven-tick
    // slot, resting dots have a 70% chance to arm for the following tick.
    // The spawn seed uses the batch + lane, distinct from the height seed.
    private void sampleOuterJumps(float phase) {
        boolean slot = (jumpTick + 1) % LAUNCH_INTERVAL == 0;
        for (int i = 0; i < jumpAge.length; i++) {
            int age = jumpAge[i];
            // -1 marks an armed dot. A landing on a launch slot cannot rearm.
            if (age == 0) {
                if (phase == 1 && slot && WaveSimulation.noiseFraction(
                        57 * (int) (jumpTick + 1) + i / 4 + i % 4) > .3f) jumpAge[i] = -1;
                jumpPhase[i] = 0;
                continue;
            }
            if (age < 0) age = 0;
            double value = (age + (double) phase) * JUMP_STEP[i];
            jumpPhase[i] = value >= 1 ? 0 : (float) value;
            if (phase == 1) jumpAge[i] = value >= 1 ? 0 : age + 1;
        }
        if (phase == 1) jumpTick++;
    }

    void sampleBalls(double seconds, int width, int height) {
        // Wrap beyond the largest outline. Derive positions from time so a silent
        // interval or a second visible surface needs no extra simulation steps.
        double unit = 1080.0 / Math.min(width, height);
        for (int i = 0; i < 2 * BALLS; i++) {
            double span = (i % 2 == 0 ? width : height) * unit + 200;
            double cycle = WaveSimulation.noiseFraction(i + i / 2) + seconds * BALL_VELOCITY[i] / span;
            ballCentres[i] = (float) ((cycle - Math.floor(cycle) - .5) * span);
        }
    }

    void advanceAllseeing(double seconds, MusicBands bands) {
        allseeingTicks += seconds * 60.0;
        while (allseeingTicks >= 1) {
            sampleAllseeing(bands, 1);
            allseeingTicks--;
        }
        if (allseeingTicks > .0001) sampleAllseeing(bands, subframe(allseeingTicks));
    }

    // Rounding a remainder up to one would commit the next note twice.
    private static float subframe(double ticks) { return Math.min((float) ticks, Math.nextDown(1f)); }

    // Sample the partial turn directly, so crossing 2π never spins a layer backwards.
    private void sampleAllseeing(MusicBands bands, float phase) {
        sampleOuterJumps(phase);
        boolean commit = phase == 1;
        float hat = Math.min(1, bands.input(MusicBands.H,7) / .3f);
        boolean spawn = (commit ? hatTrigger : scratch.copyFrom(hatTrigger))
                .trigger(hat, true, 1, 0, 0) > 0 && jumpCooldown == 0;
        if (commit) {
            if (spawn) jumpCooldown = LAUNCH_INTERVAL;
            if (jumpCooldown > 0) jumpCooldown--;
        }
        displayHats = commit ? hatPhase : subHats;
        for (int i = 0; i < hatPhase.length; i++) {
            float value = hatPhase[i];
            if (value != 0 || spawn) value += HAT_STEP[i] * phase;
            displayHats[i] = value >= 1 ? 0 : value;
        }
        // A held peak already advanced the last tick. Predicting a second attack
        // can overshoot the next turn if a quiet packet arrives before the tick.
        boolean held = !commit && bands.heldInput;
        float kickSpeed = (commit ? kickSpin : scratch.copyFrom(kickSpin))
                .tick(bands.input(MusicBands.K,1), 1, 1, MusicEnvelope.BACK);
        float bassSpeed = (commit ? bass : scratch.copyFrom(bass)).tick(bands.input(1,3), 1, 1, MusicEnvelope.BOTH);
        float accent = (bands.input(MusicBands.B,3) - .58f) / (1 - .58f);
        accentOpacity = sample(bassAccent, accent, 10, 40, MusicEnvelope.LINEAR, phase);
        dotScale = sample(dotSize, Math.max(0, (bands.input(MusicBands.S,1) - .51f) / .49f),
                1, 1, MusicEnvelope.BOTH, phase);
        dotTint = sample(dotColour, bands.input(MusicBands.S,5), 1, 1, MusicEnvelope.BOTH, phase);
        dotSnap = sample(dotGrid, bands.input(MusicBands.S,6), 1, 1, MusicEnvelope.BOTH, phase);
        float balls = sample(ballAccent, Math.max(0, (bands.input(MusicBands.H,5) - .18f) / .82f),
                1, 65, MusicEnvelope.BOTH, phase);
        float drum = sample(snare, bands.input(MusicBands.S,0), 1, 1, MusicEnvelope.BOTH, phase);
        float spin = sample(snareSpin, Math.max(0, (bands.input(MusicBands.S,2) - .63f) / .37f),
                27, 1, MusicEnvelope.BOTH, phase);
        if (held) {
            kickSpeed = Math.min(kickSpeed, kickSpin.value());
            bassSpeed = Math.min(bassSpeed, bass.value());
            accentOpacity = Math.min(accentOpacity, bassAccent.value());
            dotScale = Math.min(dotScale, dotSize.value());
            dotTint = Math.min(dotTint, dotColour.value());
            dotSnap = Math.min(dotSnap, dotGrid.value());
            balls = Math.min(balls, ballAccent.value());
            drum = Math.min(drum, snare.value());
            spin = Math.min(spin, snareSpin.value());
        }
        ballOpacity = .66f * balls;
        snareOpacity = .25f * drum;
        // S2 eases into a faster counter-rotation. S7 can drive it directly.
        float direct = bands.input(MusicBands.S,7);
        // Preview the part common to consecutive ticks. Reusing an isolated
        // peak here can move the loop beyond its next committed rotation.
        if (commit) {
            sustainedS7 = Math.min(lastS7, direct);
            lastS7 = direct;
        } else if (held) {
            direct = Math.min(direct, sustainedS7);
        }
        // The one-tick LINEAR rule still applies the native output curve.
        direct = direct * direct * (3 - 2 * direct);
        spin += (1 - spin) * direct;
        double orbit = (tickSnareOrbit + .016 * (.1 - 1.322222 * spin) * phase) % (2 * Math.PI);
        double turn = (tickSnareTurn + .016 * (.3 + 2.45 * spin) * phase) % (2 * Math.PI);
        snareOrbit = (float) orbit;
        snareTurn = (float) turn;
        if (commit) {
            tickSnareOrbit = orbit;
            tickSnareTurn = turn;
        }
        accentTurn = (tickAccentTurn + .016f * .3f * phase) % 6.2831855f;
        if (commit) tickAccentTurn = accentTurn;
        displayTurns = commit ? turns : subTurns;
        for (int i = 0; i < turns.length; i++) {
            float input = i < 2 ? kickSpeed : bassSpeed;
            float speed = REST[i] + input * (ACTIVE[i] - REST[i]);
            displayTurns[i] = (turns[i] + .016f * speed * phase) % 6.2831855f;
        }
        // A quiet packet early in an open tick can still be followed by a peak.
        // Interpolate completed responses to avoid a dip between identical ticks.
        if (commit) {
            System.arraycopy(tickAudio, 0, previousAudio, 0, tickAudio.length);
            float k0 = bands.input(MusicBands.K,0);
            float k7 = (bands.input(MusicBands.K,7) - .323077f) / (.338462f - .323077f);
            tickAudio[0] = kick02Scale.tick(k0, 1, 0, MusicEnvelope.LINEAR);
            tickAudio[1] = bands.input(MusicBands.S,3);
            tickAudio[2] = bands.input(MusicBands.B,4);
            tickAudio[3] = kick01Scale.tick(k0, 1, 0, MusicEnvelope.BOTH);
            tickAudio[4] = kickGrid.tick(bands.input(MusicBands.K,5), 41.492393f, 0, MusicEnvelope.BOTH);
            tickAudio[5] = kickWidth.tick(Math.max(0, Math.min(1, k7)), 1, 0, MusicEnvelope.BOTH);
        }
        float fraction = commit ? 0 : phase;
        for (int i = 0; i < audio.length; i++) {
            audio[i] = previousAudio[i] + fraction * (tickAudio[i] - previousAudio[i]);
        }
    }

    private float sample(MusicEnvelope envelope, float input, int attack, int release, int curve, float phase) {
        if (phase == 1) return envelope.tick(input, attack, release, curve);
        float current = envelope.value();
        return current + phase * (scratch.copyFrom(envelope).tick(input, attack, release, curve) - current);
    }

    void advanceAlien(double seconds, MusicBands bands) {
        if (alien == null) {
            alien = new AlienCells();
            slowAlien = new AlienCells(true);
        }
        alienTicks += seconds * 60.0;
        while (alienTicks >= 1) {
            sampleAlien(bands, 1);
            alien.step(bands);
            slowAlien.step(bands);
            alienTicks--;
        }
        if (alienTicks > .0001) {
            if (subCells == null) {
                subCells = new AlienCells();
                subSlowAlien = new AlienCells(true);
            }
            float phase = subframe(alienTicks);
            subCells.sample(alien, bands, phase);
            subSlowAlien.sample(slowAlien, bands, phase);
            displayCells = subCells;
            displaySlowAlien = subSlowAlien;
            sampleAlien(bands, phase);
        } else {
            displayCells = alien;
            displaySlowAlien = slowAlien;
        }
    }

    static float alienWidthPhase(double seconds) {
        float t = (float) (.5 - .5*Math.cos(seconds * Math.PI * .25));
        return t*t*(3 - 2*t);
    }

    private void sampleAlien(MusicBands bands, float phase) {
        for (int i = 0; i < 4; i++) {
            spreads[i] = sample(alienSpread[i], bands.input(i,1), i == MusicBands.S ? 5 : 1, 60, MusicEnvelope.LINEAR, phase);
            heights[i] = sample(alienHeight[i], bands.input(i,ALIEN_WIDE[i]), i == MusicBands.S ? 10 : 1, 60, MusicEnvelope.LINEAR, phase);
            if (i == MusicBands.B || i == MusicBands.S)
                centres[i] = sample(alienCentre[i], bands.input(i,ALIEN_CENTRE[i]), 5, 90, MusicEnvelope.BACK, phase);
            float dot = sample(alienDot[i], bands.input(i, AlienCells.NOTE_BANDS[i]), 1, 30, MusicEnvelope.LINEAR, phase);
            dotRadii[i] = 3 + dot * (DOT_TARGETS[i] - 3);
            slowDotRadii[i] = 3 + dot * (SLOW_DOT_TARGETS[i] - 3);
        }
        float amount = Math.max(0, Math.min(1, (bands.input(MusicBands.B,7) - .1f) / .1f));
        bassWidthAmount = sample(bassWidth, amount, 1, 30, MusicEnvelope.BACK, phase);
    }
}
