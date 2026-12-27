// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetManager;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import static android.opengl.GLES30.*;

final class FibreRenderer implements MusicEffect {
    private static final FloatBuffer FIELD = buffer(FibreField.generate(92, 1)).asReadOnlyBuffer();
    private final WaveRenderer.Program strands;
    private final float[][] backgrounds;
    private final int[] fieldTexture = new int[1];
    private final int params, phase;

    // Load the CPU rules before the first audio tick, independently of shader compilation.
    static final class Bank {
        final float[][] backgrounds = new float[FibreMotion.VARIANTS][];
        final float[] seeds;

        Bank(JSONObject bank, WaveScene scene) throws JSONException {
            for (int i = 0; i < backgrounds.length; i++)
                backgrounds[i] = floats(bank.getJSONArray("background").getJSONArray(i));
            seeds = java.util.Arrays.copyOf(floats(bank.getJSONArray("seeds")), 200);
            // A second surface adopts the same live state.
            if (scene.fibreMotion == null) scene.fibreMotion = new FibreMotion();
            if (scene.fibreMotion.layers == null) {
                JSONArray records = bank.getJSONArray("layers");
                FibreMotion.Layer[] layers = new FibreMotion.Layer[records.length()];
                for (int i = 0; i < layers.length; i++) layers[i] = layer(records.getJSONObject(i));
                scene.fibreMotion.configure(layers, scene.musicVariant(WallpaperSettings.MUSIC_FIBRE));
            }
        }

        static Bank load(AssetManager assets, WaveScene scene) throws Exception {
            byte[] data = WaveRenderer.read(assets, "fibre.json");
            return new Bank(new JSONObject(new String(data, StandardCharsets.UTF_8)), scene);
        }
    }

    FibreRenderer(WaveRenderer renderer, AssetManager assets, Bank bank) throws Exception {
        backgrounds = bank.backgrounds;
        strands = renderer.program(assets, "fibre.vert", "fibre.frag");
        params = strands.location("uParams[0]");
        phase = strands.location("uPhase");

        strands.use();
        glUniform4fv(strands.location("uSeeds[0]"), 50, bank.seeds, 0);
        glGenTextures(1, fieldTexture, 0);
        glBindTexture(GL_TEXTURE_2D, fieldTexture[0]);
        // A cell carries its four corners, so one unfiltered read retains the worker's
        // float precision without relying on GL_OES_texture_float_linear.
        int n = FibreField.SIZE;
        FloatBuffer cells = ByteBuffer.allocateDirect(n * n * 4 * Float.BYTES)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        for (int y = 0; y < n; y++) {
            int top = y * n, bottom = Math.min(y + 1, n - 1) * n;
            for (int x = 0; x < n; x++) {
                int right = Math.min(x + 1, n - 1);
                cells.put(FIELD.get(top + x)).put(FIELD.get(top + right));
                cells.put(FIELD.get(bottom + x)).put(FIELD.get(bottom + right));
            }
        }
        cells.flip();
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA32F, n, n, 0, GL_RGBA, GL_FLOAT, cells);
    }

    // Odyssey's radial shade still uses the scalar field and hardware filtering.
    static void uploadField() {
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_R16F, FibreField.SIZE, FibreField.SIZE, 0, GL_RED, GL_FLOAT,
                FIELD.duplicate());
    }

    static FibreMotion.Layer layer(JSONObject record) throws JSONException {
        float[] base = floats(record.getJSONArray("base"));
        JSONArray variants = record.getJSONArray("variants"), rules = record.getJSONArray("rules");
        float[][] settings = new float[variants.length()][];
        for (int i = 0; i < settings.length; i++) {
            settings[i] = base.clone();
            JSONArray patch = variants.getJSONArray(i);
            for (int j = 0; j < patch.length(); j += 2) {
                settings[i][patch.getInt(j)] = (float) patch.getDouble(j + 1);
            }
        }
        FibreMotion.Rule[] bindings = new FibreMotion.Rule[rules.length()];
        for (int i = 0; i < bindings.length; i++) bindings[i] = new FibreMotion.Rule(floats(rules.getJSONArray(i)));
        return new FibreMotion.Layer(record.getInt("count"), settings, bindings);
    }

    private static float[] floats(JSONArray a) throws JSONException {
        float[] values = new float[a.length()];
        for (int i = 0; i < values.length; i++) values[i] = (float) a.getDouble(i);
        return values;
    }

    private static FloatBuffer buffer(float[] values) {
        FloatBuffer data = ByteBuffer.allocateDirect(values.length * Float.BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer();
        data.put(values).flip();
        return data;
    }

    @Override public void draw(WaveScene scene, float background, float light, int displayShortSide,
                               WaveRenderer.Target target) {
        int variant = scene.musicVariant(WallpaperSettings.MUSIC_FIBRE);
        float[] rgb = backgrounds[variant];
        target.bind();
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_CULL_FACE);
        glDisable(GL_SCISSOR_TEST);
        glClearColor(rgb[0] * background, rgb[1] * background, rgb[2] * background, 1);
        glClear(GL_COLOR_BUFFER_BIT);
        FibreMotion motion = scene.fibreMotion;
        if (light <= 0) return;
        glBindVertexArray(0);
        strands.use();
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, fieldTexture[0]);
        strands.i("uField", 0);
        strands.f2("uSize", target.width, target.height);
        // Continue the original 127 intervals at their native spacing on either side of the PS3 frame.
        int extra = (int) Math.ceil(Math.max(0, target.width * 9.0 / (target.height * 16.0) - 1) * 63.5);
        strands.i("uExtraPoints", extra);
        strands.f("uLight", light);
        strands.f("uOpacity", MusicEffect.foregroundOpacity(background, light));
        glEnable(GL_BLEND);
        glBlendEquation(GL_FUNC_ADD);
        glBlendFuncSeparate(GL_ONE, GL_ONE_MINUS_SRC_ALPHA, GL_ZERO, GL_ONE);
        float step = (float) motion.fraction * .016f;
        for (int i = 0; i < motion.layers.length; i++) {
            FibreMotion.State state = motion.states[i];
            float[] p = state.rendered;
            if (p[24] + p[25] + p[26] + p[27] == 0 && p[37] != 2) continue;
            if (p[37] == 3)
                strands.f2("uBend", motion.bendAngle(i, 0, scene.musicTime), motion.bendAngle(i, 1, scene.musicTime));
            glUniform4fv(params, FibreMotion.PARAMS / 4, p, 0);
            glUniform4f(phase, state.y + step * p[8], state.x + step * p[9],
                    state.tilt + step * p[10], state.tint + step * p[11]);
            int count = motion.layers[i].count;
            strands.i("uCount", count);
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 256 + 4 * extra, count);
        }
        glDisable(GL_BLEND);
    }

    @Override public void release() {
        glDeleteTextures(1, fieldTexture, 0);
    }
}
