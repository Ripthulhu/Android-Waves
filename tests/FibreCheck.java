package org.lgxmb.wallpaper;

import java.nio.file.Files;
import java.nio.file.Path;
import org.json.JSONArray;
import org.json.JSONObject;

public final class FibreCheck {
    public static void main(String[] args) throws Exception {
        float[] field = FibreField.generate(92, 1);
        // Original worker input at the borders and inside the field.
        int[] cells = {0, 7, 127, 128, 2049, 8888, 16000, 16383};
        float[] captured = {-.038221024f, -.14293714f, .008746787f, -.046142306f, -.054497708f,
                -.55555797f, .010252481f, -.043663692f};
        for (int i = 0; i < cells.length; i++) assert Math.abs(field[cells[i]] - captured[i]) < 1e-6;

        JSONObject bank = new JSONObject(Files.readString(Path.of("app/src/main/assets/fibre.json")));
        assert bank.getJSONArray("fields").length() == FibreMotion.PARAMS;
        assert bank.getJSONArray("background").length() == 6;
        assert bank.getJSONArray("seeds").length() == 197;
        JSONArray records = bank.getJSONArray("layers");
        FibreMotion.Layer[] layers = new FibreMotion.Layer[records.length()];
        int count = 0;
        for (int i = 0; i < layers.length; i++) {
            layers[i] = FibreRenderer.layer(records.getJSONObject(i));
            count += layers[i].count;
            assert layers[i].base.length == 6;
            for (float[] preset : layers[i].base) assert preset.length == FibreMotion.PARAMS;
            for (FibreMotion.Rule rule : layers[i].rules) {
                assert rule.low != rule.high && rule.input >= 0 && rule.input < 32;
                for (int j = 0; j < rule.targets.length; j += 2)
                    assert rule.targets[j] >= 0 && rule.targets[j] < FibreMotion.PARAMS;
            }
        }
        assert layers.length == 25 && count == 1394;
        firstKick(bank);
        paletteChangeBeforeKick(bank);
        paletteChanges(layers);
        overlappingRules(layers);
        mappedTriggers(layers);
        shaderSwitches(layers);
        longBends(layers);
        MusicBands quiet = new MusicBands();
        for (int variant = 0; variant < 6; variant++) {
            float expectedY = layers[0].base[variant][8] * .016f * 60;
            checkIntermediateFrames(layers, variant);
            for (int fps : new int[]{30, 60, 120, 144}) {
                FibreMotion motion = new FibreMotion();
                motion.configure(layers, 0);
                for (int i = 0; i < fps; i++) motion.advance(1f / fps, quiet, variant);
                assert Math.abs(motion.states[0].y - expectedY) < 1e-5;
                // A second render surface attaching during a handoff shares the existing phases.
                motion.configure(layers, variant);
                assert Math.abs(motion.states[0].y - expectedY) < 1e-5;
            }
        }
        // Fibre 01's first kick band moves layer 1's spatial frequency from .30 to .31.
        // The captured rule attacks in one tick and releases in 7.260002 ticks.
        for (int fps : new int[]{60, 120}) {
            MusicBands audio = new MusicBands();
            float[] spectrum = new float[MusicBands.SNAPSHOT_SIZE];
            spectrum[MusicBands.CANYON_LEVELS] = 1;
            FibreMotion motion = new FibreMotion();
            motion.configure(layers, 0);
            audio.advance(1f / 60, spectrum);
            for (int i = 0; i < fps / 60; i++) motion.advance(1f / fps, audio, 0);
            assert Math.abs(motion.states[0].values[1] - .31f) < 1e-6;
            audio.advance(1f / 60, null);
            for (int i = 0; i < fps / 60; i++) motion.advance(1f / fps, audio, 0);
            float p = 1 - 1 / 7.260002f;
            assert Math.abs(motion.states[0].values[1] - (.30f + .01f * p*p*(3-2*p))) < 1e-6;
        }
    }

