// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import static android.opengl.GLES30.*;

/** The Canyon presets specify a reflection curve for each colour channel. */
final class CanyonPalette {
    private static final int WIDTH = 512;
    private final int[] texture = new int[1];
    private final FloatBuffer pixels = ByteBuffer.allocateDirect(WIDTH * 4 * Float.BYTES)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
    private float red = Float.NaN, green, blue, scale, bias, fade;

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
        if (red == preset[8] && green == preset[9] && blue == preset[10] &&
                scale == preset[11] && bias == preset[12] && fade == preset[45]) return;
        red = preset[8]; green = preset[9]; blue = preset[10];
        scale = preset[11]; bias = preset[12]; fade = preset[45];
        pixels.clear();
        for (int x = 0; x < WIDTH; x++) {
            double grazing = 1. - x / (WIDTH - 1.);
            for (int channel = 0; channel < 3; channel++) {
                double reflection = Math.pow(grazing, preset[8 + channel]);
                pixels.put((float) ((reflection * preset[11] + preset[12]) * preset[45]));
            }
            pixels.put(1f);
        }
        pixels.flip();
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, WIDTH, 1, GL_RGBA, GL_FLOAT, pixels);
    }

    void release() {
        glDeleteTextures(1, texture, 0);
    }
}
