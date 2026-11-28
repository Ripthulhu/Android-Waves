// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetManager;
import android.util.Log;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.nio.charset.StandardCharsets;
import static android.opengl.GLES11Ext.GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT;
import static android.opengl.GLES11Ext.GL_TEXTURE_MAX_ANISOTROPY_EXT;
import static android.opengl.GLES30.*;

/** GL resources belong to one surface. The terrain can be shared with its screensaver. */
final class CanyonRenderer {
    private static final int SIZE = CanyonTerrain.SIZE;
    private static final int SMOOTH_WIDTH = 2 * SIZE - 1;
    private static final int SMOOTH_STRIP_INDICES = 2 * SMOOTH_WIDTH + 2;
    private static final int MASK_WIDTH = 512;
    private final CanyonTerrain terrain;
    private final int colourFormat;
    private final int opaqueFormat;
    private final CanyonCamera camera = new CanyonCamera();
    private final CanyonFeedback feedback = new CanyonFeedback();
    private final CanyonPalette palette;
    private final WaveRenderer.Program program, finish, downsample, focusFilter, coneFilter;
    private WaveRenderer.Target image;
    private WaveRenderer.Target focusRow, focusMask;
    private final WaveRenderer.Target[] cones = new WaveRenderer.Target[4];
    private final WaveRenderer.Target[] history = new WaveRenderer.Target[2];
    private final int[] depth = new int[1];
    private final int[] mipFramebuffers = new int[4];
    private static final int[] DEPTH_ATTACHMENT = {GL_DEPTH_ATTACHMENT};
    private int latest = -1;
    private long lastDrawNs;
    private final float[][] presets;
    private final FloatBuffer transfer = ByteBuffer.allocateDirect(SIZE * SIZE * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
    private final int[] textures = new int[2], vao = new int[1];
    private final int[] smoothIndices = new int[1];
    private int group = CanyonPresets.VOYAGE, index;
    private long uploaded = -SIZE;
    private long uploadedHistoryRevision;
    private float[] appliedPreset;
    private int appliedWidth, appliedHeight;
    private int joinedRows;
    private boolean smoothTerrain;
    private int focusSamples;
    private int allocatedMip;

    CanyonRenderer(WaveRenderer renderer, AssetManager assets, CanyonTerrain terrain, int colourFormat, boolean hdr) {
        this.terrain = terrain;
        this.colourFormat = colourFormat;
        opaqueFormat = colourFormat == GL_RGBA8 ? GL_RGB10_A2 : colourFormat;
        try {
            String data = new String(WaveRenderer.read(assets, "canyon-presets.csv"), StandardCharsets.UTF_8);
            String[] lines = data.trim().split("\n");
            int columns = lines[0].split(",").length;
            presets = new float[lines.length - 1][columns - 1];
            for (int n = 0; n < presets.length; n++) {
                String[] values = lines[n + 1].split(",");
                if (values.length != columns) throw new IllegalStateException("Incomplete Canyon preset " + n);
                for (int i = 0; i < columns - 1; i++) presets[n][i] = Float.parseFloat(values[i + 1]);
            }
            program = renderer.program(assets, "canyonTerrain.vert", "canyonTerrain.frag");
            finish = renderer.program(assets, "fullscreenVertex.vert", "canyonFinish.frag");
            downsample = renderer.program(assets, "fullscreenVertex.vert", "canyonDownsample.frag");
            focusFilter = renderer.program(assets, "fullscreenVertex.vert", "canyonFocus.frag");
            coneFilter = renderer.program(assets, "fullscreenVertex.vert", "canyonCone.frag");
        } catch (Exception e) {
            throw new IllegalStateException("Could not load Canyon", e);
        }
        glGenTextures(2, textures, 0);
        palette = new CanyonPalette();
        glBindTexture(GL_TEXTURE_2D, textures[0]);
        glTexStorage2D(GL_TEXTURE_2D, 1, GL_R32F, SIZE, SIZE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        createSurfaceDetail();
        glGenVertexArrays(1, vao, 0);
        glGenRenderbuffers(1, depth, 0);
        finish.use();
        finish.i("terrainImage", 0);
        finish.i("previousFrame", 1);
        finish.i("focusMask", 2);
        finish.i("cone0", 3);
        finish.i("cone1", 4);
        finish.i("cone2", 5);
        finish.i("cone3", 6);
        finish.f("uWideGamut", 1f);
        program.use();
        program.i("heights", 0);
        program.i("surfaceDetail", 1);
        program.i("surfacePalette", 2);
        setHdr(hdr);
    }

    void setHdr(boolean hdr) {
        latest = -1;
        finish.use();
        finish.i("uSdr", hdr ? 0 : 1);
    }

    private void createSurfaceDetail() {
        int size = 128;
        glBindTexture(GL_TEXTURE_2D, textures[1]);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RG8, size, size, 0, GL_RG, GL_UNSIGNED_BYTE, surfaceNormals(size));
        // Mipmaps keep the fine grain stable as terrain recedes towards the horizon.
        glGenerateMipmap(GL_TEXTURE_2D);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        String extensions = glGetString(GL_EXTENSIONS);
        if (extensions != null && extensions.contains("GL_EXT_texture_filter_anisotropic")) {
            // Grazing views stretch the detail texture along the ground.
            float[] maximum = new float[1];
            glGetFloatv(GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT, maximum, 0);
            glTexParameterf(GL_TEXTURE_2D, GL_TEXTURE_MAX_ANISOTROPY_EXT, Math.min(4f, maximum[0]));
        }
    }

    private static ByteBuffer surfaceNormals(int size) {
        float[] height = new float[size * size];
        float[] amplitude = {1f, .56f, .19f, .05f};
        int seed = 7;
        for (int band = 0; band < amplitude.length; band++) {
            int cells = 8 << band, step = size / cells;
            float[] knots = new float[cells * cells];
            for (int i = 0; i < knots.length; i++) {
                seed = seed * 1664525 + 1013904223;
                knots[i] = (seed >>> 8) / 16777216f - .5f;
            }
            for (int y = 0; y < size; y++) {
                int row = y / step * cells, nextRow = (row + cells) % knots.length;
                float v = (y % step) / (float) step;
                v = v * v * (3 - 2 * v);
                for (int x = 0; x < size; x++) {
                    int column = x / step, nextColumn = (column + 1) % cells;
                    float u = (x % step) / (float) step;
                    u = u * u * (3 - 2 * u);
                    float top = knots[row + column] * (1 - u) + knots[row + nextColumn] * u;
                    float bottom = knots[nextRow + column] * (1 - u) + knots[nextRow + nextColumn] * u;
                    height[y * size + x] += amplitude[band] * (top * (1 - v) + bottom * v);
                }
            }
        }
        ByteBuffer normals = ByteBuffer.allocateDirect(size * size * 2);
        int wrap = size - 1;
        // Both slopes come from the same periodic height field. The gain keeps the old contrast.
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                float dx = height[y * size + ((x - 1) & wrap)] - height[y * size + ((x + 1) & wrap)];
                float dy = height[((y - 1) & wrap) * size + x] - height[((y + 1) & wrap) * size + x];
                normals.put((byte) Math.round(127.5f + 116.55f * dx));
                normals.put((byte) Math.round(127.5f + 116.55f * dy));
            }
        }
        normals.flip();
        return normals;
    }

    void setPreset(int newGroup, int newIndex) {
        if (newGroup < 0 || newGroup >= CanyonPresets.GROUP_NAMES.length) return;
        if (newGroup != group || newIndex != index) latest = -1;
        group = newGroup;
        index = Math.max(0, Math.min(CanyonPresets.count(group) - 1, newIndex));
    }

    void setQuality(boolean smoothTerrain, int focusSamples) {
        if (this.smoothTerrain == smoothTerrain && this.focusSamples == focusSamples) return;
        if (smoothTerrain && smoothIndices[0] == 0) createSmoothIndices();
        this.smoothTerrain = smoothTerrain;
        if (this.focusSamples != focusSamples) releaseFocusTargets();
        this.focusSamples = focusSamples;
        program.use();
        program.i("smoothTerrain", smoothTerrain ? 1 : 0);
        finish.use();
        finish.i("focusSamples", focusSamples);
        latest = -1;
    }

    private void createSmoothIndices() {
        int count = (SMOOTH_WIDTH - 1) * SMOOTH_STRIP_INDICES;
        ShortBuffer indices = ByteBuffer.allocateDirect(count * Short.BYTES)
                .order(ByteOrder.nativeOrder()).asShortBuffer();
        for (int z = 0; z < SMOOTH_WIDTH - 1; z++) {
            int row = z * SMOOTH_WIDTH;
            indices.put((short) row);
            for (int x = 0; x < SMOOTH_WIDTH; x++) {
                indices.put((short) (row + x));
                indices.put((short) (row + SMOOTH_WIDTH + x));
            }
            indices.put((short) (row + 2 * SMOOTH_WIDTH - 1));
        }
        indices.flip();
        glGenBuffers(1, smoothIndices, 0);
        glBindVertexArray(vao[0]);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, smoothIndices[0]);
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, count * Short.BYTES, indices, GL_STATIC_DRAW);
        glBindVertexArray(0);
    }

    void resize(int w, int h) {
        if (image != null && image.width == w && image.height == h) return;
        releaseTargets();
        int levels = Math.min(mipFramebuffers.length + 1, 32 - Integer.numberOfLeadingZeros(Math.max(w, h)));
        image = new WaveRenderer.Target(w, h, colourFormat, levels);
        allocatedMip = levels - 1;
        glGenFramebuffers(allocatedMip, mipFramebuffers, 0);
        for (int level = 1; level <= allocatedMip; level++) {
            glBindFramebuffer(GL_FRAMEBUFFER, mipFramebuffers[level - 1]);
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, image.texture, level);
        }
        image.bind();
        glBindRenderbuffer(GL_RENDERBUFFER, depth[0]);
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, w, h);
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depth[0]);
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("Canyon depth target is incomplete");
        }
        Log.d("XMBWallpaper", "Canyon render size " + w + "x" + h);
    }

    private void prepareHistory() {
        if (history[0] != null) return;
        for (int i = 0; i < history.length; i++) {
            history[i] = new WaveRenderer.Target(image.width, image.height, opaqueFormat);
            glBindTexture(GL_TEXTURE_2D, history[i].texture);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_MIRRORED_REPEAT);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_MIRRORED_REPEAT);
        }
    }

    int draw(long frame, float dt, int width, int height, float backgroundGain, float terrainGain, float[] spectrum,
             float tiltX, float tiltY, WaveRenderer.Target destination) {
        CanyonFlight flight = terrain.flight;
        float[] p = flight.sample(presets, group, index, dt);
        terrain.advance(dt, p[6], p[42], p[41], spectrum);
        long now = System.nanoTime();
        if (now - lastDrawNs > 250_000_000L) latest = -1;
        lastDrawNs = now;
        // A second surface can see a newly advanced shared scene with zero local delta.
        boolean changed = feedback.updateView(frame, backgroundGain, terrainGain, tiltX, tiltY);
        if (!changed && latest >= 0 && p[34] > 0 && dt == 0 && width == appliedWidth && height == appliedHeight)
            return history[latest].texture;
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, textures[0]);
        uploadRows();
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, textures[1]);
        glActiveTexture(GL_TEXTURE0);
        glBindVertexArray(vao[0]);
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_CULL_FACE);
        glDisable(GL_BLEND);
        glDisable(GL_SCISSOR_TEST);
        image.bind();
        float skyRed = p[15] * p[45] * backgroundGain;
        float skyGreen = p[16] * p[45] * backgroundGain;
        float skyBlue = p[17] * p[45] * backgroundGain;
        glClearColor(skyRed, skyGreen, skyBlue, p[33]);
        glDepthMask(true);
        glClearDepthf(1f);
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
        program.use();
        if (flight.moving() || p != appliedPreset || width != appliedWidth || height != appliedHeight) {
            applyPreset(p, width, height);
        }
        palette.bind(p);
        glActiveTexture(GL_TEXTURE0);
        camera.place(p, (float) width / height, tiltX, tiltY);
        glUniform3fv(program.location("eye"), 1, camera.eye, 0);
        glUniform3fv(program.location("right"), 1, camera.right, 0);
        glUniform3fv(program.location("up"), 1, camera.up, 0);
        glUniform3fv(program.location("forward"), 1, camera.forward, 0);
        program.i("newest", (int) terrain.committed);
        program.f("progress", terrain.fraction);
        program.f("detailTravel", (float) terrain.detailPhase);
        program.f3("fogColour", skyRed, skyGreen, skyBlue);
        program.f("terrainGain", terrainGain);
        glEnable(GL_DEPTH_TEST);
        glDepthFunc(GL_LESS);
        if (joinedRows > 0) {
            program.i("separateRows", 0);
            if (smoothTerrain) {
                glDrawElements(GL_TRIANGLE_STRIP, 2 * joinedRows * SMOOTH_STRIP_INDICES, GL_UNSIGNED_SHORT, 0);
            } else {
                glDrawArrays(GL_TRIANGLE_STRIP, 0, joinedRows * (2 * SIZE + 2));
            }
        }
        // The last cell extends past the moving cut in all phases of the row ring.
        program.i("separateRows", 1);
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, (SIZE - joinedRows) * (SIZE - 1));
        glDisable(GL_DEPTH_TEST);
        glInvalidateFramebuffer(GL_FRAMEBUFFER, 1, DEPTH_ATTACHMENT, 0);
        int texture = finishFrame(p, dt, destination, skyRed, skyGreen, skyBlue);
        glBindVertexArray(0);
        return texture;
    }

    private int finishFrame(float[] p, float dt, WaveRenderer.Target destination,
                            float skyRed, float skyGreen, float skyBlue) {
        boolean trails = p[34] > 0;
        if (trails) prepareHistory();
        else discardHistory();
        if (!trails && focusSamples == 1) {
            return image.texture;
        }
        int next = latest == 0 ? 1 : 0;
        WaveRenderer.Target output = trails ? history[next] : destination;
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, trails ? history[1 - next].texture : image.texture);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, image.texture);
        if (focusSamples != 1) {
            int coneWidth = focusSamples == 12 ? 512 : 384;
            int maskMip = seedMip(MASK_WIDTH), coneMip = seedMip(coneWidth);
            generateFocusMips(coneMip);
            filterFocus(maskMip, skyRed, skyGreen, skyBlue, trails);
            filterColour(coneWidth, coneMip);
        }
        glActiveTexture(GL_TEXTURE2);
        glBindTexture(GL_TEXTURE_2D, focusMask == null ? image.texture : focusMask.texture);
        for (int i = 0; i < cones.length; i++) {
            glActiveTexture(GL_TEXTURE3 + i);
            glBindTexture(GL_TEXTURE_2D, cones[i] == null ? image.texture : cones[i].texture);
        }
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, image.texture);
        if (output == null) {
            glBindFramebuffer(GL_FRAMEBUFFER, 0);
            glViewport(0, 0, appliedWidth, appliedHeight);
        } else output.bind();
        finish.use();
        finish.i("toDisplay", output == null ? 1 : 0);
        boolean nativeResolution = output == null ? appliedWidth == image.width && appliedHeight == image.height
                : output.width == image.width && output.height == image.height;
        finish.i("nativeResolution", nativeResolution ? 1 : 0);
        float frames = Math.min(.1f, dt) * 60;
        float retention = trails && latest >= 0 && frames > 0 ? (float) Math.pow(p[34], frames) : 0;
        finish.f("retention", retention);
        if (trails) finish.f3("skyColour", skyRed, skyGreen, skyBlue);
        if (retention > 0) {
            feedback.advance(p[35], p[36], p[37], frames);
            glUniformMatrix2fv(finish.location("feedbackTransform"), 1, false, feedback.matrix, 0);
        } else feedback.reset();
        glDrawArrays(GL_TRIANGLES, 0, 3);
        latest = trails ? next : -1;
        return output == null ? 0 : output.texture;
    }

    private int seedMip(int longEdge) {
        int ratio = Math.max(image.width, image.height) / longEdge;
        return Math.min(allocatedMip, 31 - Integer.numberOfLeadingZeros(Math.max(1, ratio)));
    }

    private void generateFocusMips(int last) {
        if (last > 0) {
            downsample.use();
            for (int level = 1; level <= last; level++) {
                // The immutable target mip is outside the range the shader may read.
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_BASE_LEVEL, level - 1);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, level - 1);
                glBindFramebuffer(GL_FRAMEBUFFER, mipFramebuffers[level - 1]);
                glViewport(0, 0, Math.max(1, image.width >> level), Math.max(1, image.height >> level));
                glDrawArrays(GL_TRIANGLES, 0, 3);
            }
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_BASE_LEVEL, 0);
        }
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, last);
    }

    private void filterFocus(int mip, float skyRed, float skyGreen, float skyBlue, boolean trails) {
        if (focusMask == null) {
            float scale = Math.min(1f, (float) MASK_WIDTH / Math.max(image.width, image.height));
            int w = Math.max(1, Math.round(image.width * scale));
            int h = Math.max(1, Math.round(image.height * scale));
            focusRow = new WaveRenderer.Target(w, h, GL_RG8);
            focusMask = new WaveRenderer.Target(w, h, GL_RG8);
        }
        focusFilter.use();
        focusRow.bind();
        glBindTexture(GL_TEXTURE_2D, image.texture);
        focusFilter.i("sourceLevel", mip);
        focusFilter.i("focusOnly", trails ? 0 : 1);
        focusFilter.f3("skyColour", skyRed, skyGreen, skyBlue);
        focusFilter.f2("direction", 1f / focusRow.width, 0);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        focusMask.bind();
        glBindTexture(GL_TEXTURE_2D, focusRow.texture);
        focusFilter.i("sourceLevel", -1);
        focusFilter.f2("direction", 0, 1f / focusRow.height);
        glDrawArrays(GL_TRIANGLES, 0, 3);
    }

    private void filterColour(int longEdge, int mip) {
        int sourceEdge = Math.max(image.width, image.height);
        if (cones[0] == null) {
            float scale = Math.min(1f, (float) longEdge / sourceEdge);
            int w = Math.max(1, Math.round(image.width * scale));
            int h = Math.max(1, Math.round(image.height * scale));
            for (int i = 0; i < cones.length; i++) {
                cones[i] = new WaveRenderer.Target(w, h, opaqueFormat);
            }
        }
        coneFilter.use();
        // Measure the blur against the vertical field of view so wide screens
        // do not lose extra ridge detail.
        float lensHeight = Math.min(image.height, Math.max(144f, image.height * 256f / sourceEdge));
        float texelY = .70f / lensHeight;
        coneFilter.f2("stockTexel", texelY * image.height / image.width, texelY);
        for (int i = 0; i < cones.length; i++) {
            cones[i].bind();
            glBindTexture(GL_TEXTURE_2D, i == 0 ? image.texture : cones[i - 1].texture);
            coneFilter.f("sourceLevel", i == 0 ? mip : 0);
            coneFilter.f("stepSize", .5f * (1 << i));
            coneFilter.i("fineSeed", i == 0 && focusSamples == 12 ? 1 : 0);
            glDrawArrays(GL_TRIANGLES, 0, 3);
        }
    }

    private void applyPreset(float[] p, int width, int height) {
        appliedPreset = p;
        appliedWidth = width;
        appliedHeight = height;
        program.f2("lens", (float) width / height, (float) (1 / Math.tan(Math.toRadians(p[7] * .5))));
        glUniform2fv(program.location("fogDepth"), 1, p, 13);
        program.f2("terrainScale", .3f * p[18], p[19]);
        glUniform4fv(program.location("valley"), 1, p, 20);
        glUniform3fv(program.location("lineColour"), 1, p, 24);
        glUniform3fv(program.location("lineShape"), 1, p, 27);
        program.f("bump", p[30]);
        program.f2("detailScale", p[41], p[39]);
        program.f2("rowEffect", p[40], p[44]);
        joinedRows = Math.max(0, Math.min(SIZE - 1, (int) Math.floor(p[44])));
        program.i("joinedRows", joinedRows);
        program.f("fadeColour", p[45]);
        program.f("slide", .25f * p[43]);
        glUniform2fv(program.location("focus"), 1, p, 31);
        finish.use();
        finish.f("softness", p[38]);
        finish.f("presetMinScale", Math.min(p[35], p[36]));
        finish.f("skyReflection", .75f * p[34]);
        float turnCos = (float) Math.cos(p[37]), turnSin = (float) Math.sin(p[37]);
        glUniform4f(finish.location("skyTransform"), turnCos * p[35], turnSin * p[35], -turnSin * p[36], turnCos * p[36]);
        program.use();
    }

    private void uploadRows() {
        long total = terrain.committed;
        boolean historyChanged = uploadedHistoryRevision != terrain.historyRevision;
        if (total == uploaded && !historyChanged) return;
        if (historyChanged || total - uploaded >= SIZE || total < uploaded) {
            transfer.clear();
            transfer.put(terrain.rows).flip();
            glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, SIZE, SIZE, GL_RED, GL_FLOAT, transfer);
        } else {
            for (long i = uploaded + 1; i <= total; i++) {
                int row = (int) i & 127;
                transfer.clear();
                transfer.put(terrain.rows, row * SIZE, SIZE).flip();
                glTexSubImage2D(GL_TEXTURE_2D, 0, 0, row, SIZE, 1, GL_RED, GL_FLOAT, transfer);
            }
        }
        uploaded = total;
        uploadedHistoryRevision = terrain.historyRevision;
    }

    private void releaseTargets() {
        glDeleteFramebuffers(mipFramebuffers.length, mipFramebuffers, 0);
        java.util.Arrays.fill(mipFramebuffers, 0);
        WaveRenderer.dispose(image);
        image = null;
        releaseFocusTargets();
        discardHistory();
    }

    void discardHistory() {
        if (history[0] == null) return;
        for (int i = 0; i < history.length; i++) {
            WaveRenderer.dispose(history[i]);
            history[i] = null;
        }
        latest = -1;
    }

    private void releaseFocusTargets() {
        WaveRenderer.dispose(focusRow);
        WaveRenderer.dispose(focusMask);
        focusRow = focusMask = null;
        for (int i = 0; i < cones.length; i++) {
            WaveRenderer.dispose(cones[i]);
            cones[i] = null;
        }
    }

    void release() {
        palette.release();
        releaseTargets();
        glDeleteBuffers(1, smoothIndices, 0);
        glDeleteRenderbuffers(1, depth, 0);
        glDeleteTextures(2, textures, 0);
        glDeleteVertexArrays(1, vao, 0);
    }
}