    private static WaveScene enterFibre(JSONObject bank, Object host, long start) throws Exception {
        WaveScene scene = new WaveScene();
        scene.initialize(new JSONObject(Files.readString(Path.of("app/src/main/assets/reference.json"))));
        scene.particles.limit = 0;
        scene.activate(host, WaveScene.Host.WALLPAPER);
        scene.advance(host, start);
        scene.setVisualizer(host, WallpaperSettings.MUSIC_FIBRE);
        new FibreRenderer.Bank(bank, scene);
        return scene;
    }

    private static void firstKick(JSONObject bank) throws Exception {
        for (int fps : new int[]{30, 60, 120, 144}) {
            Object host = new Object();
            long start = 1_000_000_000L;
            WaveScene scene = enterFibre(bank, host, start);
            MusicSnapshots history = new MusicSnapshots();
            float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
            signal[MusicBands.CANYON_LEVELS] = 1;
            history.record(start + 2_000_000, signal);
            signal[MusicBands.CANYON_LEVELS] = 0;
            history.record(start + 10_000_000, signal);
            for (int frame = 1; frame <= (fps + 29) / 30; frame++) {
                long now = start + Math.round(frame * 1e9 / fps);
                scene.advance(host, now, null, now, signal, history);
                if (frame == 1) new FibreRenderer.Bank(bank, scene); // A second surface attaches.
            }
            float p = 1 - 1 / 7.260002f;
            assert Math.abs(scene.fibreMotion.states[0].values[1] - (.30f + .01f * p*p*(3-2*p))) < 1e-6
                    : "Missed or repeated the first kick at " + fps + " Hz";
        }
    }

    private static void paletteChangeBeforeKick(JSONObject bank) throws Exception {
        Object host = new Object();
        long start = 1_000_000_000L;
        WaveScene scene = enterFibre(bank, host, start);
        MusicSnapshots history = new MusicSnapshots();
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        long now = start + 12_000_000;
        scene.advance(host, now, null, now, signal, history);
        scene.queueSessionVariant(WallpaperSettings.MUSIC_FIBRE, FibreMotion.VARIANTS);
        // The kick belongs to the second tick, even though a palette change splits the first.
        signal[MusicBands.CANYON_LEVELS] = 1;
        history.record(start + 18_000_000, signal);
        signal[MusicBands.CANYON_LEVELS] = 0;
        history.record(start + 19_000_000, signal);
        now = start + 20_000_000;
        scene.advance(host, now, null, now, signal, history);
        FibreMotion.State strand = scene.fibreMotion.states[0];
        assert scene.fibreMotion.variant == 1;
        assert strand.values[1] == .30f && Math.abs(strand.rendered[1] - .302f) < 1e-6;
        now = start + 34_000_000;
        scene.advance(host, now, null, now, signal, history);
        assert strand.values[1] == .31f;
    }

    private static void paletteChanges(FibreMotion.Layer[] layers) {
        for (int from = 0; from < FibreMotion.VARIANTS; from++) {
            int to = (from + 1) % FibreMotion.VARIANTS;
            FibreMotion changed = new FibreMotion(), reference = new FibreMotion();
            changed.configure(layers, from);
            reference.configure(layers, to);
            MusicBands audio = new MusicBands();
            float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
            signal[MusicBands.CANYON_LEVELS + 1] = .4f; // Opacity
            signal[MusicBands.CANYON_LEVELS + 15] = .03f; // Bend and vertical speed
            for (int frame = 1; frame <= 180; frame++) {
                audio.advance(1f / 144, frame <= 124 ? signal : null);
                // Change colour between two native ticks with both envelopes still active.
                changed.advance(1.0 / 144, audio, frame <= 121 ? from : to);
                reference.advance(1.0 / 144, audio, to);
                if (frame <= 121) continue;
                assert changed.fraction == reference.fraction : "Palette change reset the clock";
                for (int i = 0; i < layers.length; i++) {
                    FibreMotion.State a = changed.states[i], b = reference.states[i];
                    assert a.x == b.x && a.y == b.y && a.tilt == b.tilt && a.tint == b.tint;
                    assert java.util.Arrays.equals(a.values, b.values);
                    assert java.util.Arrays.equals(a.rendered, b.rendered);
                    if (a.rendered[37] == 3) {
                        for (int axis = 0; axis < 2; axis++)
                            assert changed.bendAngle(i, axis, frame / 144.0)
                                    == reference.bendAngle(i, axis, frame / 144.0);
                    }
                }
            }
        }
    }

