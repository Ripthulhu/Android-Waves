// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import static android.opengl.GLES30.*;

/** The Canyon presets specify a reflection curve for each colour channel. */
final class CanyonPalette {
    static final int WIDTH = 512;
    private final int[] texture = new int[1];
    private final FloatBuffer pixels = ByteBuffer.allocateDirect(WIDTH * 4 * Float.BYTES)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
    private float red = Float.NaN, green, blue, scale, bias, fade;
    private final float[] grazingRgb = new float[3];

    CanyonPalette() {
        glGenTextures(1, texture, 0);
        glBindTexture(GL_TEXTURE_2D, texture[0]);
        glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGBA16F, WIDTH, 1);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    }

    void bind(float[] preset) {
        glActiveTexture(GL_TEXTURE2);
        glBindTexture(GL_TEXTURE_2D, texture[0]);
        int edge = CanyonPresets.GRAZING_RGB;
        if (red == preset[8] && green == preset[9] && blue == preset[10] &&
                scale == preset[11] && bias == preset[12] && fade == preset[45] &&
                grazingRgb[0] == preset[edge] && grazingRgb[1] == preset[edge + 1] &&
                grazingRgb[2] == preset[edge + 2]) return;
        red = preset[8]; green = preset[9]; blue = preset[10];
        scale = preset[11]; bias = preset[12]; fade = preset[45];
        System.arraycopy(preset, edge, grazingRgb, 0, 3);
        pixels.clear();
        for (int x = 0; x < WIDTH; x++) {
            double grazing = grazingAt(x);
            for (int channel = 0; channel < 3; channel++) {
                pixels.put(reflection(preset, channel, grazing));
            }
            pixels.put(1f);
        }
        pixels.flip();
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, WIDTH, 1, GL_RGBA, GL_FLOAT, pixels);
    }

    // Low exponents bend sharply at normal incidence. Pack more samples there
    // and take the fourth root in canyonTerrain.frag to recover the texel index.
    static double grazingAt(int x) {
        double t = 1. - x / (WIDTH - 1.);
        return t * t * t * t;
    }

    static float reflection(float[] preset, int channel, double grazing) {
        // Blend a flat reflection with the shaped curve before a near-zero exponent can turn the whole ridge bright.
        double flat = preset[CanyonPresets.GRAZING_RGB + channel];
        double shaped = 1. - flat;
        double value = flat;
        if (shaped > 0. && grazing > 0.) value += shaped * Math.pow(grazing, preset[8 + channel] / shaped);
        return (float) ((value * preset[11] + preset[12]) * preset[45]);
    }

    void release() {
        glDeleteTextures(1, texture, 0);
    }
}
