// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetManager;
import android.util.Log;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.nio.charset.StandardCharsets;
import static android.opengl.GLES30.*;

/** GL resources belong to one surface. The terrain can be shared with its screensaver. */
final class CanyonRenderer {
    private static final int SIZE = CanyonTerrain.SIZE;
    private static final int SMOOTH_WIDTH = 2 * SIZE - 1;
    private static final int SMOOTH_STRIP_INDICES = 2 * SMOOTH_WIDTH + 2;
    private final CanyonTerrain terrain;
    private final int colourFormat;
    private final CanyonCamera camera = new CanyonCamera();
    private final CanyonPalette palette;
    private final WaveRenderer.Program program, finish, downsample;
    private WaveRenderer.Target image;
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
    private int group = 6, index;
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
        program.use();
        program.i("heights", 0);
        program.i("surfaceDetail", 1);
        program.i("surfacePalette", 2);
        setHdr(hdr);
    }

    void setHdr(boolean hdr) {
        finish.use();
        finish.i("uSdr", hdr ? 0 : 1);
        program.use();
        program.i("sdrTerrain", hdr ? 0 : 1);
    }

    private void createSurfaceDetail() {
        // A small, tileable two-channel normal texture. Mipmaps keep the distant
        // floor from shimmering as hundreds of terrain cells converge on the horizon.
        int size = 64;
        ByteBuffer normals = ByteBuffer.allocateDirect(size * size * 2);
        int random = 7;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                double u = 2 * Math.PI * x / size, v = 2 * Math.PI * y / size;
                random = random * 1664525 + 1013904223;
                double fine = ((random >>> 24) - 128) * .04;
                normals.put((byte) (128 + 10 * Math.cos(4*u+v) + 8 * Math.cos(7*u-2*v) + fine));
                normals.put((byte) (128 + 11 * Math.sin(u-4*v) + 8 * Math.sin(4*u+5*v) - fine));
            }
        }
        normals.flip();
        glBindTexture(GL_TEXTURE_2D, textures[1]);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RG8, size, size, 0, GL_RG, GL_UNSIGNED_BYTE, normals);
        glGenerateMipmap(GL_TEXTURE_2D);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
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
        float scale = Math.min(w, h) / 720f;
        finish.use();
        finish.f3("focusScale", scale / w, scale / h, scale);
        image.bind();
        glBindRenderbuffer(GL_RENDERBUFFER, depth[0]);
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, w, h);
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depth[0]);
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("Canyon depth target is incomplete");
        }
        int historyFormat = colourFormat == GL_RGBA8 ? GL_RGB10_A2 : colourFormat;
        for (int i = 0; i < history.length; i++) {
            history[i] = new WaveRenderer.Target(w, h, historyFormat);
            glBindTexture(GL_TEXTURE_2D, history[i].texture);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_MIRRORED_REPEAT);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_MIRRORED_REPEAT);
        }
        Log.d("XMBWallpaper", "Canyon render size " + w + "x" + h);
    }

    int draw(float dt, int width, int height, float backgroundGain, float terrainGain, float[] spectrum,
             float tiltX, float tiltY, WaveRenderer.Target destination) {
        CanyonFlight flight = terrain.flight;
        float[] p = flight.sample(presets, group, index, dt);
        terrain.advance(dt, p[6], p[42], p[41], spectrum);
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
        if (joinedRows < SIZE - 1) {
            program.i("separateRows", 1);
            glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, (SIZE - 1 - joinedRows) * (SIZE - 1));
        }
        glDisable(GL_DEPTH_TEST);
        glInvalidateFramebuffer(GL_FRAMEBUFFER, 1, DEPTH_ATTACHMENT, 0);
        int texture = finishFrame(p, dt, destination);
        glBindVertexArray(0);
        return texture;
    }

    private int finishFrame(float[] p, float dt, WaveRenderer.Target destination) {
        long now = System.nanoTime();
        if (now - lastDrawNs > 250_000_000L) latest = -1;
        lastDrawNs = now;
        boolean trails = p[34] > 0;
        if (trails && dt == 0 && latest >= 0) return history[latest].texture;
        if (!trails && focusSamples == 1) {
            latest = -1;
            return image.texture;
        }
        int next = latest == 0 ? 1 : 0;
        WaveRenderer.Target output = trails ? history[next] : destination;
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, history[1 - next].texture);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, image.texture);
        if (focusSamples != 1) generateFocusMips(p[38]);
        if (output == null) {
            glBindFramebuffer(GL_FRAMEBUFFER, 0);
            glViewport(0, 0, appliedWidth, appliedHeight);
        } else output.bind();
        finish.use();
        finish.i("toDisplay", output == null ? 1 : 0);
        boolean nativeResolution = output == null ? appliedWidth == image.width && appliedHeight == image.height
                : output.width == image.width && output.height == image.height;
        finish.i("nativeResolution", nativeResolution ? 1 : 0);
        float frames = Math.min(4f, dt * 60);
        float retention = trails && latest >= 0 && frames > 0 ? (float) Math.pow(p[34], frames) : 0;
        finish.f("retention", retention);
        if (retention > 0) {
            double angle = p[37] * frames;
            finish.f2("feedbackTurn", (float) Math.cos(angle), (float) Math.sin(angle));
            finish.f2("feedbackScale", (float) Math.pow(p[35], frames), (float) Math.pow(p[36], frames));
        }
        glDrawArrays(GL_TRIANGLES, 0, 3);
        latest = trails ? next : -1;
        return output == null ? 0 : output.texture;
    }

    private void generateFocusMips(float softness) {
        // Terrain depth is in [0, 1]. Bound the same radius and LOD used by the focus shader.
        double blur = Math.max(0, Math.min(1, softness + .75));
        double radius = (Math.pow(2, 4 * blur) - 1) * Math.min(image.width, image.height) / 720.;
        double boundary = Math.pow(2, focusSamples == 12 ? 1.75 : 1.25);
        int last = 0;
        while (last < allocatedMip && 1 + radius > boundary) {
            last++;
            boundary *= 2;
        }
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
        for (int i = 0; i < 2; i++) {
            WaveRenderer.dispose(history[i]);
            history[i] = null;
        }
        latest = -1;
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
