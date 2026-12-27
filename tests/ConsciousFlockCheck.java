// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.nio.FloatBuffer;

public final class ConsciousFlockCheck {
    public static void main(String[] args) {
        wideCanvas();
        longTrails();
        kickRelease(120);
        kickRelease(144);
        gridTransitions();
        quietGrid();
        bloomTrigger();
        snareOnPresetChange();
        preservePaint();
        checkpointTail();
        float[] quiet = run(60, false), playing = run(60, true);
        float[] slow = run(30, true), fast = run(120, true);
        float difference = 0;
        int onScreen = 0;
        for (int i = 0; i < playing.length; i++) {
            assert Float.isFinite(playing[i]);
            assert Math.abs(playing[i]-slow[i]) < .01f && Math.abs(playing[i]-fast[i]) < .01f;
            difference += Math.abs(quiet[i]-playing[i]);
        }
        // Individual members can follow the figure eight beyond the edges.
        for (int i = 0; i < playing.length; i += ConsciousFlock.STAMP_FLOATS) {
            if (Math.abs(playing[i]) <= 960 && Math.abs(playing[i+1]) <= 540) onScreen++;
        }
        assert onScreen > 0;
        assert difference / playing.length > 10 : "The flocks should travel differently with music";
        for (int preset = 0; preset < 6; preset++) {
            subframes(preset,120);
            subframes(preset,144);
            entry(preset,1920,1080,0);
            entry(preset,6720,2560,60);
            entry(preset,1080,2400,0);
            entry(preset,800,600,0);
        }
        ConsciousFlock paint = new ConsciousFlock();
        MusicBands quietBands = new MusicBands();
        while (paint.ticks < 6000 && (paint.paintTick < 0 || paint.clearAlpha(paint.paintTick) < .999f))
            paint.advance(1f/60,quietBands);
        assert paint.clearAlpha(paint.paintTick) >= .999f : "Expected an authored canvas wipe";
        assert paint.replayStart() == paint.paintTick : "Surface handoff replayed already erased paint";
        WaveScene.CanvasCheckpoint erased = checkpoint(paint,paint.paintTick-1);
        assert !erased.canResume(paint) : "A completed wipe restored an earlier drawing";
        paint.setVariant(1);
        assert paint.oldestStamp() > paint.paintTick : "A preset change replayed another preset's ink";
        paint.advance(1f/120,quietBands);
        assert paint.brushFraction() == 0 : "A subframe reused the previous preset's brushes";
    }

    private static WaveScene.CanvasCheckpoint checkpoint(ConsciousFlock flock, long tick) {
        WaveScene.CanvasCheckpoint saved = new WaveScene.CanvasCheckpoint();
        saved.flock = flock;
        saved.tick = tick;
        saved.pixels = java.nio.ByteBuffer.allocate(4);
        return saved;
    }

    private static void checkpointTail() {
        ConsciousFlock flock = new ConsciousFlock();
        MusicBands quiet = new MusicBands();
        for (int i=0; i<1800; i++) flock.advance(1.0/60,quiet);
        WaveScene.CanvasCheckpoint saved = checkpoint(flock,flock.paintTick-180);
        assert saved.canResume(flock) : "A 30-second drawing lost its checkpoint";
        ConsciousFlock other = new ConsciousFlock();
        other.paintTick = flock.paintTick;
        assert !saved.canResume(other) : "Checkpoint belonged to another simulation";
        saved.tick = flock.oldestStamp()-1;
        assert saved.canResume(flock) : "The oldest retained stamp still completes this drawing";
        saved.tick--;
        assert !saved.canResume(flock) : "The brush ring no longer bridges this gap";
        saved.tick = flock.paintTick;
        flock.setVariant(1);
        flock.setVariant(0);
        assert !saved.canResume(flock) : "Returning to the same preset revived erased strokes";
    }

