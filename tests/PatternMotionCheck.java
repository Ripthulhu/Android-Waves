package org.lgxmb.wallpaper;

public final class PatternMotionCheck {
    private static void longOrbits() {
        PatternMotion motion = new PatternMotion();
        for (double start : new double[]{65536, 3 * 86400, 30 * 86400, 2 * Math.PI / .0288}) {
            for (int i = -1; i < 144; i++) {
                double t = start + i / 144.0;
                motion.sampleOrbits(t);
                assert Math.abs(Math.IEEEremainder(motion.ringAngle - t * .0288, 2 * Math.PI)) < 3e-7;
                assert Math.abs(Math.IEEEremainder(motion.hatAngle - t * .026667, 2 * Math.PI)) < 3e-7;
                assert Math.abs(Math.IEEEremainder(motion.snareWobble - t * 3.722, 2 * Math.PI)) < 3e-7;
            }
        }
    }

    private static void outerJumps() {
        PatternMotion motion = new PatternMotion();
        MusicBands quiet = new MusicBands();
        // Both captured rings at guest tick 3466, starting from the cold scene.
        double[] phases = {.46640906,.41420743,.74920648,.42693776,.38915738,
                .84739774,.09323101,.27326038,.48896042,.92661494};
        // Changes in fitted radii between the two recorded meshes, in scene units.
        double[] s01 = {.104737,.266557,-.783189,.225711,.389565,-.769398,1.014639,.746124,.035410,-.807575};
        double[] s02 = {.104737,.266479,-.783218,.225742,.389616,-.769441,1.014622,.746139,.035466,-.807553};
        int[] stride = {115,172,172,229};
        motion.advanceAllseeing(3465. / 60, quiet);
        float[] before = motion.jumpPhase.clone();
        motion.advanceAllseeing(1. / 60, quiet);
        for (int i = 0; i < phases.length; i++) {
            assert Math.abs(motion.jumpPhase[i] - phases[i]) < .00003;
            double seed = WaveSimulation.noiseFraction(i / 4 * stride[i % 4] + i % 4);
            double delta = (130.5556 + 300*(1-seed)) * (Math.sin(Math.PI * motion.jumpPhase[i])
                    - Math.sin(Math.PI * before[i]));
            assert Math.abs(delta - s01[i]) < .0003 && Math.abs(delta - s02[i]) < .0003;
        }
        // Independent later GPU draw at tick 5177, radii recovered by affine fit.
        motion.advanceAllseeing((5177 - 3466) / 60., quiet);
        int[] lanes = {0, 1, 2, 7, 9, 25, 55, 57};
        double[] radii = {1008.176836, 1037.137029, 1115.212987, 925.221600,
                968.260122, 824.766483, 970.156222, 1205.284779};
        for (int i = 0; i < lanes.length; i++) {
            int j = lanes[i];
            double seed = WaveSimulation.noiseFraction(j / 4 * stride[j % 4] + j % 4);
            double radius = 800 + (130.5556 + 300*(1-seed)) * Math.sin(Math.PI * motion.jumpPhase[j]);
            assert Math.abs(radius - radii[i]) < .07;
        }
        motion = new PatternMotion();
        float[] previous = new float[128];
        int[] launches = new int[128];
        for (int tick = 1; tick <= 5177; tick++) {
            motion.advanceAllseeing(.5 / 60., quiet);
            float[] half = tick == 8 ? motion.jumpPhase.clone() : null;
            motion.advanceAllseeing(.5 / 60., quiet);
            int active = 0;
            for (int lane = 0; lane < previous.length; lane++) {
                float phase = motion.jumpPhase[lane];
                if (phase > 0) active++;
                if (half != null) assert Math.abs(phase - 2*half[lane]) < 1e-7;
                if (previous[lane] <= 1e-7f && phase > 1e-7f) {
                    assert (tick - 1) % 7 == 0 : "Launch outside the seven-tick grid";
                    launches[lane]++;
                }
                previous[lane] = phase;
            }
            if (tick <= 7) assert active == 0;
            if (tick == 8) assert active == 100;
            if (tick == 15) assert active == 116;
            if (tick == 22) assert active == 128;
        }
        for (int count : launches) assert count >= 5;
    }

