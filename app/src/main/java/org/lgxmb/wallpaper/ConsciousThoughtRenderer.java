// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetManager;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import static android.opengl.GLES30.*;

final class ConsciousThoughtRenderer implements MusicEffect {
    private static final int BATCH_TICKS = 16;
    // Leave half the stamp ring available while the GPU finishes the previous copy.
    private static final int CHECKPOINT_TICKS = 180, MAX_PIXELS = 1920 * 1080;
    private final WaveRenderer.Program brush, canvas, fade;
    private final int[] vao = new int[2], buffer = new int[1];
    private final FloatBuffer stamps = ByteBuffer.allocateDirect(BATCH_TICKS * ConsciousFlock.VISIBLE
            * ConsciousFlock.STAMP_FLOATS * Float.BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private WaveRenderer.Target paint;
    private WaveRenderer.Target scaled;
    private final int[] pack = new int[1];
    private long fence, pendingTick;
    private int packBytes, pendingWidth, pendingHeight;
    private float pendingAspect;
    private boolean transferFailed;
    private ConsciousFlock owner;
    private long lastTick = -1;
    private int lastPreset = -1;

    ConsciousThoughtRenderer(WaveRenderer renderer, AssetManager assets) throws Exception {
        brush = renderer.program(assets, "consciousTrail.vert", "consciousTrail.frag");
        canvas = renderer.program(assets, "fullscreenVertex.vert", "consciousCanvas.frag");
        fade = renderer.program(assets, "fullscreenVertex.vert", "modularFade.frag");
        glGenVertexArrays(vao.length,vao,0);
        glGenBuffers(1,buffer,0);
        glBindBuffer(GL_ARRAY_BUFFER,buffer[0]);
        int stride = ConsciousFlock.STAMP_FLOATS*Float.BYTES;
        // Grid previews read the previous row immediately after the current row.
        // Ordinary paint batches only bind the attributes of their own row.
        for (int v=0; v<vao.length; v++) {
            glBindVertexArray(vao[v]);
            for (int row=0; row<=v; row++) {
                int start = row*ConsciousFlock.VISIBLE*stride;
                brushInput(3*row,4,stride,start);
                brushInput(3*row+1,2,stride,start+4*Float.BYTES);
                brushInput(3*row+2,4,stride,start+6*Float.BYTES);
                brushInput(6+row,2,stride,start+10*Float.BYTES);
            }
        }
        glBindVertexArray(0);
        glBindBuffer(GL_ARRAY_BUFFER,0);
    }

    private static void brushInput(int index, int size, int stride, int offset) {
        glEnableVertexAttribArray(index);
        glVertexAttribPointer(index,size,GL_FLOAT,false,stride,offset);
        glVertexAttribDivisor(index,1);
    }

    @Override public void draw(WaveScene scene, float background, float light, int displayShortSide,
                               WaveRenderer.Target target) {
        int preset = scene.musicVariant(WallpaperSettings.MUSIC_CONSCIOUS_THOUGHT);
        int sky = ConsciousFlock.BACKGROUNDS[preset];
        float scale = background / 255f;
        float red = (sky >> 16)*scale, green = (sky >> 8 & 255)*scale, blue = (sky & 255)*scale;
        ConsciousFlock flock = scene.consciousFlock;
        if (flock == null || flock.variant != preset || light <= 0) {
            target.bind();
            glClearColor(red,green,blue,0);
            glClear(GL_COLOR_BUFFER_BIT);
            return;
        }
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_CULL_FACE);
        glDisable(GL_BLEND);
        if (owner != flock || lastPreset != preset || lastTick > flock.paintTick) {
            discardHistory();
            owner = flock;
            lastPreset = preset;
        }
        ensureCanvas(target);
        if ((lastTick < 0 || lastTick < flock.oldestStamp()-1) && scene.consciousCanvas.canResume(flock))
            restore(scene.consciousCanvas);
        long first = lastTick < 0 || lastTick < flock.oldestStamp()-1 ? flock.replayStart() : lastTick+1;
        if (first <= flock.paintTick) {
            paint.bind();
            if (lastTick >= 0 && (flock.clearedSince(lastTick) || first > lastTick+1 && first > flock.oldestStamp())) {
                glClearColor(0,0,0,0);
                glClear(GL_COLOR_BUFFER_BIT);
            }
            glEnable(GL_BLEND);
            glBlendEquation(GL_FUNC_ADD);
            brush.use();
            brush.i("uPortrait",0);
            brush.f4("uDisplay",0,0,0,0);
            brush.f("uFraction",0);
            while (first <= flock.paintTick) {
                float clear = flock.clearAlpha(first);
                if (clear > 0) {
                    glBindVertexArray(0);
                    fade.use();
                    fade.f4("uBackground",0,0,0,clear);
                    glBlendFunc(GL_ZERO,GL_ONE_MINUS_SRC_ALPHA);
                    glDrawArrays(GL_TRIANGLES,0,3);
                }
                stamps.clear();
                flock.writeStamps(stamps,first++);
                int count = 1;
                while (count < BATCH_TICKS && first <= flock.paintTick && flock.clearAlpha(first) == 0) {
                    flock.writeStamps(stamps,first++);
                    count++;
                }
                brush.use();
                glBlendFunc(GL_ONE,GL_ONE_MINUS_SRC_ALPHA);
                drawBrushes(preset,count,0);
            }
            glBindBuffer(GL_ARRAY_BUFFER,0);
            glDisable(GL_BLEND);
            lastTick = flock.paintTick;
        }
        int portrait = target.width < target.height ? 1 : 0;
        float fraction = flock.brushFraction();
        float opacity = MusicEffect.foregroundOpacity(background, light);
        float wipe = fraction > 0 ? flock.pendingClear() : 0;
        float retained = 1 - wipe;
        target.bind();
        glBindVertexArray(0);
        canvas.use();
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D,paint.texture);
        canvas.i("uPaint",0);
        canvas.i("uPortrait",portrait);
        canvas.f3("uBackground",red,green,blue);
        canvas.f2("uLight",light*retained,opacity*retained);
        glDrawArrays(GL_TRIANGLES,0,3);
        // Extra presentations must never darken the persistent texture.
        if (fraction > 0) {
            stamps.clear();
            boolean grid = flock.gridActive();
            if (grid) {
                flock.writeBrushes(stamps,1);
                flock.writeBrushes(stamps,0);
            } else flock.writeBrushes(stamps,fraction);
            brush.use();
            brush.i("uPortrait",portrait);
            brush.f("uFraction",wipe > 0 ? 1 : fraction);
            brush.f4("uDisplay",red*(1-opacity),green*(1-opacity),blue*(1-opacity),light);
            glEnable(GL_BLEND);
            glBlendEquation(GL_FUNC_ADD);
            glBlendColor(0,0,0,opacity);
            glBlendFuncSeparate(GL_ONE,GL_ONE_MINUS_SRC_ALPHA,GL_CONSTANT_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
            drawBrushes(preset,1,grid ? fraction : 0);
            glBindBuffer(GL_ARRAY_BUFFER,0);
            glBindVertexArray(0);
            if (wipe > 0) {
                // Interpolate the complete result of fading and painting. Fading the old
                // paint and the new brush separately causes an alpha dip where they meet.
                canvas.use();
                canvas.f2("uLight",light,opacity);
                glBlendColor(fraction,fraction,fraction,fraction);
                glBlendFunc(GL_ONE_MINUS_CONSTANT_COLOR,GL_CONSTANT_COLOR);
                glDrawArrays(GL_TRIANGLES,0,3);
            }
            glDisable(GL_BLEND);
        }
        glBindTexture(GL_TEXTURE_2D,0);
    }

