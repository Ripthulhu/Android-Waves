// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetManager;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;

import static android.opengl.GLES11Ext.GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT;
import static android.opengl.GLES11Ext.GL_TEXTURE_MAX_ANISOTROPY_EXT;
import static android.opengl.GLES30.*;

/** Earth visual player. Time is shared by the wallpaper and screensaver. */
final class GaiaRenderer {
    private final int[] maps = new int[4];
    private final GaiaSun sun = new GaiaSun();
    private final float[] pose = new float[11];
    private WaveRenderer.Program program;

    private final int maxSize;
    private final CompletableFuture<GaiaMaps> textures;
    private final float anisotropy;
    private int nextMap;

    GaiaRenderer(WaveRenderer renderer, AssetManager assets) throws Exception {
        int[] limit = new int[1];
        glGetIntegerv(GL_MAX_TEXTURE_SIZE, limit, 0);
        maxSize = limit[0];
        textures = GaiaMaps.request(assets, maxSize);
        program = renderer.gaiaProgram();
        program.use();
        program.i("uSurface", 0);
        program.i("uClouds", 1);
        program.i("uCities", 2);
        program.i("uWater", 3);
        float[] maximum = {1f};
        String extensions = glGetString(GL_EXTENSIONS);
        if (extensions != null && extensions.contains("GL_EXT_texture_filter_anisotropic"))
            glGetFloatv(GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT, maximum, 0);
        anisotropy = Math.min(4f, maximum[0]);
        glGenTextures(maps.length, maps, 0);
    }

    boolean ready() { return nextMap == maps.length; }

    void prepare(boolean inheritedFrame) {
        if (ready()) return;
        GaiaMaps available = inheritedFrame ? textures.join() : textures.getNow(null);
        if (available == null) return;
        do { uploadNext(available.maps[nextMap]); } while (inheritedFrame && !ready());
    }

    private void uploadNext(GaiaMaps.Map map) {
        glBindTexture(GL_TEXTURE_2D, maps[nextMap]);
        int width = map.width(), height = map.height(), gpuLevel = 0;
        for (ByteBuffer level : map.levels()) {
            if (width <= maxSize && height <= maxSize) {
                glCompressedTexImage2D(GL_TEXTURE_2D, gpuLevel++, GL_COMPRESSED_RGB8_ETC2,
                        width, height, 0, level.remaining(), level);
            }
            width = Math.max(1, width / 2);
            height = Math.max(1, height / 2);
        }
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        if (anisotropy > 1f) glTexParameterf(GL_TEXTURE_2D, GL_TEXTURE_MAX_ANISOTROPY_EXT, anisotropy);
        int error = glGetError();
        if (error != GL_NO_ERROR) throw new IllegalStateException("Earth texture upload failed: " + error);
        nextMap++;
    }

    void draw(GaiaFlight flight, float skyGain, float earthGain, WaveRenderer.Target destination) {
        GaiaFlight.Shot shot = flight.shot();
        flight.pose(pose);
        destination.bind();
        glDisable(GL_BLEND);
        glDisable(GL_CULL_FACE);
        glDisable(GL_DEPTH_TEST);
        glBindVertexArray(0);
        program.use();
        configureCamera(program, shot, destination);
        if (sun.update(System.currentTimeMillis())) program.f2("uSubsolar", sun.longitude, sun.latitude);
        GaiaPaths.Light light = GaiaPaths.LIGHTS[flight.shotIndex()];
        GaiaPaths.Stars stars = GaiaPaths.STARS[flight.shotIndex()];
        program.f3("uStarLight", stars.brightness(), stars.power(), stars.whiteness());
        glUniform4f(program.location("uEarthLighting"), light.ground(), light.air(), light.seaGlint(), light.landGlint());
        program.f2("uGlintPower", light.seaPower(), light.landPower());
        program.f2("uCloudLighting", light.cloudBrightness(), light.cloudBlend());
        program.f2("uEarthTone", flight.exposure(), light.whiteLevel());
        program.f2("uGain", skyGain, earthGain);
        program.i("uFixedPoint", destination.format == GL_RGBA8 ? 1 : 0);
        for (int i = 0; i < maps.length; i++) {
            glActiveTexture(GL_TEXTURE0 + i);
            glBindTexture(GL_TEXTURE_2D, maps[i]);
        }
        glDrawArrays(GL_TRIANGLES, 0, 3);
    }

    void configureCamera(WaveRenderer.Program cameraProgram, GaiaFlight.Shot shot, WaveRenderer.Target destination) {
        float aspect = (float) destination.width / destination.height;
        float referenceField = (float) Math.tan(Math.toRadians(pose[10]) * .5);
        float field = referenceField * Math.max(1, .70f / aspect);
        float horizontal = field * aspect;
        cameraProgram.f3("uProjection", horizontal, field, aspect < 1 ? referenceField * 16 / 9 : horizontal);
        cameraProgram.f("uDistance", pose[9]);
        cameraProgram.f3("uEyeDirection", pose[0], pose[1], pose[2]);
        cameraProgram.f3("uForward", pose[3], pose[4], pose[5]);
        cameraProgram.f3("uCameraUp", pose[6], pose[7], pose[8]);
        cameraProgram.f2("uSunAngles", (float) Math.toRadians(shot.sunYaw()), (float) Math.toRadians(shot.sunPitch()));
        cameraProgram.i("uFollowSun", shot.followSun() ? 1 : 0);
    }

    void release() {
        glDeleteTextures(maps.length, maps, 0);
        java.util.Arrays.fill(maps, 0);
        program = null;
    }
}
