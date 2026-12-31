// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.json.JSONObject;

/** Check the rendered sheet between native ticks, including the full 200-tick clock crossfade. */
public final class WavePresentationCheck {
    private static final int SECONDS = 4;
    private static final int[] IRREGULAR_MS = {4,9,8,14,7,5,11,6};

    public static void main(String[] args) throws Exception {
        JSONObject reference = new JSONObject(Files.readString(Path.of("app/src/main/assets/reference.json")));
        verifyProfileChanges(reference);
        // After warmup, these clocks wrap on the first or last tick of a 100 ms
        // frame in both presets. The same cases exercise both ticks at 30 Hz.
        for (double clock : new double[]{0,9.9973,9.9975}) {
            if (clock > 0) reference.getJSONObject("wave").put("clock",clock).put("smoothedClock",9.995);
            for (float blend : new float[]{0,1}) {
                WaveSimulation stock = initialized(reference,blend);
                float[][] samples = new float[SECONDS * 60 + 1][];
                for (int i=0; i<samples.length; i++) {
                    if (i>0) stock.advance(1f/60);
                    assert stock.presentationControls() == stock.controls : "Recomputed a native tick";
                    samples[i] = stock.controls.clone();
                }
                for (int hz : new int[]{10,30,60,120,144,0}) verify(reference,blend,samples,hz);
                verifyEmitterTicks(reference,blend,samples);
            }
        }
    }

    private static void verifyProfileChanges(JSONObject reference) throws Exception {
        WaveSimulation wave = new WaveSimulation(reference);
        float[] seed = wave.controls.clone();
        wave.setHomeProfile(1.27473f, 2.88939f, -1.34164f, 18.1208f, .1f);
        assert !Arrays.equals(seed, wave.controls) : "Paused dawn redraw kept day geometry";
        wave.setHomeProfile(1.27579f, 2.88782f, -1.33509f, 18.1208f, .0998587f);
        assert Arrays.equals(seed, wave.controls) : "Day no longer reproduces the captured seed";

        int initial = wave.revision;
        wave.prepareHomeProfile(1.27473f, 2.88939f, -1.34164f, 18.1208f, .1f);
        assert initial == wave.revision : "A live clock update should share the next animation step";
        wave.setHomeProfile(1.27473f, 2.88939f, -1.34164f, 18.1208f, .1f);
        assert !Arrays.equals(seed, wave.controls) : "A paused draw must finish the prepared update";
        WaveSimulation live = new WaveSimulation(reference);
        for (int i = 1; i <= 120; i++) {
            float angle = 14f - .0008f * i / 120f;
            int before = live.revision;
            live.prepareHomeProfile(1.2f, 3f, -1.83395f, angle, .1f);
            live.advanceTicks(.5);
            live.setHomeProfile(1.2f, 3f, -1.83395f, angle, .1f);
            assert live.revision == before + 1 : "Clock triggered an extra control update";
        }

        for (float blend : new float[]{0, .5f, 1}) {
            WaveSimulation day = initialized(reference, blend);
            wave = initialized(reference, blend);
            day.advanceTicks(60.0 / 144);
            wave.advanceTicks(60.0 / 144);
            float[] display = wave.presentationControls().clone();
            wave.setHomeProfile(1.2f, 3f, -1.83395f, 10f, .1f);
            assert Arrays.equals(display, wave.presentationControls()) == (blend == 1)
                    : "Unexpected night influence at music blend " + blend;
            int revision = wave.revision;
            wave.setHomeProfile(1.2f, 3f, -1.83395f, 10f, .1f);
            assert revision == wave.revision : "Recomputed a stable profile";
            if (blend == 1) {
                day.advanceTicks(30);
                wave.advanceTicks(30);
                assert Arrays.equals(day.controls, wave.controls) : "Home clock changed Purple motion";
            }
            wave.setHomeProfile(1.27579f, 2.88782f, -1.33509f, 18.1208f, .0998587f);
            assert Arrays.equals(day.controls, wave.controls);
            assert Arrays.equals(day.presentationControls(), wave.presentationControls())
                    : "Clock redraw advanced or rounded the fractional tick";
        }
    }

    private static WaveSimulation initialized(JSONObject reference,float blend) throws Exception {
        WaveSimulation wave = new WaveSimulation(reference);
        wave.setMusicBlend(blend);
        wave.advance(1f/60);
        return wave;
    }

    private static void verifyEmitterTicks(JSONObject reference,float blend,float[][] samples) throws Exception {
        WaveSimulation wave = initialized(reference,blend);
        int ticks = 0;
        // A 144 Hz draw can straddle the instant at which the emitter samples the sheet.
        for (int draw=1; draw<=SECONDS * 144; draw++) {
            double start = (draw-1)*60.0/144, end = draw*60.0/144;
            int boundary = (int)start + 1;
            if (boundary <= end) {
                ticks += wave.advanceTicks(boundary-start);
                assert ticks == boundary && Arrays.equals(wave.controls,samples[boundary])
                        : "Emitter mesh drifted at tick "+boundary;
                start = boundary;
            }
            if (end > start) ticks += wave.advanceTicks(end-start);
        }
    }

    private static void verify(JSONObject reference,float blend,float[][] samples,int hz) throws Exception {
        WaveSimulation wave = initialized(reference,blend);
        WaveSimulation untouched = initialized(reference,blend);
        long now = 0;
        int ticks = 0;
        long end = SECONDS * 1_000_000_000L;
        for (int i=1; now<end; i++) {
            long next = hz == 0 ? Math.min(end,now + IRREGULAR_MS[i%IRREGULAR_MS.length]*1_000_000L)
                    : Math.round(i*1e9/hz);
            float seconds = (next-now)/1e9f;
            now = next;
            ticks += wave.advance(seconds);
            untouched.advance(seconds);
            int revision = wave.revision;
            float[] display = wave.presentationControls();
            assert display == wave.presentationControls();
            assert wave.revision == revision && Arrays.equals(wave.controls,untouched.controls)
                    : "Presentation changed the particle emitter mesh";

            // Each visible control should follow the 60 Hz trajectory to within a
            // fraction of a pixel on the 2560-pixel-high desktop.
            double frame = now*60e-9;
            int k = Math.min(samples.length-2,(int)frame);
            float[] a = samples[k], b = samples[k+1];
            for (int c=0; c<display.length; c+=4) {
                double position = display[c+1]/display[c+3];
                if (Math.abs(display[c]/display[c+3])>1 || Math.abs(position)>1) continue;
                double expected = (1-(frame-k))*a[c+1]/a[c+3] + (frame-k)*b[c+1]/b[c+3];
                double error = 1280*Math.abs(position-expected);
                assert error < .15 : hz+" Hz at "+now+" ns differs by "+error+" px";
            }
        }
        assert ticks == samples.length-1 : "Wave speed changed";
    }
}