    private static void overlappingRules(FibreMotion.Layer[] layers) {
        FibreMotion motion = new FibreMotion();
        motion.configure(layers, 0);
        MusicBands audio = new MusicBands();
        // Inferred envelope positions when the variation 2 job was queued (114538_509).
        for (int i : new int[]{0, 1}) {
            MusicEnvelope[] e = motion.states[i].envelopes;
            e[1].advance(.26863649f, 1, 1, 1);
            e[7].advance(.36259213f, 1, 1, 1);
            e[8].advance(.12638473f, 1, 1, 1);
        }
        for (int i : new int[]{9, 10}) {
            MusicEnvelope[] e = motion.states[i].envelopes;
            e[8].advance(.28493411f, 1, 1, 1);
            e[9].advance(.45070540f, 1, 1, 1);
        }
        motion.advance(0, audio, 1); // Reapply the envelopes without advancing them.
        assert Math.abs(motion.states[0].rendered[20] - 7.0383725f) < 1e-6;
        assert Math.abs(motion.states[1].rendered[20] - 1.4793172f) < 1e-6;
        assert Math.abs(motion.states[9].rendered[27] - .40450776f) < 1e-6;
        assert Math.abs(motion.states[10].rendered[27] - .36383566f) < 1e-6;

        // Three full kicks can erase the second layer's first strand group.
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        for (int k : new int[]{1, 2, 4}) signal[MusicBands.CANYON_LEVELS + k] = 1;
        audio.advance(1f / 60, signal);
        motion.advance(20.0 / 60, audio, 1);
        for (int variant = 0; variant < FibreMotion.VARIANTS; variant++) {
            motion.advance(0, audio, variant);
            assert Math.abs(motion.states[0].rendered[20] - 31.029413f) < 3e-6;
            assert motion.states[1].rendered[20] == 0;
            assert Math.abs(motion.states[9].rendered[27] - (variant == 3 ? 0 : .502746f)) < 1e-6;
            assert Math.abs(motion.states[10].rendered[27] - (variant == 3 ? 0 : .496078f)) < 1e-6;
        }
    }

    private static void mappedTriggers(FibreMotion.Layer[] layers) {
        MusicBands audio = new MusicBands();
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        int checked = 0;
        for (FibreMotion.Layer layer : layers) for (FibreMotion.Rule rule : layer.rules) {
            if (!rule.triggered) continue;
            MusicEnvelope envelope = new MusicEnvelope();
            int band = MusicBands.CANYON_LEVELS + rule.input;
            // Use the mapped threshold. For B7, .0285f / .03f rounds just above .95f.
            float edge = rule.low + .95f * (rule.high - rule.low);
            float below = Math.nextDown(edge), above = Math.nextUp(edge);
            for (float sample : new float[]{below, edge, above, edge, below}) {
                signal[band] = sample;
                audio.advance(1f / 60, signal);
                assert rule.advance(audio, envelope) == 0 : "Touching the threshold fired " + rule.input;
            }
            signal[band] = above;
            audio.advance(1f / 60, signal);
            assert rule.advance(audio, envelope) > 0;
            int duration = (int) (Math.ceil(rule.attack) + Math.ceil(rule.hold) + Math.ceil(rule.release));
            for (int i = 0; i <= duration; i++) rule.advance(audio, envelope);
            assert envelope.value() == 0 : "Held input retriggered " + rule.input;
            signal[band] = below;
            audio.advance(1f / 60, signal);
            assert rule.advance(audio, envelope) > 0 : "Missed falling edge on " + rule.input;
            checked++;
        }
        assert checked == 11;
    }

