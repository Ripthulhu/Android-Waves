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
    private final float[] aperture = new float[3];
    private WaveRenderer.Program program;

    private final int maxSize;
    private final CompletableFuture<GaiaMaps> textures;
    private final float anisotropy;
    private int nextMap;
    private int levelIndex, row;

    GaiaRenderer(WaveRenderer renderer, AssetManager assets, WaveRenderer.Output output) throws Exception {
        int[] limit = new int[1];
        glGetIntegerv(GL_MAX_TEXTURE_SIZE, limit, 0);
        maxSize = limit[0];
        textures = GaiaMaps.request(assets, maxSize);
        program = renderer.gaiaProgram();
        setOutput(output);
        program.i("uSurface", 0);
        program.i("uClouds", 1);
        program.i("uCities", 2);
        program.i("uWater", 3);
        float[] maximum = {1f};
        String extensions = glGetString(GL_EXTENSIONS);
        if (extensions != null && extensions.contains("GL_EXT_texture_filter_anisotropic"))
            glGetFloatv(GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT, maximum, 0);
        anisotropy = Math.min(4f, maximum[0]);
    }

    boolean ready() { return nextMap == maps.length; }

    // Gaia can warm in SDR before the wallpaper swaps to an HDR surface on the same context.
    void setOutput(WaveRenderer.Output output) {
        program.use();
        program.i("uHdr", output == WaveRenderer.Output.HDR10 ? 1 : 0);
    }

    void prepare(boolean inheritedFrame) { prepare(inheritedFrame, 0, 0); }

    void prepare(boolean inheritedFrame, long uploadBudgetNs, int stripBytes) {
        if (ready()) return;
        GaiaMaps available = inheritedFrame ? textures.join() : textures.getNow(null);
        if (available == null) return;
        if (maps[0] == 0) glGenTextures(maps.length, maps, 0);
        long deadline = uploadBudgetNs > 0 ? System.nanoTime() + uploadBudgetNs : 0;
        do { uploadNext(available.maps[nextMap], deadline, stripBytes); } while (inheritedFrame && !ready());
    }

    private void uploadNext(GaiaMaps.Map map, long deadline, int stripBytes) {
        glBindTexture(GL_TEXTURE_2D, maps[nextMap]);
        // A shared cache may also contain levels from a larger context.
        int first = 0;
        while ((Math.max(map.width(), map.height()) >> first) > maxSize) first++;
        if (levelIndex == 0 && row == 0) {
            levelIndex = first;
            // Allocate once. Android's compressed upload binding expects a data
            // buffer even for the first strip of a partially populated image.
            glTexStorage2D(GL_TEXTURE_2D, map.levels().length - first, GL_COMPRESSED_RGB8_ETC2,
                    Math.max(1, map.width() >> first), Math.max(1, map.height() >> first));
        }
        while (levelIndex < map.levels().length) {
            int width = Math.max(1, map.width() >> levelIndex);
            int height = Math.max(1, map.height() >> levelIndex);
            ByteBuffer level = map.levels()[levelIndex];
            int gpuLevel = levelIndex - first;
            int rows = height - row;
            if ((deadline != 0 && level.remaining() > stripBytes) || row > 0) {
                // Submit whole rows of ETC2 blocks without dropping mip levels.
                int stride = ((width + 3) / 4) * 8;
                if (deadline != 0) rows = Math.min(rows, 4 * Math.max(1, stripBytes / stride));
                int bytes = stride * ((rows + 3) / 4);
                level = level.duplicate();
                level.position(row / 4 * stride);
                level.limit(level.position() + bytes);
            }
            glCompressedTexSubImage2D(GL_TEXTURE_2D, gpuLevel, 0, row, width, rows,
                    GL_COMPRESSED_RGB8_ETC2, level.remaining(), level);
            row += rows;
            if (row == height) { levelIndex++; row = 0; }
            if (deadline != 0 && System.nanoTime() >= deadline) return;
        }
        levelIndex = 0;
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        if (anisotropy > 1f) glTexParameterf(GL_TEXTURE_2D, GL_TEXTURE_MAX_ANISOTROPY_EXT, anisotropy);
        int error = glGetError();
        if (error != GL_NO_ERROR) throw new IllegalStateException("Earth texture upload failed: " + error);
        nextMap++;
    }

    private static float glintRamp(float value) {
        float t = Math.max(0f, Math.min(1f, value));
        return t * t * (3f - 2f * t);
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
        sun.update(System.currentTimeMillis());
        configureCamera(program, shot, destination);
        GaiaPaths.Light light = GaiaPaths.LIGHTS[flight.shotIndex()];
        // With Earth hidden AddonGlare returns the scene directly, so draw only the sky.
        if (earthGain <= 0f) configureStarLight(program, flight.shotIndex());
        float sea = light.seaGlint();
        float power = light.seaPower();
        float glintWhite = 0f;
        if (flight.shotIndex() == 20) {
            // In 6b the reflection narrows before it brightens. Delaying the peak
            // keeps cloud detail through the middle of the flyover.
            float progress = flight.shotProgress();
            glintWhite = glintRamp((progress - .33f) / .40f);
            sea *= 1f + .60f * glintRamp((progress - .45f) / .24f);
            power += 11f * glintWhite + 15f * glintRamp((progress - .72f) / .23f);
        }
        glUniform4f(program.location("uEarthLighting"), light.ground(), light.air(), sea, light.landGlint());
        program.f2("uGlintPower", power, light.landPower());
        program.f("uGlintWhite", glintWhite);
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

    private static void configureStarLight(WaveRenderer.Program target, int shotIndex) {
        GaiaPaths.Stars stars = GaiaPaths.STARS[shotIndex];
        target.f3("uStarLight", stars.brightness(), stars.power(), stars.whiteness());
        // The two pans in group 8 show a cluster of bright stars. Keep 8b's fixed sky unchanged.
        target.f("uStarHighlights", switch (shotIndex) {
            case 24 -> 1.2f; // 8
            case 25 -> 1.7f; // 8a
            default -> 0f;
        });
    }

    void configureStars(WaveRenderer.Program compose, GaiaFlight flight, float skyGain, WaveRenderer.Target destination) {
        compose.use();
        configureCamera(compose, flight.shot(), destination);
        configureStarLight(compose, flight.shotIndex());
        compose.f("uStarGain", skyGain);
        compose.f("uCloudBlend", GaiaPaths.LIGHTS[flight.shotIndex()].cloudBlend());
        compose.i("uDistantCrescent", flight.shotIndex() == 26 ? 1 : 0); // 8b
        // Units 0–7 are rebound for the eight glare levels before composition.
        compose.i("uClouds", 8);
        glActiveTexture(GL_TEXTURE0 + 8);
        glBindTexture(GL_TEXTURE_2D, maps[1]);
    }

    private void configureCamera(WaveRenderer.Program cameraProgram, GaiaFlight.Shot shot, WaveRenderer.Target destination) {
        GaiaFlight.projection(pose[10], (float) destination.width / destination.height, aperture);
        cameraProgram.f2("uSubsolar", sun.longitude, sun.latitude);
        cameraProgram.f3("uProjection", aperture[0], aperture[1], aperture[2]);
        cameraProgram.f("uDistance", pose[9]);
        cameraProgram.f3("uEyeDirection", pose[0], pose[1], pose[2]);
        cameraProgram.f3("uForward", pose[3], pose[4], pose[5]);
        cameraProgram.f3("uCameraUp", pose[6], pose[7], pose[8]);
        cameraProgram.f2("uSunAngles", (float) Math.toRadians(shot.sunYaw()), (float) Math.toRadians(shot.sunPitch()));
        cameraProgram.i("uFollowSun", shot.followSun() ? 1 : 0);
    }

    // Keep the linked program and file-backed levels. A cancelled strip upload must restart at mip zero.
    void discardMaps() {
        if (maps[0] == 0) return;
        glDeleteTextures(maps.length, maps, 0);
        java.util.Arrays.fill(maps, 0);
        nextMap = levelIndex = row = 0;
    }

    void release() {
        discardMaps();
        program = null;
    }
}
