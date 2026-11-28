// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetManager;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static android.opengl.GLES30.*;

/** Earth visual player. Time is shared by the wallpaper and screensaver. */
final class GaiaRenderer {
    private final int[] maps = new int[4];
    private final float[] pose = new float[11];
    private WaveRenderer.Program program;

    GaiaRenderer(WaveRenderer renderer, AssetManager assets) throws Exception {
        try {
            program = renderer.program(assets, "gaiaVertex.vert", "gaiaFragment.frag");
            glGenTextures(maps.length, maps, 0);
            String[] names = {"surface", "clouds", "cities", "water"};
            for (int i = 0; i < maps.length; i++) {
                glBindTexture(GL_TEXTURE_2D, maps[i]);
                uploadMap(WaveRenderer.read(assets, "gaia/" + names[i] + ".ktx"));
            }
            program.use();
            program.i("uSurface", 0);
            program.i("uClouds", 1);
            program.i("uCities", 2);
            program.i("uWater", 3);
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

    void draw(GaiaFlight flight, float timeSeconds, float skyGain, float earthGain, WaveRenderer.Target destination) {
        GaiaFlight.Shot shot = flight.shot();
        flight.pose(pose);
        destination.bind();
        glDisable(GL_BLEND);
        glDisable(GL_CULL_FACE);
        glDisable(GL_DEPTH_TEST);
        glBindVertexArray(0);
        program.use();
        float aspect = (float) destination.width / destination.height;
        float referenceField = (float) Math.tan(Math.toRadians(pose[10]) * .5);
        float field = referenceField * Math.max(1, .70f / aspect);
        float horizontal = field * aspect;
        program.f3("uProjection", horizontal, field, aspect < 1 ? referenceField * 16 / 9 : horizontal);
        program.f("uDistance", pose[9]);
        program.f3("uEyeDirection", pose[0], pose[1], pose[2]);
        program.f3("uForward", pose[3], pose[4], pose[5]);
        program.f3("uCameraUp", pose[6], pose[7], pose[8]);
        program.f2("uSunAngles", (float) Math.toRadians(shot.sunYaw()), (float) Math.toRadians(shot.sunPitch()));
        program.i("uFollowSun", shot.followSun() ? 1 : 0);
        program.f("uCloudShift", (timeSeconds % 9600f) / 9600f);
        program.f2("uGain", skyGain, earthGain);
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