    private static void allseeingPacket() {
        MusicBands input = new MusicBands();
        PatternMotion motion = new PatternMotion();
        MusicSnapshots history = new MusicSnapshots();
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        motion.advanceAllseeing(51.0 / 60, input);
        // A 16 ms packet near tick 52 is still held at the 120 Hz half frame.
        int b3 = MusicBands.CANYON_LEVELS + 8 * MusicBands.B + 3;
        int h5 = MusicBands.CANYON_LEVELS + 8 * MusicBands.H + 5;
        signal[b3] = signal[h5] = 1;
        history.record(864_000_000L, signal);
        signal[b3] = signal[h5] = 0;
        history.record(880_000_000L, signal);
        input.sampleInputs(history, 850_000_000L, 866_666_667L);
        motion.advanceAllseeing(1.0 / 60, input);
        float start = motion.turns[2];
        float opacity = motion.ballOpacity;
        input.sampleInputs(history, 866_666_667L, 875_000_000L);
        assert input.heldInput && input.input(MusicBands.B,3) == 1;
        motion.advanceAllseeing(1.0 / 120, input);
        assert opacity > 0 && opacity == motion.ballOpacity : "The same H5 packet flashed twice";
        float middle = motion.displayTurns[2];
        input.sampleInputs(history, 866_666_667L, 883_333_333L);
        assert !input.heldInput && input.input(MusicBands.B,3) == 0;
        motion.advanceAllseeing(1.0 / 120, input);
        assert start > middle && middle > motion.turns[2] : "A held note reversed the bass ring";
    }

    private static void allseeingSnarePacket() {
        int s = MusicBands.CANYON_LEVELS + 8 * MusicBands.S;
        for (boolean sustained : new boolean[]{false, true}) {
            MusicBands bands = new MusicBands();
            PatternMotion motion = new PatternMotion();
            MusicSnapshots history = new MusicSnapshots();
            float[] packet = new float[MusicBands.SNAPSHOT_SIZE];
            packet[s] = 1;
            packet[s+7] = sustained ? 1 : 0;
            history.record(848_000_000L, packet);
            packet[s+7] = 1;
            history.record(864_000_000L, packet);
            packet[s+7] = sustained ? 1 : 0;
            history.record(880_000_000L, packet);
            bands.sampleInputs(history, 833_333_333L, 850_000_000L);
            motion.advanceAllseeing(1.0/60, bands);
            bands.sampleInputs(history, 850_000_000L, 866_666_667L);
            motion.advanceAllseeing(1.0/60, bands);
            assert motion.snareOpacity == .25f;
            float orbit = motion.snareOrbit, turn = motion.snareTurn;
            bands.sampleInputs(history, 866_666_667L, 875_000_000L);
            assert bands.heldInput;
            motion.advanceAllseeing(1.0/120, bands);
            float midOrbit = motion.snareOrbit, midTurn = motion.snareTurn;
            bands.sampleInputs(history, 866_666_667L, 883_333_333L);
            motion.advanceAllseeing(1.0/120, bands);
            assert Math.abs(midOrbit - (orbit + motion.snareOrbit) * .5f) < 1e-6f;
            assert Math.abs(midTurn - (turn + motion.snareTurn) * .5f) < 1e-6f;
            assert turn < midTurn && midTurn < motion.snareTurn : "A held S7 peak reversed the loops";
        }
    }

    private static void allseeingSnareCurve() {
        PatternMotion motion = new PatternMotion();
        // A 10% S7 input maps to .028. Using .1 directly reverses the orbit.
        motion.advanceAllseeing(1, note(MusicBands.S, 7, .1f));
        assert Math.abs(motion.snareOrbit - .06045867) < 1e-6;
        assert Math.abs(motion.snareTurn - .353856) < 1e-6;
    }