    private void drawBrushes(int preset, int count, float gridFraction) {
        stamps.flip();
        brush.f2("uSize",paint.width,paint.height);
        brush.f("uRotation",ConsciousFlock.ROTATIONS[preset]);
        brush.f("uGridFraction",gridFraction);
        glBindVertexArray(vao[gridFraction > 0 ? 1 : 0]);
        glBindBuffer(GL_ARRAY_BUFFER,buffer[0]);
        glBufferData(GL_ARRAY_BUFFER,stamps.remaining()*Float.BYTES,stamps,GL_STREAM_DRAW);
        glDrawArraysInstanced(GL_TRIANGLE_STRIP,0,4,count*ConsciousFlock.VISIBLE);
    }

    // One asynchronous transfer per three seconds of committed ink. Keep this independent
    // of display refresh, off-screen travel and extra presentations from other hosts.
    void checkpoint(WaveScene scene, WaveRenderer.Target target) {
        if (transferFailed || paint == null || owner != scene.consciousFlock || lastTick < 0) return;
        WaveScene.CanvasCheckpoint saved = scene.consciousCanvas;
        if (fence != 0) {
            int status = glClientWaitSync(fence,0,0);
            if (status == GL_TIMEOUT_EXPIRED) return;
            glDeleteSync(fence);
            fence = 0;
            if (status != GL_ALREADY_SIGNALED && status != GL_CONDITION_SATISFIED) {
                glGetError();
                disableTransfer();
                return;
            }
            if (pendingTick >= owner.oldestStamp()-1 && !owner.clearedSince(pendingTick)
                    && (saved.flock != owner || pendingTick > saved.tick))
                finishCopy(saved);
            return;
        }
        long baseline = saved.flock == owner ? saved.tick : -1;
        if (lastTick - baseline < CHECKPOINT_TICKS) return;
        // A wipe or new preset already supplies a complete starting point in the ring.
        if (owner.clearedSince(lastTick-CHECKPOINT_TICKS+1)) return;
        pendingTick = lastTick;
        pendingAspect = (float)paint.width / paint.height;
        double scale = Math.min(1, Math.sqrt(MAX_PIXELS / ((double)paint.width*paint.height)));
        pendingWidth = Math.max(1,(int)(paint.width*scale));
        pendingHeight = Math.max(1,(int)(paint.height*scale));
        int bytes = pendingWidth*pendingHeight*4;
        try {
            WaveRenderer.Target source = paint;
            if (scale < 1) {
                source = staging(pendingWidth,pendingHeight);
                source.bind();
                glBindFramebuffer(GL_READ_FRAMEBUFFER,paint.framebuffer);
                glBlitFramebuffer(0,0,paint.width,paint.height,0,0,source.width,source.height,GL_COLOR_BUFFER_BIT,GL_LINEAR);
            }
            glBindFramebuffer(GL_READ_FRAMEBUFFER,source.framebuffer);
            if (pack[0] == 0) glGenBuffers(1,pack,0);
            glBindBuffer(GL_PIXEL_PACK_BUFFER,pack[0]);
            if (packBytes < bytes) {
                glBufferData(GL_PIXEL_PACK_BUFFER,bytes,null,GL_STREAM_READ);
                packBytes = bytes;
            }
            if (glGetError() != GL_NO_ERROR || pack[0] == 0) {
                disableTransfer();
                return;
            }
            glReadPixels(0,0,pendingWidth,pendingHeight,GL_RGBA,GL_UNSIGNED_BYTE,0);
            fence = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE,0);
            if (glGetError() != GL_NO_ERROR || fence == 0) disableTransfer();
            // The normal buffer swap flushes this fence. Never wait for it here.
        } catch (IllegalStateException unavailable) {
            disableTransfer();
        } finally {
            glBindBuffer(GL_PIXEL_PACK_BUFFER,0);
            target.bind();
        }
    }

    private void finishCopy(WaveScene.CanvasCheckpoint saved) {
        int bytes = pendingWidth*pendingHeight*4;
        glBindBuffer(GL_PIXEL_PACK_BUFFER,pack[0]);
        try {
            ByteBuffer data = saved.pixels;
            if (data == null || data.capacity() < bytes) data = ByteBuffer.allocateDirect(bytes);
            ByteBuffer ready = (ByteBuffer)glMapBufferRange(GL_PIXEL_PACK_BUFFER,0,bytes,GL_MAP_READ_BIT);
            if (ready == null) {
                glGetError();
                disableTransfer();
                return;
            }
            saved.tick = -1;
            data.clear();
            data.put(ready);
            data.flip();
            if (!glUnmapBuffer(GL_PIXEL_PACK_BUFFER)) {
                glGetError();
                disableTransfer();
                return;
            }
            saved.pixels = data;
            saved.width = pendingWidth;
            saved.height = pendingHeight;
            saved.aspect = pendingAspect;
            saved.flock = owner;
            saved.tick = pendingTick;
        } catch (OutOfMemoryError unavailable) {
            disableTransfer();
        } finally {
            glBindBuffer(GL_PIXEL_PACK_BUFFER,0);
        }
    }

    private WaveRenderer.Target staging(int width, int height) {
        if (scaled == null || scaled.width != width || scaled.height != height) {
            WaveRenderer.dispose(scaled);
            scaled = new WaveRenderer.Target(width,height,GL_RGBA8);
        }
        return scaled;
    }

    private void restore(WaveScene.CanvasCheckpoint saved) {
        try {
            WaveRenderer.Target source = paint.width == saved.width && paint.height == saved.height
                    ? paint : staging(saved.width,saved.height);
            glBindTexture(GL_TEXTURE_2D,source.texture);
            glTexSubImage2D(GL_TEXTURE_2D,0,0,0,saved.width,saved.height,GL_RGBA,GL_UNSIGNED_BYTE,saved.pixels);
            glBindTexture(GL_TEXTURE_2D,0);
            if (source != paint) resizePaint(source,paint,saved.aspect);
            if (glGetError() == GL_NO_ERROR) lastTick = saved.tick;
            else disableTransfer();
        } catch (IllegalStateException unavailable) {
            disableTransfer();
        }
    }

    // Paint lives in landscape scene coordinates, including when Android rotates the surface.
    private void ensureCanvas(WaveRenderer.Target target) {
        int width = Math.max(target.width,target.height), height = Math.min(target.width,target.height);
        if (paint != null && paint.width == width && paint.height == height) return;
        WaveRenderer.Target next = new WaveRenderer.Target(width,height,GL_RGBA8);
        resizePaint(paint,next,paint == null ? 0 : (float)paint.width/paint.height);
        WaveRenderer.dispose(paint);
        paint = next;
    }

    private static void resizePaint(WaveRenderer.Target previous, WaveRenderer.Target next, float aspect) {
        next.bind();
        glClearColor(0,0,0,0);
        glClear(GL_COLOR_BUFFER_BIT);
        if (previous != null) {
            glBindFramebuffer(GL_READ_FRAMEBUFFER,previous.framebuffer);
            int width = Math.round(aspect*next.height);
            int left = (next.width-width)/2;
            glBlitFramebuffer(0,0,previous.width,previous.height,left,0,left+width,next.height,GL_COLOR_BUFFER_BIT,GL_LINEAR);
        }
    }

    private void disableTransfer() {
        transferFailed = true;
        releaseTransfer();
    }

    private void releaseTransfer() {
        if (fence != 0) glDeleteSync(fence);
        fence = 0;
        if (pack[0] != 0) glDeleteBuffers(1,pack,0);
        pack[0] = packBytes = 0;
        WaveRenderer.dispose(scaled);
        scaled = null;
    }

    @Override public void discardHistory() {
        releaseTransfer();
        WaveRenderer.dispose(paint);
        paint = null;
        owner = null;
        lastTick = -1;
    }

    @Override public void release() {
        discardHistory();
        glDeleteBuffers(1,buffer,0);
        glDeleteVertexArrays(vao.length,vao,0);
    }
}