    private static void shaderSwitches(FibreMotion.Layer[] layers) {
        MusicBands input = new MusicBands();
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        FibreMotion motion = new FibreMotion();
        motion.configure(layers, 0);
        // Below the switch threshold, a cell rule must not affect bend amplitude or rate.
        signal[MusicBands.CANYON_LEVELS + 10] = .225f;
        input.advance(1f / 60, signal);
        motion.advance(1.0 / 60, input, 0);
        float[] bend = motion.states[2].rendered;
        assert bend[37] == 3 && bend[38] == layers[2].base[0][38] && bend[42] == 2;
        // The bend envelope keeps running while the cell program owns all six shader fields.
        signal[MusicBands.CANYON_LEVELS + 10] = .9f;
        signal[MusicBands.CANYON_LEVELS + 15] = .03f;
        input.advance(1f / 120, signal);
        for (int frame = 1; frame <= 200; frame++) {
            motion.advance(1.0 / 120, input, 0);
            for (int i = 2; i <= 3; i++) {
                float[] p = motion.states[i].rendered;
                if (frame == 1) {
                    assert p[37] == 3 && p[38] == layers[i].base[0][38];
                } else {
                    assert p[37] == 1 && p[38] == .01f && p[39] == -.955555f && p[40] == .344445f;
                    assert p[41] == 0 && p[42] == 0 && p[43] == 0;
                }
            }
        }
    }

    private static void longBends(FibreMotion.Layer[] layers) {
        FibreMotion motion = new FibreMotion();
        motion.configure(layers, 0);
        MusicBands input = new MusicBands();
        float[] spectrum = new float[MusicBands.SNAPSHOT_SIZE];
        double start = 30 * 86400;
        double previous = motion.bendAngle(2, 0, start);
        boolean modulated = false;
        for (int frame = 1; frame <= 432; frame++) {
            if (frame == 145) spectrum[MusicBands.CANYON_LEVELS + 15] = 1;
            input.advance(1f / 144, spectrum);
            motion.advance(1.0 / 144, input, 0);
            double angle = motion.bendAngle(2, 0, start + frame / 144.0);
            double step = Math.IEEEremainder(angle - previous, 2*Math.PI);
            if (frame <= 144) assert Math.abs(step - 2.0 / 144) < 1e-6;
            assert step > 0 && step <= 2.0 / 144 + 1e-6 : "Audio made a strand jump";
            if (step < 1.5 / 144) modulated = true;
            previous = angle;
        }
        assert modulated : "Expected a change in bend speed";
    }

    private static void checkIntermediateFrames(FibreMotion.Layer[] layers, int variant) {
        FibreMotion reference = new FibreMotion(), fast = new FibreMotion();
        reference.configure(layers, variant);
        fast.configure(layers, variant);
        MusicBands audio = new MusicBands();
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        for (int tick = 0; tick < 120; tick++) {
            java.util.Arrays.fill(signal, tick % 19 < 5 ? 1f : 0f);
            audio.advance(1f / 60, signal);
            reference.advance(1f / 60, audio, variant);
            fast.advance(1f / 120, audio, variant);
            for (int i = 0; i < layers.length; i++) {
                float[] a = fast.states[i].values, b = reference.states[i].values;
                float[] sample = fast.states[i].rendered;
                for (int k = 0; k < sample.length; k++) {
                    float expected = (a[k] + b[k]) * .5f;
                    if ((k >= 8 && k <= 11) || k >= 42) expected = b[k]; // Next speed drives the entire step.
                    if (k >= 37 && a[37] != b[37]) expected = a[k];
                    assert Math.abs(sample[k] - expected) <= 2 * Math.ulp(expected) + .00001f * Math.abs(b[k] - a[k]);
                }
            }
            fast.advance(1f / 120, audio, variant);
            for (int i = 0; i < layers.length; i++) {
                FibreMotion.State a = reference.states[i], b = fast.states[i];
                assert java.util.Arrays.equals(a.values, b.rendered);
                assert a.x == b.x && a.y == b.y && a.tilt == b.tilt && a.tint == b.tint;
            }
        }
    }
}