    private static void allseeingDirectControls() {
        MusicBands input = new MusicBands();
        MusicSnapshots history = new MusicSnapshots();
        PatternMotion motion = new PatternMotion();
        float[] silence = new float[MusicBands.SNAPSHOT_SIZE], peak = silence.clone();
        peak[MusicBands.CANYON_LEVELS + 8*MusicBands.K] = .25f;
        peak[MusicBands.CANYON_LEVELS + 8*MusicBands.S + 3] = .5f;
        peak[MusicBands.CANYON_LEVELS + 8*MusicBands.B + 4] = .75f;
        // Two consecutive ticks with the same peak, each ending on a quiet packet.
        for (int tick = 0; tick < 2; tick++) {
            long start = Math.round(tick * 1e9 / 60);
            history.record(start + 5_000_000, peak);
            history.record(start + 15_000_000, silence);
            input.sampleInputs(history, start, Math.round((tick+1) * 1e9 / 60));
            motion.advanceAllseeing(1.0 / 60, input);
        }
        float[] level = {.15625f, .5f, .75f, .15625f, 0, 0}; // smoothstep(.25) for both K0 rules
        assert java.util.Arrays.equals(motion.audio, level);
        // The next two 144 Hz frames first hold silence, then see fresh silence.
        // A late peak in this same tick must not produce a dip and a second pulse.
        history.record(42_000_000L, silence);
        history.record(49_000_000L, peak);
        for (int frame = 1; frame <= 2; frame++) {
            input.sampleInputs(history, 33_333_333L, 33_333_333L + Math.round(frame * 1e9 / 144));
            assert input.heldInput == (frame == 1);
            motion.advanceAllseeing(1.0 / 144, input);
            assert java.util.Arrays.equals(motion.audio, level) : "Early quiet packet moved the ring";
        }
        input.sampleInputs(history, 33_333_333L, 50_000_000L);
        motion.advanceAllseeing((1 - motion.allseeingFraction()) / 60, input);
        assert java.util.Arrays.equals(motion.audio, level);
        motion.advanceAllseeing(1.5 / 60, new MusicBands());
        float[] released = {0, 0, 0, .09228515625f, 0, 0}; // k01 retains three peaks in four samples
        for (int i=0; i<level.length; i++) assert motion.audio[i] == .5f * (level[i]+released[i]);
    }

    private static MusicBands note(int detector, int band, float value) {
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        signal[MusicBands.CANYON_LEVELS + 8*detector + band] = value;
        MusicBands input = new MusicBands();
        input.advance(1f / 60, signal);
        return input;
    }

    private static void allseeingKick() {
        MusicBands quiet = new MusicBands();
        PatternMotion motion = new PatternMotion();
        motion.advanceAllseeing(10. / 60, quiet);
        motion.advanceAllseeing(1. / 60, note(MusicBands.K, 0, 1));
        motion.advanceAllseeing(1. / 60, quiet);
        assert motion.audio[0] == 1 && Math.abs(motion.audio[3] - .028) < 1e-6;
        assert motion.audio[4] == 0 && motion.audio[5] == 0;
        motion.advanceAllseeing(1. / 60, quiet);
        assert motion.audio[0] == 0 && Math.abs(motion.audio[3] - .028) < 1e-6;

        MusicBands grid = note(MusicBands.K, 5, 1);
        motion = new PatternMotion();
        motion.advanceAllseeing(11. / 60, grid);
        double ramp = 9.5 / 41.492393;
        assert Math.abs(motion.audio[4] - ramp*ramp*(3 - 2*ramp)) < 1e-6;
        assert motion.audio[0] == 0 && motion.audio[3] == 0 && motion.audio[5] == 0;
        motion.advanceAllseeing(33. / 60, grid);
        assert motion.audio[4] == 1;
        motion.advanceAllseeing(60. / 60, quiet);
        assert motion.audio[4] == 0;

        for (float level : new float[]{0, .5f, 1}) {
            motion = new PatternMotion();
            float value = .323077f + level * (.338462f - .323077f);
            motion.advanceAllseeing(4. / 60, note(MusicBands.K, 7, value));
            assert Math.abs(motion.audio[5] - level) < 1e-5;
            assert motion.audio[0] == 0 && motion.audio[3] == 0 && motion.audio[4] == 0;
        }
    }

