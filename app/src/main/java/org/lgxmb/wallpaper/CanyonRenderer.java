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
    private static final int SUBDIVIDED_SIZE = 2 * SIZE - 1;
    private static final int TILE_COLUMNS = 16;
    // One guard row beyond the shader's 13-row fade keeps the band continuous as the eye moves.
    private static final int NEAR_ROWS = 14;
    private static final int DETAIL_SIZE = 512;
    private static final int MASK_WIDTH = 512;
    private static final int MAX_SEED_MIP = 4;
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
    private final WaveRenderer.Target[] downsampled = new WaveRenderer.Target[MAX_SEED_MIP];
    private static final int[] DEPTH_ATTACHMENT = {GL_DEPTH_ATTACHMENT};
    private int latest = -1;
    private final float[][] presets;
    private final FloatBuffer transfer = ByteBuffer.allocateDirect(SIZE * SIZE * 4 * Float.BYTES)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
    private final int[] textures = new int[2], vao = new int[1];
    private final int[] terrainIndices = new int[1];
    private int group = CanyonPresets.VOYAGE, index;
    private long uploadedRevision = -1;
    private float[] appliedPreset;
    private int appliedWidth, appliedHeight;
    private boolean smoothTerrain, mayMirrorHistory;
    private int focusSamples;

    CanyonRenderer(WaveRenderer renderer, AssetManager assets, CanyonTerrain terrain, int colourFormat,
                   WaveRenderer.Output output, boolean eightBitOutput) {
        this.terrain = terrain;
        this.colourFormat = colourFormat;
        opaqueFormat = colourFormat == GL_RGBA8 ? GL_RGB10_A2 : colourFormat;
        try {
            String data = new String(WaveRenderer.read(assets, "canyon-presets.csv"), StandardCharsets.UTF_8);
            presets = CanyonPresets.read(data);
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
        glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGBA16F, SIZE, SIZE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        createSurfaceDetail();
        glGenVertexArrays(1, vao, 0);
        focusFilter.use();
        focusFilter.i("fullResolution", 2);
        finish.use();
        finish.i("terrainImage", 0);
        finish.i("previousFrame", 1);
        finish.i("focusMask", 2);
        finish.i("cone0", 3);
        finish.i("cone1", 4);
        finish.i("cone2", 5);
        finish.i("cone3", 6);
        finish.f("uWideGamut", 1f);
        finish.i("uEightBitOutput", eightBitOutput ? 1 : 0);
        program.use();
        program.i("heights", 0);
        program.i("surfaceDetail", 1);
        program.i("surfacePalette", 2);
        setOutput(output);
    }

    void setOutput(WaveRenderer.Output output) {
        latest = -1;
        program.use();
        program.i("hdrHighlights", output == WaveRenderer.Output.HDR10 && colourFormat == GL_RGBA16F ? 1 : 0);
        finish.use();
        finish.i("uOutput", output.ordinal());
    }

    private void createSurfaceDetail() {
        glBindTexture(GL_TEXTURE_2D, textures[1]);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RG8, DETAIL_SIZE, DETAIL_SIZE, 0, GL_RG, GL_UNSIGNED_BYTE,
                surfaceDetail());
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

    private static final class SurfaceDetail {
        private static final ByteBuffer NORMALS = surfaceNormals(DETAIL_SIZE);
    }

    static ByteBuffer surfaceDetail() { return SurfaceDetail.NORMALS.duplicate(); }

    static ByteBuffer surfaceNormals(int size) {
        float[] height = new float[size * size];
        float[] layer = new float[height.length];
        float[] amplitude = {1f, .41f, .25f, .08f, .02f, .005f};
        int seed = 7;
        for (int band = 0; band < amplitude.length; band++) {
            int cells = 8 << band;
            if (cells > size / 2) break;
            float[] knots = new float[cells * cells];
            for (int i = 0; i < knots.length; i++) {
                seed = seed * 1664525 + 1013904223;
                knots[i] = (seed >>> 8) / 16777216f - .5f;
            }
            float[] horizontal = new float[cells * size];
            expandDetailRows(knots, cells, size, horizontal);
            expandDetailRows(horizontal, cells, size, layer);
            for (int i = 0; i < height.length; i++) height[i] += amplitude[band] * layer[i];
        }
        ByteBuffer normals = ByteBuffer.allocateDirect(size * size * 2);
        int wrap = size - 1;
        // The captured normal map has an RMS spread of 9.6 code values in its slope channels.
        float slopeScale = 212f * (size / 128f);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                float dx = height[y * size + ((x - 1) & wrap)] - height[y * size + ((x + 1) & wrap)];
                float dy = height[((y - 1) & wrap) * size + x] - height[((y + 1) & wrap) * size + x];
                normals.put((byte) Math.round(127.5f + slopeScale * dx));
                normals.put((byte) Math.round(127.5f + slopeScale * dy));
            }
        }
        normals.flip();
        return normals;
    }

    // A periodic quadratic spline carries slope across each knot. Transpose for the second axis.
    private static void expandDetailRows(float[] source, int cells, int size, float[] output) {
        int rows = source.length / cells, step = size / cells;
        for (int x = 0; x < size; x++) {
            int cell = x / step;
            int left = (cell + cells - 1) % cells, right = (cell + 1) % cells;
            float t = (x % step) / (float) step;
            float a = .5f * (1 - t) * (1 - t), c = .5f * t * t;
            for (int row = 0; row < rows; row++) {
                int base = row * cells;
                output[x * rows + row] = a * source[base + left]
                        + (1 - a - c) * source[base + cell] + c * source[base + right];
            }
        }
    }

    void setPreset(int newGroup, int newIndex) {
        if (newGroup < 0 || newGroup >= CanyonPresets.GROUP_NAMES.length) return;
        group = newGroup;
        index = Math.max(0, Math.min(CanyonPresets.count(group) - 1, newIndex));
    }

    void setQuality(boolean smoothTerrain, int focusSamples) {
        if (this.smoothTerrain == smoothTerrain && this.focusSamples == focusSamples) return;
        if (terrainIndices[0] == 0 || this.smoothTerrain != smoothTerrain)
            createTerrainIndices(smoothTerrain ? SUBDIVIDED_SIZE : SIZE);
        this.smoothTerrain = smoothTerrain;
        if (this.focusSamples != focusSamples) releaseFocusTargets();
        this.focusSamples = focusSamples;
        program.use();
        program.i("smoothTerrain", smoothTerrain ? 1 : 0);
        finish.use();
        finish.i("focusSamples", focusSamples);
        latest = -1;
    }

    static ShortBuffer terrainStrips(int width) {
        int count = (SUBDIVIDED_SIZE - 1) * stripIndices(width);
        ShortBuffer indices = ByteBuffer.allocateDirect(count * Short.BYTES)
                .order(ByteOrder.nativeOrder()).asShortBuffer();
        // Draw two strips at a time so the GPU can reuse the middle row's
        // surface calculations. Both mesh densities always end on a pair.
        for (int z = 0; z < SUBDIVIDED_SIZE - 1; z += 2) {
            for (int left = 0; left < width - 1; left += TILE_COLUMNS) {
                int right = Math.min(left + TILE_COLUMNS, width - 1);
                for (int row = z * width; row <= (z + 1) * width; row += width) {
                    indices.put((short) (row + left));
                    for (int x = left; x <= right; x++) {
                        indices.put((short) (row + x));
                        indices.put((short) (row + width + x));
                    }
                    indices.put((short) (row + width + right));
                }
            }
        }
        indices.flip();
        return indices;
    }

    private void createTerrainIndices(int width) {
        ShortBuffer indices = terrainStrips(width);
        if (terrainIndices[0] == 0) glGenBuffers(1, terrainIndices, 0);
        glBindVertexArray(vao[0]);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, terrainIndices[0]);
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, indices.remaining() * Short.BYTES, indices, GL_STATIC_DRAW);
        glBindVertexArray(0);
    }

    static int stripIndices(int width) {
        int tiles = (width - 2) / TILE_COLUMNS + 1;
        // Two indices per column and two duplicate endpoints per tile.
        return 2 * (width - 1) + 4 * tiles;
    }

    void resize(int w, int h) {
        prepareColour(w, h);
        if (depth[0] != 0) return;
        image.bind();
        glGenRenderbuffers(1, depth, 0);
        glBindRenderbuffer(GL_RENDERBUFFER, depth[0]);
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, w, h);
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depth[0]);
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("Canyon depth target is incomplete");
        }
        Log.d("XMBWallpaper", "Canyon render size " + w + "x" + h);
    }

    private void prepareColour(int w, int h) {
        if (image != null && image.width == w && image.height == h) return;
        releaseTargets();
        image = new WaveRenderer.Target(w, h, colourFormat);
    }

    // ANGLE commits a large target on its first clear. Separate the colour and
    // depth allocations from each other and from the first visible terrain draw.
    boolean stageTargets(int w, int h) {
        if (image == null || image.width != w || image.height != h) {
            prepareColour(w, h);
            image.bind();
            glClear(GL_COLOR_BUFFER_BIT);
            return false;
        }
        if (depth[0] == 0) {
            resize(w, h);
            glDepthMask(true);
            glClear(GL_DEPTH_BUFFER_BIT);
            return false;
        }
        return true;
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
        terrain.advance(dt, p, spectrum, frame);
        boolean changed = feedback.updateView(terrain.elapsedSeconds, backgroundGain, terrainGain, tiltX, tiltY);
        if (!changed && latest >= 0 && p[34] > 0 && width == appliedWidth && height == appliedHeight)
            return history[latest].texture;
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, textures[0]);
        program.use();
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
        if (flight.moving() || p != appliedPreset || width != appliedWidth || height != appliedHeight) {
            applyPreset(p, width, height);
        }
        palette.bind(p);
        glActiveTexture(GL_TEXTURE0);
        camera.place(p, flight.orientation, (float) width / height, tiltX, tiltY);
        glUniform3fv(program.location("eye"), 1, camera.eye, 0);
        glUniform3fv(program.location("right"), 1, camera.right, 0);
        glUniform3fv(program.location("up"), 1, camera.up, 0);
        glUniform3fv(program.location("forward"), 1, camera.forward, 0);
        program.i("newest", (int) terrain.committed);
        program.f("progress", (float) terrain.fraction);
        program.f("audioHeightGain", terrain.audioHeightGain());
        program.f("detailTravel", (float) terrain.detailPhase);
        program.f3("fogColour", skyRed, skyGreen, skyBlue);
        program.f("terrainGain", terrainGain);
        glEnable(GL_DEPTH_TEST);
        glDepthFunc(GL_LESS);
        // Join each tile when its far edge reaches the release plane, even between row commits.
        int joinedRows = Math.max(0, Math.min(SIZE - 1, (int) (p[44] + terrain.fraction)));
        program.i("joinedRows", joinedRows);
        if (joinedRows > 0) {
            program.i("separateRows", 0);
            drawJoinedRows(joinedRows);
        }
        // The last cell extends past the moving cut in all phases of the row ring.
        program.i("separateRows", 1);
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, (SIZE - joinedRows) * (SIZE - 1));
        glDisable(GL_DEPTH_TEST);
        glInvalidateFramebuffer(GL_FRAMEBUFFER, 1, DEPTH_ATTACHMENT, 0);
        int texture = finishFrame(p, frame, destination, skyRed, skyGreen, skyBlue, terrainGain);
        glBindVertexArray(0);
        return texture;
    }

    private void drawJoinedRows(int joinedRows) {
        int first = 0, refined = 0;
        if (smoothTerrain) {
            // Quarter rows only near the lens. The last strip still joins a loose tile at its corners.
            int centre = (int) Math.floor(camera.eye[2] + terrain.fraction);
            first = Math.max(0, centre - NEAR_ROWS);
            refined = Math.max(0, Math.min(joinedRows - 1, centre + NEAR_ROWS) - first);
        }
        int strips = 2 * (joinedRows + refined);
        int stride = stripIndices(smoothTerrain ? SUBDIVIDED_SIZE : SIZE);
        // Reuse the 16-bit index buffer. Consecutive draws share the vertex row at the split.
        int limit = SUBDIVIDED_SIZE - 1;
        for (int offset = 0; offset < strips; offset += limit) {
            glUniform3i(program.location("refinedRows"), first, refined, offset);
            glDrawElements(GL_TRIANGLE_STRIP, Math.min(strips - offset, limit) * stride, GL_UNSIGNED_SHORT, 0);
        }
    }

    private int finishFrame(float[] p, long frame, WaveRenderer.Target destination,
                            float skyRed, float skyGreen, float skyBlue, float terrainGain) {
        boolean trails = p[34] > 0;
        if (trails) {
            prepareHistory();
        } else {
            // End the trail now, but keep its textures if later presets in this group use them.
            latest = -1;
            if (history[0] != null && !terrain.flight.groupUsesTrails(presets)) discardHistory();
            if (focusSamples == 1) return image.texture;
        }
        int next = latest == 0 ? 1 : 0;
        WaveRenderer.Target output = trails ? history[next] : destination;
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, trails ? history[1 - next].texture : image.texture);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, image.texture);
        if (focusSamples != 1) {
            int coneWidth = focusSamples == 12 ? 640 : 512;
            int extent = SceneProjection.filterExtent(image.width, image.height);
            int maskMip = seedMip(extent, MASK_WIDTH), coneMip = seedMip(extent, coneWidth);
            generateFocusMips(Math.max(maskMip, coneMip));
            filterFocus(seedTexture(maskMip), skyRed, skyGreen, skyBlue, trails);
            filterColour(coneWidth, seedTexture(coneMip));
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
        float frames = feedback.frames;
        float retention = feedback.retention(p[34], latest >= 0);
        finish.f("retention", retention);
        finish.f3("skyColour", skyRed, skyGreen, skyBlue);
        // Keep the stock phase across surfaces, with at most one 8-bit step
        // of lens grain. The display pass already dithers the last step.
        int grainSeed = (int) (frame / 16_666_667L) * 0x9e3779b9;
        finish.f3("grain", grainSeed >>> 25, (grainSeed >>> 16) & 127, .25f * terrainGain);
        if (retention > 0) {
            // A skipped frame can cross the mirror edge before the final history lookup.
            // Fold those whole ticks in the shader. The hardware handles the last step.
            int mirroredTicks = mayMirrorHistory ? (int) Math.ceil(frames) - 1 : 0;
            finish.i("mirroredTicks", mirroredTicks);
            feedback.advance(p[35], p[36], p[37], frames - mirroredTicks);
            glUniformMatrix2fv(finish.location("feedbackTransform"), 1, false, feedback.matrix, 0);
        } else feedback.reset();
        glDrawArrays(GL_TRIANGLES, 0, 3);
        if (trails) latest = next;
        return output == null ? 0 : output.texture;
    }

    static int seedMip(int extent, int target) {
        // A near 2:1 reduction can skip a moving highlight between cone taps.
        // At the midpoint between mip levels, prefer the prefiltered source.
        int level = 0;
        while (level < MAX_SEED_MIP && extent >= target * 1.5f) {
            extent /= 2;
            level++;
        }
        return level;
    }

    private int seedTexture(int level) {
        return level == 0 ? image.texture : downsampled[level - 1].texture;
    }

    private void generateFocusMips(int count) {
        if (count == 0) return;
        downsample.use();
        WaveRenderer.Target source = image;
        for (int i = 0; i < count; i++) {
            // SwiftShader loses the terrain when multiple framebuffer attachments share its texture.
            if (downsampled[i] == null) {
                downsampled[i] = new WaveRenderer.Target(Math.max(1, source.width / 2),
                        Math.max(1, source.height / 2), colourFormat);
            }
            downsampled[i].bind();
            glBindTexture(GL_TEXTURE_2D, source.texture);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            source = downsampled[i];
        }
    }

    private void filterFocus(int seed, float skyRed, float skyGreen, float skyBlue, boolean trails) {
        if (focusMask == null) {
            float scale = Math.min(1f, (float) MASK_WIDTH / SceneProjection.filterExtent(image.width, image.height));
            int w = Math.max(1, Math.round(image.width * scale));
            int h = Math.max(1, Math.round(image.height * scale));
            // Small steps in the focus map get amplified when mixing sharp and
            // defocused highlights. Reuse the proven floating-point colour format.
            int format = colourFormat == GL_RGBA16F ? GL_RGBA16F : GL_RG8;
            focusRow = new WaveRenderer.Target(w, h, format);
            focusMask = new WaveRenderer.Target(w, h, format);
        }
        focusFilter.use();
        focusRow.bind();
        glActiveTexture(GL_TEXTURE2);
        glBindTexture(GL_TEXTURE_2D, image.texture);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, seed);
        focusFilter.i("vertical", 0);
        focusFilter.i("focusOnly", trails ? 0 : 1);
        focusFilter.f3("skyColour", skyRed, skyGreen, skyBlue);
        focusFilter.f2("direction", 1f / focusRow.width, 0);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        focusMask.bind();
        glBindTexture(GL_TEXTURE_2D, focusRow.texture);
        focusFilter.i("vertical", 1);
        focusFilter.f2("direction", 0, 1f / focusRow.height);
        glDrawArrays(GL_TRIANGLES, 0, 3);
    }

    private void filterColour(int longEdge, int seed) {
        int sourceEdge = SceneProjection.filterExtent(image.width, image.height);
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
            glBindTexture(GL_TEXTURE_2D, i == 0 ? seed : cones[i - 1].texture);
            // Stagger the ring and preserve the old lens variance (0.75 * radius² / 2).
            float radius = .81649658f * (1 << i);
            if ((i & 1) == 0) coneFilter.f2("ringAxis", radius, 0);
            else coneFilter.f2("ringAxis", .92387953f * radius, .38268343f * radius);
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
        glUniform3fv(program.location("lineColour"), 1, p, 24);
        glUniform3fv(program.location("lineShape"), 1, p, 27);
        program.f("bump", p[30]);
        program.f2("detailScale", p[41], p[39]);
        program.f2("rowEffect", p[40], p[44]);
        program.f("fadeColour", p[45]);
        glUniform2fv(program.location("focus"), 1, p, 31);
        program.f("skyBlur", p[33]);
        finish.use();
        finish.f("softness", p[38]);
        finish.f("presetMinScale", Math.min(p[35], p[36]));
        finish.f("presetRetention", p[34]);
        float turnCos = (float) Math.cos(p[37]), turnSin = (float) Math.sin(p[37]);
        feedback.setViewport(width, height);
        feedback.setTransform(turnCos * p[35], turnSin * p[35], -turnSin * p[36], turnCos * p[36]);
        float[] m = feedback.matrix;
        mayMirrorHistory = Math.abs(m[0]) + Math.abs(m[2]) > 1 || Math.abs(m[1]) + Math.abs(m[3]) > 1;
        glUniform4fv(finish.location("skyTransform"), 1, m, 0);
        program.use();
    }

    private void uploadRows() {
        if (uploadedRevision == terrain.revision) return;
        glUniform1fv(program.location("rowSlides"), SIZE, terrain.rowSlides, 0);
        // Each surface may have missed a different set of committed or seeded rows.
        int row = 0;
        while (row < SIZE) {
            if (terrain.rowRevisions[row] <= uploadedRevision) {
                row++;
                continue;
            }
            int end = row + 1;
            while (end < SIZE && terrain.rowRevisions[end] > uploadedRevision) end++;
            int count = end - row;
            transfer.clear();
            terrain.writeRows(transfer, row, count);
            transfer.flip();
            glTexSubImage2D(GL_TEXTURE_2D, 0, 0, row, SIZE, count, GL_RGBA, GL_FLOAT, transfer);
            row = end;
        }
        uploadedRevision = terrain.revision;
    }

    void releaseTargets() {
        if (image == null) return;
        WaveRenderer.dispose(image);
        image = null;
        glDeleteRenderbuffers(1, depth, 0);
        depth[0] = 0;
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
        for (int i = 0; i < downsampled.length; i++) {
            WaveRenderer.dispose(downsampled[i]);
            downsampled[i] = null;
        }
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
        glDeleteBuffers(1, terrainIndices, 0);
        glDeleteTextures(2, textures, 0);
        glDeleteVertexArrays(1, vao, 0);
    }
}