    private static void entry(int preset, int w, int h, int warmup) {
        ConsciousFlock flock = new ConsciousFlock();
        MusicBands quiet = new MusicBands();
        flock.setCanvasSize(w,h);
        for (int i=0; i<warmup; i++) flock.advance(1.0/60,quiet);
        flock.setVariant(preset);
        long start = flock.paintTick;
        flock.advance(1.0/144,quiet);
        boolean fresh = warmup == 0 || preset != 0;
        if (fresh) {
            assert flock.ticks == warmup && flock.paintTick == start+1
                    : "Blank first display frame for preset " + preset;
            assert flock.brushFraction() == 0;
        }
        assert flock.variant == preset && flock.paintTick >= flock.oldestStamp();
        for (float channel : flock.pigments) assert channel >= 0 && channel <= 1;
        FloatBuffer trail = FloatBuffer.allocate(ConsciousFlock.VISIBLE * ConsciousFlock.STAMP_FLOATS);
        flock.writeStamps(trail,flock.paintTick);
        flock.advance(1.0/60 - 1.0/144,quiet);
        if (fresh) assert flock.paintTick == start+1 : "First tick painted the entry twice";
        double c = Math.cos(ConsciousFlock.ROTATIONS[preset]), s = Math.sin(ConsciousFlock.ROTATIONS[preset]);
        double half = 540.0 * Math.max(w,h)/Math.min(w,h);
        for (int i=0; i<trail.capacity(); i+=ConsciousFlock.STAMP_FLOATS) {
            double x = trail.get(i), y = trail.get(i+1);
            if (Math.abs(c*x-s*y) < half && Math.abs(s*x+c*y) < 540) return;
        }
        throw new AssertionError("Blank preset " + preset + " on " + w + "x" + h);
    }

    private static void snareOnPresetChange() {
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        signal[MusicBands.CANYON_LEVELS + 8*MusicBands.S + 6] = 1;
        MusicBands bands = new MusicBands();
        bands.advance(1f/60, signal);
        for (int ticks : new int[]{5, 12}) {
            ConsciousFlock flock = new ConsciousFlock();
            for (int i = 0; i < ticks; i++) flock.advance(1.0/60, bands);
            long before = flock.paintTick;
            flock.setVariant(1);
            flock.advance(1.0/120, new MusicBands());
            assert flock.ticks == ticks && flock.paintTick == before + 1;
            FloatBuffer stamp = FloatBuffer.allocate(ConsciousFlock.VISIBLE * ConsciousFlock.STAMP_FLOATS);
            flock.writeStamps(stamp, flock.paintTick);
            // Before the first random gate, mix the new preset's first colour
            // with the current S6 weight. Tick five is smoothstep(.45).
            float s = ticks == 5 ? .42525f : 1;
            assert Math.abs(stamp.get(6) * 255 - (248 + 91*s)/(1+s)) < .001f;
            assert Math.abs(stamp.get(7) * 255 - (52 + 126*s)/(1+s)) < .001f;
            assert Math.abs(stamp.get(8) * 255 - (86 + 85*s)/(1+s)) < .001f;
        }
    }

    private static void kickRelease(int fps) {
        ConsciousFlock flock = new ConsciousFlock();
        MusicBands bands = new MusicBands();
        float[] kick = new float[MusicBands.SNAPSHOT_SIZE];
        kick[MusicBands.CANYON_LEVELS + 6] = .6f;
        for (int i=0; i<600; i++) flock.advance(1.0/60,bands);
        FloatBuffer tip = FloatBuffer.allocate(ConsciousFlock.VISIBLE * ConsciousFlock.STAMP_FLOATS);
        int at = 30 * ConsciousFlock.STAMP_FLOATS;
        flock.writeBrushes(tip,0);
        float x = tip.get(at), y = tip.get(at+1), dx = tip.get(at+2), dy = tip.get(at+3);
        float peak = 0;
        for (int i=0; i<8; i++) {
            bands.advance(1f/fps,flock.ticks < 601 ? kick : null);
            flock.advance(1.0/fps,bands);
            flock.writeBrushes(tip.clear(),flock.brushFraction());
            float travel = (tip.get(at)-x)*dx + (tip.get(at+1)-y)*dy;
            assert travel > 0 && travel <= 16.001f*60/fps : "Kick caused a tip to jump at " + fps;
            peak = Math.max(peak,travel);
            x = tip.get(at);
            y = tip.get(at+1);
        }
        assert peak > 15.9f*60/fps : "Kick did not accelerate the second flock";
    }