    private static void allseeingHatTrigger() {
        PatternMotion motion = new PatternMotion();
        motion.advanceAllseeing(1. / 60, note(MusicBands.H, 7, .2849f));
        assert motion.hatPhase[0] == 0;
        MusicBands high = note(MusicBands.H, 7, .2851f);
        motion.advanceAllseeing(1. / 120, high);
        float preview = motion.displayHats[0];
        assert preview > 0 && motion.hatPhase[0] == 0;
        motion.advanceAllseeing(1. / 120, high);
        assert motion.hatPhase[0] == 2 * preview;
        motion.advanceAllseeing(24, high);
        for (float phase : motion.hatPhase) assert phase == 0 : "A held H7 relaunched the hats";
    }

    private static void allseeingAccents() {
        MusicBands input = new MusicBands();
        PatternMotion motion = new PatternMotion();
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        int s = MusicBands.CANYON_LEVELS + 8 * MusicBands.S;
        int h5 = MusicBands.CANYON_LEVELS + 8 * MusicBands.H + 5;
        signal[s+1] = .51f;
        signal[h5] = .18f;
        input.advance(1f / 60, signal);
        motion.advanceAllseeing(1.0 / 60, input);
        assert motion.dotScale == 0 && motion.ballOpacity == 0;
        signal[s+1] = signal[s+5] = signal[s+6] = signal[h5] = 1;
        input.advance(1f / 60, signal);
        motion.advanceAllseeing(12.0 / 60, input);
        assert motion.dotScale == 1 && motion.dotTint == 1 && motion.dotSnap == 1;
        assert motion.ballOpacity == .66f && motion.hatPhase[0] == 0;
        motion.sampleBalls(86400, 1920, 1080);
        float[] initial = motion.ballCentres.clone();
        motion.sampleBalls(86400 + 1.0 / 60, 1920, 1080);
        for (int i = 0; i < 2 * PatternMotion.BALLS; i += 2) {
            double dx = Math.IEEEremainder(motion.ballCentres[i] - initial[i], 2120);
            double dy = Math.IEEEremainder(motion.ballCentres[i+1] - initial[i+1], 1280);
            assert Math.abs(Math.hypot(dx, dy) - 1.666) < .0002 : "H5 movement changed";
        }
        motion.advanceAllseeing(15.0 / 60, new MusicBands());
        assert motion.ballOpacity > 0 && motion.ballOpacity < .66f;
        motion.advanceAllseeing(65.0 / 60, new MusicBands());
        assert motion.ballOpacity == 0 && motion.dotScale == 0 && motion.dotTint == 0 && motion.dotSnap == 0;
        PatternMotion loops = new PatternMotion();
        java.util.Arrays.fill(signal, 0);
        signal[s] = 1;
        input.advance(1f / 60, signal);
        loops.advanceAllseeing(2.0 / 60, input);
        assert loops.snareOpacity == .25f && loops.ballOpacity == 0 && loops.dotScale == 0;
        assert Math.abs(loops.snareOrbit - .0032) < 1e-6 && Math.abs(loops.snareTurn - .0096) < 1e-6;
        signal[s+7] = 1;
        input.advance(1f / 60, signal);
        float orbit = loops.snareOrbit, turn = loops.snareTurn;
        loops.advanceAllseeing(1.0 / 120, input);
        assert Math.abs(loops.snareOrbit - orbit + .008 * 1.222222) < 1e-6;
        assert Math.abs(loops.snareTurn - turn - .008 * 2.75) < 1e-6;
        loops.advanceAllseeing(15.0 / 60, new MusicBands());
        assert loops.snareOpacity == 0;
        PatternMotion ramp = new PatternMotion();
        signal[s+7] = 0;
        signal[s+2] = 1;
        input.advance(1f / 60, signal);
        ramp.advanceAllseeing(1.0 / 60, input);
        assert ramp.snareOrbit > 0;
        ramp.advanceAllseeing(27.0 / 60, input);
        orbit = ramp.snareOrbit;
        ramp.advanceAllseeing(1.0 / 60, input);
        assert Math.abs(ramp.snareOrbit - orbit + .016 * 1.222222) < 1e-6;
    }

