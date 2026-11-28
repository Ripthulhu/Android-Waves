// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetManager;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static android.opengl.GLES30.*;

/** Earth visual player. Time is shared by the wallpaper and screensaver. */
final class GaiaRenderer {
    private final int[] maps = new int[3];
    private WaveRenderer.Program program;

    // Circular fits to four stock camera tracks. Distances are measured in Earth radii.
    // Each row is seconds, degrees/second, distance, vertical FOV, and initial
    // eye direction, orbit axis, up direction and look bias in world coordinates.
    private static final float[][] ORBITS = {
            {113,1.22f,7.12f,30.76f, .681f,-.040f,.731f, -.447f,-.756f,.478f, .075f,.997f,-.024f, -.009f,-.006f,.008f},
            {79,.81f,2.60f,15.2f, -.971f,.130f,.202f, -.217f,-.829f,-.515f, -.423f,.553f,-.717f, -.090f,.194f,-.268f},
            {89,1.45f,4.16f,15.2f, .214f,-.556f,.803f, -.917f,-.398f,-.026f, .043f,.779f,.625f, .053f,.067f,.038f},
            {119,1.45f,6.90f,32.7f, -.814f,-.084f,-.575f, .21f,-.98f,.02f, -.137f,.979f,-.154f, .128f,.092f,-.291f}
    };

    GaiaRenderer(WaveRenderer renderer, AssetManager assets) throws Exception {
        try {
            program = renderer.program(assets, "gaiaVertex.vert", "gaiaFragment.frag");
            glGenTextures(maps.length, maps, 0);
            String[] names = {"surface", "clouds", "cities"};
            for (int i = 0; i < maps.length; i++) {
                glBindTexture(GL_TEXTURE_2D, maps[i]);
                uploadMap(WaveRenderer.read(assets, "gaia/" + names[i] + ".ktx"));
            }
            program.use();
            program.i("uSurface", 0);
            program.i("uClouds", 1);
            program.i("uCities", 2);
        } catch (Exception failure) {
            release();
            throw failure;
        }
    }

    // The offline encoder writes 2D ETC2 RGB KTX1 with a complete mip chain and no metadata.
    private static void uploadMap(byte[] bytes) throws IOException {
        ByteBuffer data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (data.remaining() < 64 || data.getInt(12) != 0x04030201
                || data.getInt(28) != GL_COMPRESSED_RGB8_ETC2 || data.getInt(60) != 0)
            throw new IOException("Invalid Earth texture header");
        int width = data.getInt(36), height = data.getInt(40), levels = data.getInt(56);
        data.position(64);
        for (int level = 0; level < levels; level++) {
            int size = data.getInt();
            if (size != ((width + 3) / 4) * ((height + 3) / 4) * 8 || size > data.remaining())
                throw new IOException("Invalid Earth texture mip level " + level);
            glCompressedTexImage2D(GL_TEXTURE_2D, level, GL_COMPRESSED_RGB8_ETC2, width, height, 0, size, data);
            data.position(data.position() + size);
            width = Math.max(1, width / 2);
            height = Math.max(1, height / 2);
        }
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    }

    void draw(float timeSeconds, int width, int height, float brightness, float skyGain, float earthGain) {
        float t = timeSeconds % 400;
        float[] orbit = ORBITS[0];
        for (float[] next : ORBITS) {
            orbit = next;
            if (t < orbit[0]) break;
            t -= orbit[0];
        }
        glViewport(0, 0, width, height);
        glDisable(GL_BLEND);
        glDisable(GL_CULL_FACE);
        glDisable(GL_DEPTH_TEST);
        glBindVertexArray(0);
        program.use();
        float aspect = (float) width / Math.max(1, height);
        // Fit the wide establishing shot on a phone, keep the close passes cropped.
        float field = (float) Math.tan(Math.toRadians(orbit[3]) * .5) * Math.max(1, .70f / aspect);
        program.f2("uProjection", field * aspect, field);
        program.f("uAngle", (float) Math.toRadians(t * orbit[1]));
        program.f("uDistance", orbit[2]);
        program.f3("uInitial", orbit[4], orbit[5], orbit[6]);
        program.f3("uAxis", orbit[7], orbit[8], orbit[9]);
        program.f3("uUp", orbit[10], orbit[11], orbit[12]);
        program.f3("uBias", orbit[13], orbit[14], orbit[15]);
        program.f("uCloudShift", (timeSeconds % 9600f) / 9600f);
        program.f2("uGain", brightness * skyGain, brightness * earthGain);
        for (int i = 0; i < maps.length; i++) {
            glActiveTexture(GL_TEXTURE0 + i);
            glBindTexture(GL_TEXTURE_2D, maps[i]);
        }
        glDrawArrays(GL_TRIANGLES, 0, 3);
    }

    void release() {
        glDeleteTextures(maps.length, maps, 0);
        java.util.Arrays.fill(maps, 0);
        program = null;
    }
}