    private static void gridTransitions() {
        ConsciousFlock flock = new ConsciousFlock();
        MusicBands bands = new MusicBands();
        float[] beat = new float[MusicBands.SNAPSHOT_SIZE];
        beat[MusicBands.CANYON_LEVELS + 8*MusicBands.S + 7] = .8f;
        int row = ConsciousFlock.VISIBLE * ConsciousFlock.STAMP_FLOATS;
        FloatBuffer tips = FloatBuffer.allocate(2*row);
        for (int i=0; i<4; i++) {
            bands.advance(1f/60, i == 1 ? beat : null);
            flock.advance(1.0/60,bands);
            assert flock.gridActive() == (i == 1 || i == 2) : "Lost the first or last snapped endpoint";
            if (!flock.gridActive()) continue;
            flock.writeBrushes(tips.clear(),1);
            flock.writeBrushes(tips,0);
            for (int at=9; at<row; at+=ConsciousFlock.STAMP_FLOATS) {
                assert tips.get(at) == (i == 1 ? 1 : 0);
                assert tips.get(at+row) == (i == 2 ? 1 : 0);
            }
        }
    }

    private static void quietGrid() {
        ConsciousFlock flock = new ConsciousFlock();
        MusicBands bands = new MusicBands();
        int stride = ConsciousFlock.STAMP_FLOATS;
        FloatBuffer tips = FloatBuffer.allocate(ConsciousFlock.VISIBLE * stride);
        float[] beat = new float[MusicBands.SNAPSHOT_SIZE];
        beat[MusicBands.CANYON_LEVELS + 8*MusicBands.S + 7] = .2f;
        for (int tick=1; tick<=301; tick++) {
            bands.advance(1f/60, tick == 300 ? beat : null);
            flock.advance(1.0/60,bands);
            assert flock.glareAudioWeight() == 0 : "A grid change fired the music flash";
            if (tick < 210) assert !flock.gridActive();
            if (tick == 210) assert flock.gridActive() : "Missing the seeded quiet grid";
            if (tick == 219) {
                // The measured 85-tick BOTH rule at position 9.5/85.
                assert Math.abs(flock.gridAmount / .67f - .034681879f) < 1e-7f;
            }
            if (tick < 299) continue;
            flock.writeBrushes(tips.clear(),1);
            for (int i=30; i<60; i++) {
                boolean snare = tick == 300;
                assert tips.get(i*stride+9) == (snare ? 1f : .67f);
                assert tips.get(i*stride+10) == (snare ? (i < 45 ? .01f : .03f) : .20f);
                assert tips.get(i*stride+11) == (snare ? (i < 45 ? .01f : .20f) : .08f);
            }
        }
        // The committed tick still uses the snare spacing after the coarse grid resumes.
        flock.writeStamps(tips.clear(),flock.paintTick);
        assert tips.get(30*stride+10) == .01f && tips.get(45*stride+11) == .20f;
    }

    private static void bloomTrigger() {
        ConsciousFlock flock = new ConsciousFlock();
        MusicBands bands = new MusicBands();
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        int h3 = MusicBands.CANYON_LEVELS + 8*MusicBands.H + 3;
        for (float level : new float[]{.8f, .94f, .95f, .96f, .96f}) {
            signal[h3] = level;
            bands.advance(1f/60,signal);
            flock.advance(1.0/60,bands);
            assert flock.glareAudioWeight() == 0 : "Bloom triggered without a strict crossing";
        }
        for (float level : new float[]{.94f, .96f}) {
            signal[h3] = level;
            bands.advance(1f/60,signal);
            flock.advance(2.0/60,bands);
            assert flock.glareAudioWeight() > 0 : "Bloom missed an H3 edge";
            for (int tick=0; tick<310; tick++) flock.advance(1.0/60,bands);
            assert flock.glareAudioWeight() == 0 : "A steady H3 level repeated the flash";
        }
    }

    private static void preservePaint() {
        ConsciousFlock flock = new ConsciousFlock();
        MusicBands quiet = new MusicBands();
        flock.setCanvasSize(6720,2560);
        int gap = 0;
        long start = -1;
        // The quiet flock leaves this camera during the first minute. A hidden
        // tick without a wipe must not displace any paint needed by a new surface.
        for (int i=0; i<3600; i++) {
            long before = flock.paintTick;
            flock.advance(1.0/60,quiet);
            if (before != flock.paintTick) {
                gap = 0;
                continue;
            }
            if (gap++ == 0) start = flock.replayStart();
            assert flock.replayStart() == start && start <= before;
            if (gap >= 30) return;
        }
        throw new AssertionError("Offscreen travel consumed the paint history");
    }

