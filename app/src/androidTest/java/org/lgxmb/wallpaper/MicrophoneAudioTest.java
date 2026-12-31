// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

public final class MicrophoneAudioTest {
    @Test public void focusChangesCancelSetupAndQueuedFailures() throws Exception {
        CountDownLatch starting = new CountDownLatch(1), resume = new CountDownLatch(1);
        Context context = new ContextWrapper(InstrumentationRegistry.getInstrumentation().getTargetContext()) {
            @Override public Context getApplicationContext() { return this; }
            @Override public Object getSystemService(String name) {
                if (!AUDIO_SERVICE.equals(name)) return super.getSystemService(name);
                starting.countDown();
                try {
                    if (!resume.await(5, TimeUnit.SECONDS)) throw new AssertionError("Mic stop waited for startup");
                } catch (InterruptedException interrupted) {
                    throw new AssertionError(interrupted);
                }
                throw new IllegalStateException("Simulated unavailable mic");
            }
        };
        LinkedBlockingQueue<Runnable> posted = new LinkedBlockingQueue<>();
        Handler queue = new Handler(Looper.getMainLooper()) {
            @Override public boolean sendMessageAtTime(Message message, long uptimeMillis) {
                return posted.offer(message.getCallback());
            }
        };
        AtomicInteger failures = new AtomicInteger();
        MicrophoneAudio mic = new MicrophoneAudio(context, queue, failures::incrementAndGet);
        try {
            mic.start(0);
            assertTrue(starting.await(5, TimeUnit.SECONDS));
            float[] levels = new float[MusicBands.SNAPSHOT_SIZE];
            mic.history().record(1, levels);
            mic.stop();
            assertFalse(mic.snapshot(0, 1, levels));
            resume.countDown();

            mic.start(0);
            Runnable stale = posted.poll(5, TimeUnit.SECONDS);
            assertNotNull(stale);
            mic.stop();
            mic.start(0);
            stale.run();
            assertEquals(0, failures.get());
            Runnable current = posted.poll(5, TimeUnit.SECONDS);
            assertNotNull(current);
            current.run();
            assertEquals(1, failures.get());
        } finally {
            resume.countDown();
            mic.stop();
        }
    }
}