    // Sample the renderer between two known physics steps, including rotations past 2π.
    private static void highRefresh(int hz) {
        MusicBands input = new MusicBands();
        float[] spectrum = new float[MusicBands.SNAPSHOT_SIZE];
        java.util.Arrays.fill(spectrum, MusicBands.CANYON_LEVELS, spectrum.length, .85f);
        input.advance(1f / 60, spectrum);
        PatternMotion original = new PatternMotion(), shown = new PatternMotion();
        float[] previousAudio = new float[original.audio.length];
        AlienCells sites = new AlienCells();
        float[] turns = new float[12], x = new float[AlienCells.SITES], y = new float[AlienCells.SITES];
        int tick = 0;
        for (int frame = 1; frame <= hz * 3; frame++) {
            double time = 60.0 * frame / hz;
            while (tick < time) {
                System.arraycopy(original.turns, 0, turns, 0, turns.length);
                System.arraycopy(original.audio, 0, previousAudio, 0, previousAudio.length);
                System.arraycopy(sites.x, 0, x, 0, x.length);
                System.arraycopy(sites.y, 0, y, 0, y.length);
                original.advanceAllseeing(1f/60, input);
                sites.step(input);
                tick++;
            }
            shown.advanceAllseeing(1f/hz, input);
            shown.advanceAlien(1f/hz, input);
            double phase = time - tick + 1;
            for (int i = 0; i < previousAudio.length; i++) {
                double expected = previousAudio[i] + phase * (original.audio[i] - previousAudio[i]);
                assert Math.abs(shown.audio[i] - expected) < 1e-5 : "Kick interpolation at " + hz + " Hz";
            }
            for (int i = 0; i < turns.length; i++) {
                double arc = Math.IEEEremainder(original.turns[i] - turns[i], 2*Math.PI);
                double actual = Math.IEEEremainder(shown.displayTurns[i] - turns[i], 2*Math.PI);
                assert Math.abs(phase * arc - actual) < .00001 : "Held or reversed ring at " + frame;
            }
            for (int i = 0; i < x.length; i++) {
                if (phase < 1 && (Math.abs(sites.x[i]-x[i]) > 1170 || Math.abs(sites.y[i]-y[i]) > 666)) {
                    assert shown.displayCells.x[i] == x[i] && shown.displayCells.y[i] == y[i];
                    continue;
                }
                assert Math.abs(shown.displayCells.x[i] - (x[i] + phase * (sites.x[i]-x[i]))) < .002;
                assert Math.abs(shown.displayCells.y[i] - (y[i] + phase * (sites.y[i]-y[i]))) < .002;
            }
            if (phase == 1) {
                assert shown.alien.frame == tick && shown.displayCells == shown.alien;
                assert java.util.Arrays.equals(original.turns, shown.turns);
                assert java.util.Arrays.equals(original.hatPhase, shown.hatPhase);
                for (int i = 0; i < original.jumpPhase.length; i++)
                    assert Math.abs(original.jumpPhase[i] - shown.jumpPhase[i]) < 1e-6;
                assert java.util.Arrays.equals(sites.x, shown.alien.x);
                assert java.util.Arrays.equals(sites.y, shown.alien.y);
            }
        }
    }