    private static void longTrails() {
        ConsciousFlock flock = new ConsciousFlock();
        flock.ticks = Integer.MAX_VALUE - 1;
        flock.paintTick = Integer.MAX_VALUE - 1;
        flock.advance(3.0/60, new MusicBands());
        assert flock.ticks == Integer.MAX_VALUE + 2L;
        assert flock.paintTick > Integer.MAX_VALUE && flock.replayStart() > flock.paintTick - 360;
        FloatBuffer trail = FloatBuffer.allocate(ConsciousFlock.VISIBLE * ConsciousFlock.STAMP_FLOATS);
        flock.writeStamps(trail, flock.paintTick);
        assert trail.position() == trail.capacity();
    }

    private static void subframes(int preset, int fps) {
        ConsciousFlock worker = new ConsciousFlock(), display = new ConsciousFlock();
        worker.setVariant(preset);
        display.setVariant(preset);
        MusicBands bands = new MusicBands();
        int floats = ConsciousFlock.VISIBLE*ConsciousFlock.STAMP_FLOATS;
        FloatBuffer expected = FloatBuffer.allocate(floats), actual = FloatBuffer.allocate(floats);
        worker.advance(1f/60,bands);
        display.advance(1f/60,bands);
        float x = 0, y = 0;
        for (int i = 0; i <= fps; i++) {
            if (i != 0) display.advance(1f/fps,bands);
            while (worker.ticks < display.ticks) worker.advance(1f/60,bands);
            float phase = display.brushFraction();
            assert Math.abs(display.ticks+phase-1-60f*i/fps) < .0001f;
            display.writeBrushes(actual.clear(),phase);
            assert actual.get(0) != x || actual.get(1) != y : "Brush tip held for a display frame";
            x = actual.get(0);
            y = actual.get(1);
            worker.writeStamps(expected.clear(),worker.paintTick);
            display.writeStamps(actual.clear(),display.paintTick);
            assert java.util.Arrays.equals(expected.array(),actual.array()) : "Subframe changed saved paint";
        }
    }

    private static void wideCanvas() {
        ConsciousFlock flock = new ConsciousFlock();
        for (int preset = 0; preset < ConsciousFlock.ROTATIONS.length; preset++) {
            flock.setVariant(preset);
            float angle = ConsciousFlock.ROTATIONS[preset];
            float x = 1400 * (float) Math.cos(angle), y = -1400 * (float) Math.sin(angle);
            flock.setCanvasSize(1920,1080);
            assert !flock.onScreen(x, y);
            flock.setCanvasSize(6720,2560);
            assert flock.onScreen(x, y) && flock.onScreen(-x, -y) : "Lost visible side brushes in preset " + preset;
            assert !flock.onScreen(1.1f * x, 1.1f * y);
            if (preset >= 2) assert !flock.onScreen(x,-y) : "Visibility used the inverse rotation";
            flock.setCanvasSize(800,600);
            assert flock.onScreen(x*.5f, y*.5f) && !flock.onScreen(x*.55f, y*.55f);
        }
        flock.setVariant(0);
        flock.setCanvasSize(6720,2560);
        assert flock.onScreen(1417.5f, 540) && !flock.onScreen(1418, 0) && !flock.onScreen(0, 541);
    }

    private static float[] run(int fps, boolean music) {
        ConsciousFlock flock = new ConsciousFlock();
        MusicBands bands = new MusicBands();
        if (music) {
            float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
            java.util.Arrays.fill(signal, 0.8f);
            for (int i = 0; i < 60; i++) bands.advance(1f/60, signal);
        }
        for (int i = 0; i < 8*fps; i++) flock.advance(1f/fps,bands);
        int count = ConsciousFlock.VISIBLE*ConsciousFlock.STAMP_FLOATS;
        FloatBuffer buf = FloatBuffer.allocate(count);
        flock.writeBrushes(buf,1);
        return buf.array();
    }
}
