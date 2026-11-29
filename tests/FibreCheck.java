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
        MusicBands quiet = new MusicBands();
        for (int variant = 0; variant < 6; variant++) {
            float expectedY = layers[0].base[variant][8] * .016f * 60;
            for (int fps : new int[]{30, 60, 120}) {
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
}