    private static void alienFractionalRefresh() {
        // Frame 3001 at 120000/1001 Hz falls just after a boundary reflection.
        PatternMotion motion = new PatternMotion();
        MusicBands quiet = new MusicBands();
        motion.advanceAlien(3001 * 1001. / 120000, quiet);
        assert motion.alien.frame == 1502 && motion.displayCells != motion.alien;
        assert Math.abs(motion.displayCells.x[248]) > 960 && Math.abs(motion.displayCells.y[248]) > 540
                : "An offscreen site flashed across the picture between ticks";
        assert motion.slowAlien.frame == motion.alien.frame && motion.displaySlowAlien != motion.slowAlien;
        assert !java.util.Arrays.equals(motion.slowAlien.x, motion.alien.x);
    }

    private static void alienSpeed() {
        MusicBands input = new MusicBands();
        MusicBands quiet = new MusicBands();
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        int[] notes = {1,1,7,2};
        for (int i = 0; i < 4; i++) {
            int band = MusicBands.CANYON_LEVELS + i*8 + notes[i];
            for (float level : new float[]{Math.nextDown(.475f), .475f, Math.nextUp(.475f)}) {
                signal[band] = level;
                input.advance(1f/60, signal);
                for (boolean background : new boolean[]{false,true}) {
                    AlienCells active = new AlienCells(background), idle = new AlienCells(background);
                    active.step(input);
                    idle.step(quiet);
                    assert java.util.Arrays.equals(active.x, idle.x) == (level <= .475f);
                }
            }
            // A single rising edge drives the background from 10 to 25, with
            // 21 ticks each for attack, hold and release. Hold starts on tick 21.
            signal[band] = 1;
            input.advance(1f/60, signal);
            AlienCells slow = new AlienCells(true);
            for (int tick = 1; tick <= 63; tick++) {
                float actual = slow.advanceSpeed(tick == 1 ? input : quiet);
                double t = Math.max(0, Math.min(1, Math.min(tick, 62-tick)/21.));
                assert Math.abs(actual - (10 + 15*t*t*(3-2*t))) < .00001 : "Slow disks at tick " + tick;
            }
            signal[band] = 0;
        }
        PatternMotion full = new PatternMotion(), half = new PatternMotion();
        for (int tick = 1; tick <= 63; tick++) {
            MusicBands bands = tick == 1 ? input : quiet;
            full.advanceAlien(1./60, bands);
            half.advanceAlien(1./120, bands);
            half.advanceAlien(1./120, bands);
            assert java.util.Arrays.equals(full.displaySlowAlien.x, half.displaySlowAlien.x);
            assert java.util.Arrays.equals(full.displaySlowAlien.y, half.displaySlowAlien.y);
        }
    }

    private static void alienWidth() {
        // Descending 0.125 Hz input from the live rule and the prior queued masks.
        double seconds = 8 - Math.acos(1 - 2*.13485300540924072)/(Math.PI*.25);
        float current = PatternMotion.alienWidthPhase(seconds);
        float prior = PatternMotion.alienWidthPhase(seconds - 1./60);
        assert Math.abs(50 + 70*current - 53.47558975) < .00001;
        assert Math.abs(50 + 60*current - 52.97907639) < .00001;
        assert Math.abs(50 + 70*prior - 53.69930649) < .00001;
        assert Math.abs(50 + 60*prior - 53.17083359) < .00001;
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        MusicBands input = new MusicBands();
        for (float level : new float[]{.05f,.1f,.15f,.2f,.75f}) {
            signal[MusicBands.CANYON_LEVELS + MusicBands.B*8 + 7] = level;
            input.advance(1f/60,signal);
            PatternMotion motion = new PatternMotion();
            motion.advanceAlien(4./60, input);
            float expected = level <= .1f ? 0 : level >= .2f ? 1 : .5f;
            assert Math.abs(motion.bassWidthAmount - expected) < .00001 : "Bass width at " + level;
        }
    }

