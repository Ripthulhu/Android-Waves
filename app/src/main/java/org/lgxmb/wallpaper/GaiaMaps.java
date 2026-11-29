// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetFileDescriptor;
import android.content.res.AssetManager;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static android.opengl.GLES30.GL_COMPRESSED_RGB8_ETC2;

/** Earth maps are shared file-backed pages. Android can reclaim them without keeping a heap copy. */
final class GaiaMaps {
    record Map(int width, int height, ByteBuffer[] levels) {}
    private static final String[] NAMES = {"surface", "clouds", "cities", "water"};
    private static CompletableFuture<GaiaMaps> cached;
    private static int cachedLimit;
    final Map[] maps = new Map[NAMES.length];

    static synchronized CompletableFuture<GaiaMaps> request(AssetManager assets, int maxSize) {
        if (cached == null || maxSize > cachedLimit || cached.isCompletedExceptionally()) {
            cachedLimit = maxSize;
            cached = CompletableFuture.supplyAsync(() -> {
                try { return new GaiaMaps(assets, maxSize); }
                catch (IOException error) { throw new CompletionException(error); }
            });
        }
        return cached;
    }

    GaiaMaps(AssetManager assets, int maxSize) throws IOException {
        for (int i = 0; i < NAMES.length; i++) {
            try (AssetFileDescriptor asset = assets.openFd("gaia/" + NAMES[i] + ".ktx");
                 FileInputStream input = new FileInputStream(asset.getFileDescriptor())) {
                maps[i] = readMap(input.getChannel(), asset.getStartOffset(), asset.getLength(), maxSize);
            }
        }
    }

    // The offline encoder writes 2D ETC2 RGB KTX1 with a complete mip chain and no metadata.
    private static Map readMap(FileChannel file, long offset, long length, int maxSize) throws IOException {
        if (length < 64 || length > Integer.MAX_VALUE || maxSize < 1) throw new IOException("Invalid Earth texture");
        MappedByteBuffer data = file.map(FileChannel.MapMode.READ_ONLY, offset, length);
        data.order(ByteOrder.LITTLE_ENDIAN);
        if (data.getInt(12) != 0x04030201 || data.getInt(28) != GL_COMPRESSED_RGB8_ETC2 || data.getInt(60) != 0)
            throw new IOException("Invalid Earth texture header");
        int width = data.getInt(36), height = data.getInt(40), count = data.getInt(56);
        if (width < 1 || height < 1 || count != Integer.SIZE - Integer.numberOfLeadingZeros(Math.max(width, height)))
            throw new IOException("Incomplete Earth texture mip chain");
        data.position(64);
        Map map = null;
        int gpuLevel = 0;
        for (int level = 0; level < count; level++) {
            if (map == null && width <= maxSize && height <= maxSize) {
                // Keep only the suffix this GPU can upload. Prefetch before the first draw.
                if (level > 0) {
                    data = file.map(FileChannel.MapMode.READ_ONLY, offset + data.position(), data.remaining());
                    data.order(ByteOrder.LITTLE_ENDIAN);
                }
                data.load();
                map = new Map(width, height, new ByteBuffer[count - level]);
            }
            if (data.remaining() < 4) throw new IOException("Truncated Earth texture");
            int size = data.getInt();
            if (size <= 0 || size > data.remaining() || size != ((width + 3L) / 4) * ((height + 3L) / 4) * 8)
                throw new IOException("Invalid Earth texture mip level " + level);
            if (map != null) {
                ByteBuffer pixels = data.duplicate();
                pixels.limit(data.position() + size);
                map.levels()[gpuLevel++] = pixels.slice();
            }
            data.position(data.position() + size);
            width = Math.max(1, width / 2);
            height = Math.max(1, height / 2);
        }
        return map;
    }
}
