// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.res.AssetManager;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import static android.opengl.GLES30.*;

final class ConsciousThoughtRenderer implements MusicEffect {
    private static final int BATCH_TICKS = 16;
    private final WaveRenderer.Program brush, canvas, fade;
    private final int[] vao = new int[1], buffer = new int[1];
    private final FloatBuffer stamps = ByteBuffer.allocateDirect(BATCH_TICKS * ConsciousFlock.VISIBLE
            * ConsciousFlock.STAMP_FLOATS * Float.BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private WaveRenderer.Target paint;
    private ConsciousFlock owner;
    private int lastTick = -1, lastPreset = -1;

    ConsciousThoughtRenderer(WaveRenderer renderer, AssetManager assets) throws Exception {
        brush = renderer.program(assets, "consciousTrail.vert", "consciousTrail.frag");
        canvas = renderer.program(assets, "fullscreenVertex.vert", "consciousCanvas.frag");
        fade = renderer.program(assets, "fullscreenVertex.vert", "modularFade.frag");
        glGenVertexArrays(1,vao,0);
        glGenBuffers(1,buffer,0);
        glBindVertexArray(vao[0]);
        glBindBuffer(GL_ARRAY_BUFFER,buffer[0]);
        int stride = ConsciousFlock.STAMP_FLOATS*Float.BYTES;
        for (int i=0; i<3; i++) {
            glEnableVertexAttribArray(i);
            glVertexAttribPointer(i,i==1 ? 2 : 4,GL_FLOAT,false,stride,(i==2 ? 6 : 4*i)*Float.BYTES);
            glVertexAttribDivisor(i,1);
        }
        glBindVertexArray(0);
        glBindBuffer(GL_ARRAY_BUFFER,0);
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
        if (owner != flock || lastPreset != preset || lastTick > flock.ticks) {
            discardHistory();
            owner = flock;
            lastPreset = preset;
        }
        ensureCanvas(target);
        int first = lastTick < 0 || lastTick < flock.oldestStamp()-1 ? flock.replayStart() : lastTick+1;
        if (first <= flock.ticks) {
            paint.bind();
            if (lastTick >= 0 && (flock.clearedSince(lastTick) || first > lastTick+1 && first > flock.oldestStamp())) {
                glClearColor(0,0,0,0);
                glClear(GL_COLOR_BUFFER_BIT);
            }
            glEnable(GL_BLEND);
            glBlendEquation(GL_FUNC_ADD);
            while (first <= flock.ticks) {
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
                while (count < BATCH_TICKS && first <= flock.ticks && flock.clearAlpha(first) == 0) {
                    flock.writeStamps(stamps,first++);
                    count++;
                }
                stamps.flip();
                brush.use();
                brush.f2("uSize",paint.width,paint.height);
                brush.f("uRotation",ConsciousFlock.ROTATIONS[preset]);
                glBindVertexArray(vao[0]);
                glBindBuffer(GL_ARRAY_BUFFER,buffer[0]);
                glBufferData(GL_ARRAY_BUFFER,stamps.remaining()*Float.BYTES,stamps,GL_STREAM_DRAW);
                glBlendFunc(GL_ONE,GL_ONE_MINUS_SRC_ALPHA);
                glDrawArraysInstanced(GL_TRIANGLE_STRIP,0,4,count*ConsciousFlock.VISIBLE);
            }
            glBindBuffer(GL_ARRAY_BUFFER,0);
            glDisable(GL_BLEND);
            lastTick = flock.ticks;
        }
        target.bind();
        glBindVertexArray(0);
        canvas.use();
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D,paint.texture);
        canvas.i("uPaint",0);
        canvas.i("uPortrait",target.width < target.height ? 1 : 0);
        canvas.f3("uBackground",red,green,blue);
        canvas.f2("uLight",light,MusicEffect.foregroundOpacity(background, light));
        glDrawArrays(GL_TRIANGLES,0,3);
        glBindTexture(GL_TEXTURE_2D,0);
    }

    // Paint lives in landscape scene coordinates, including when Android rotates the surface.
    private void ensureCanvas(WaveRenderer.Target target) {
        int width = Math.max(target.width,target.height), height = Math.min(target.width,target.height);
        if (paint != null && paint.width == width && paint.height == height) return;
        WaveRenderer.Target next = new WaveRenderer.Target(width,height,GL_RGBA8);
        next.bind();
        glClearColor(0,0,0,0);
        glClear(GL_COLOR_BUFFER_BIT);
        if (paint != null) {
            glBindFramebuffer(GL_READ_FRAMEBUFFER,paint.framebuffer);
            int scaled = Math.round((float)paint.width*height/paint.height);
            int left = (width-scaled)/2;
            glBlitFramebuffer(0,0,paint.width,paint.height,left,0,left+scaled,height,GL_COLOR_BUFFER_BIT,GL_LINEAR);
            WaveRenderer.dispose(paint);
        }
        paint = next;
    }

    @Override public void discardHistory() {
        WaveRenderer.dispose(paint);
        paint = null;
        owner = null;
        lastTick = -1;
    }

    @Override public void release() {
        discardHistory();
        glDeleteBuffers(1,buffer,0);
        glDeleteVertexArrays(1,vao,0);
    }
}