    private static void alienJunction() {
        AlienCells sites = new AlienCells();
        java.util.Arrays.fill(sites.x, 9000);
        // Draw 1023, with a third site on the upper corner's circumcircle.
        sites.x[80] = -799.950195f; sites.y[80] = 475.807129f;
        sites.x[122] = -929.653076f; sites.y[122] = 501.682098f;
        sites.x[180] = -873.007507f; sites.y[180] = 447.610168f - 78.30989f;
        AlienCells.Mesh mesh = new AlienCells.Mesh();
        int n = mesh.update(sites, 1440), splits = 0, ink = 0;
        for (int i = 0; i < n; i++) {
            int j = AlienCells.Mesh.STRIDE*i;
            float x = mesh.triangles.get(j), y = mesh.triangles.get(j+1);
            float ax = x + mesh.triangles.get(j+2), ay = y + mesh.triangles.get(j+3);
            if (Math.abs(ax + 867.382324f) > .001f || Math.abs(ay - sites.y[80]) > .001f) continue;
            splits++;
            if (mesh.triangles.get(j+6) != 80) continue;
            assert Math.abs(x + mesh.triangles.get(j+4) + 873.007507f) < .001f;
            assert Math.abs(y + mesh.triangles.get(j+5) - 447.610168f) < .001f;
            assert mesh.triangles.get(j+7) == 1 : "Wrong endpoint swatch";
            ink++;
        }
        assert splits == 2 && ink == 1 : "Missing shared horizontal junction";
        // When the right site's Y already meets a corner, no extra triangle is needed.
        sites.x[80] = -10; sites.y[80] = 0;
        sites.x[122] = 10; sites.y[122] = 0;
        sites.x[180] = 0; sites.y[180] = 10;
        n = mesh.update(sites, 1440);
        int vertical = 0;
        for (int i = 0; i < n; i++) {
            int j = AlienCells.Mesh.STRIDE*i;
            float x = mesh.triangles.get(j);
            if (x + mesh.triangles.get(j+2) == 0 && x + mesh.triangles.get(j+4) == 0) vertical++;
        }
        assert vertical == 2 : "Split at an existing endpoint";
    }

    private record Edge(float ax, float ay, float bx, float by) {}

    public static void main(String[] args) {
        longOrbits();
        outerJumps();
        allseeingKick();
        allseeingHatTrigger();
        allseeingPacket();
        allseeingSnarePacket();
        allseeingSnareCurve();
        allseeingDirectControls();
        allseeingAccents();
        for (int hz : new int[]{30,60,90,120,144}) highRefresh(hz);
        alienFractionalRefresh();
        alienSpeed();
        alienWidth();
        alienJunction();
        MusicBands quiet = new MusicBands();
        AlienCells sites = new AlienCells();
        assert Math.abs(sites.x[0] + 218.449994) < .0001;
        assert Math.abs(sites.y[249] + 155.99538) < .0001;
        sites.step(quiet);
        // Independent first update from the captured seed, nominal drift and pair forces.
        assert Math.abs(sites.x[0] + 327.43795) < .003;
        assert Math.abs(sites.y[93] + 481.16696) < .003;
        assert Math.abs(sites.x[249] - 455.83257) < .003;
        AlienCells.Mesh mesh = new AlienCells.Mesh();
        java.util.HashSet<Edge> unmatched = new java.util.HashSet<>();
        int fades = 0;
        for (int tick=0; tick<150; tick++) {
            float width = tick < 75 ? 1440 : 1920, height = 1000;
            int n = mesh.update(sites, width);
            // Each site has at most one split on its leftward ray, shared by two cells.
            assert n > 7*AlienCells.SITES && n < 8*AlienCells.SITES+4;
            double area = 0;
            for (int i=0; i<n; i++) {
                int j = AlienCells.Mesh.STRIDE*i;
                float swatch = mesh.triangles.get(j+7), previous = mesh.triangles.get(j+8);
                float blend = mesh.triangles.get(j+9);
                assert swatch >= 0 && swatch < 4 && previous >= 0 && previous < 4;
                assert blend > 0 && blend <= 1;
                if (blend < 1 && swatch != previous) fades++;
                double ax = mesh.triangles.get(j+2), ay = mesh.triangles.get(j+3);
                double bx = mesh.triangles.get(j+4), by = mesh.triangles.get(j+5);
                double tri = .5*(ax*by-ay*bx);
                assert tri >= -.005 : "Voronoi edge reverses";
                area += tri;
                // Match endpoints as reconstructed by the shader. Area alone misses pixel gaps.
                float x = mesh.triangles.get(j), y = mesh.triangles.get(j+1);
                float x0 = x + (float)ax, y0 = y + (float)ay;
                float x1 = x + (float)bx, y1 = y + (float)by;
                if ((x0 == x1 && Math.abs(x0) == width) || (y0 == y1 && Math.abs(y0) == height)
                        || (x0 == x1 && y0 == y1)) continue;
                if (!unmatched.remove(new Edge(x1,y1,x0,y0))) {
                    boolean added = unmatched.add(new Edge(x0,y0,x1,y1));
                    assert added : "Repeated Voronoi edge";
                }
            }
            assert unmatched.isEmpty() : "Unpaired Voronoi edge at tick " + tick;
            assert Math.abs(area/(4*width*height)-1) < .00001 : "Area at tick "+tick+": "+area+" / "+(4.*width*height);
            sites.step(quiet);
        }
        assert fades > 0 : "A changing junction must fade between endpoint swatches";
        for (int fps : new int[]{30,60,120}) {
            PatternMotion scene = new PatternMotion();
            for (int i=0; i<fps; i++) scene.advanceAllseeing(1f/fps,quiet);
            assert Math.abs(scene.turns[8]-.361111f*.016f*60) < 1e-5;
            assert Math.abs(scene.turns[9]-1.027778f*.016f*60) < 1e-5;
        }
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        MusicBands bass = new MusicBands();
        PatternMotion ornaments = new PatternMotion();
        signal[MusicBands.CANYON_LEVELS + MusicBands.B*8 + 3] = .57f;
        bass.advance(1f/60, signal);
        ornaments.advanceAllseeing(1f/60, bass);
        assert ornaments.accentOpacity == 0;
        signal[MusicBands.CANYON_LEVELS + MusicBands.B*8 + 3] = 1;
        bass.advance(1f/60, signal);
        for (int i=0; i<10; i++) ornaments.advanceAllseeing(1f/60, bass);
        assert ornaments.accentOpacity == 1;
        for (int i=0; i<20; i++) ornaments.advanceAllseeing(1f/60, quiet);
        assert Math.abs(ornaments.accentOpacity-.5f) < 1e-5;
        signal[MusicBands.CANYON_LEVELS + MusicBands.B*8 + 3] = 0;
        signal[MusicBands.CANYON_LEVELS + MusicBands.H*8 + 7] = 1;
        MusicBands hiHat = new MusicBands();
        hiHat.advance(1f/60, signal);
        for (int fps : new int[]{30,60,120}) {
            PatternMotion jumps = new PatternMotion();
            jumps.advanceAllseeing(1f/60, hiHat);
            float step = jumps.hatPhase[0];
            assert step > 0 && step != jumps.hatPhase[1];
            for (int i=0; i<fps; i++) jumps.advanceAllseeing(1f/fps, quiet);
            jumps.advanceAllseeing(1f/60, hiHat);
            assert Math.abs(jumps.hatPhase[0] - 62*step) < 1e-6 : "Tap restarted a travelling particle";
            for (int i=0; i<24*fps; i++) jumps.advanceAllseeing(1f/fps, quiet);
            for (float phase : jumps.hatPhase) assert phase == 0 : "Particle remained after its jump";
        }
        PatternMotion active = new PatternMotion();
        active.advanceAlien(1f/60, hiHat);
        assert active.heights[MusicBands.H] == 1 && active.spreads[MusicBands.H] == 0;
        assert java.util.Arrays.equals(active.dotRadii,new float[]{3,3,6,3});
        assert java.util.Arrays.equals(active.slowDotRadii,new float[]{3,3,12,3});
        assert active.centres[MusicBands.H] == 0;
    }
}
