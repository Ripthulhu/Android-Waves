// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.os.Binder;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.SystemClock;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import static org.junit.Assert.*;

public final class PlaybackSessionServiceTest {
    @Test public void synchronousDumpRunsOnANormalPriorityWorker() throws Exception {
        int caller = Process.myTid();
        AtomicInteger worker = new AtomicInteger(), priority = new AtomicInteger();
        byte[] maximum = new byte[512 * 1024];
        Arrays.fill(maximum, (byte) 'p');
        String result = readPolicy(binder(out -> {
            worker.set(Process.myTid());
            priority.set(Process.getThreadPriority(Process.myTid()));
            out.write(maximum);
        }));
        assertEquals(new String(maximum, StandardCharsets.UTF_8), result);
        assertNotEquals(caller, worker.get());
        assertEquals(Process.THREAD_PRIORITY_DEFAULT, priority.get());
    }

    @Test public void failedAndOversizedDumpsDiscardEveryByte() throws Exception {
        AtomicInteger started = new AtomicInteger();
        assertEquals("", readPolicy(binder(out -> {
            started.incrementAndGet();
            out.write("partial policy".getBytes(StandardCharsets.UTF_8));
            throw new IllegalStateException("Media service stopped");
        })));
        assertEquals("", readPolicy(binder(out -> {
            started.incrementAndGet();
            out.write(new byte[512 * 1024 + 1]);
        })));
        assertEquals(2, started.get());
    }

    @Test(timeout = 15_000) public void deadlineBoundsTricklingOutputAndSkipsBusyLookups() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger writes = new AtomicInteger(), queued = new AtomicInteger();
        try {
            long start = SystemClock.elapsedRealtime();
            assertEquals("", readPolicy(binder(out -> {
                // A fresh byte keeps arriving until the reader closes its side.
                for (int i = 0; i < 50; i++) {
                    try {
                        out.write('x');
                        writes.incrementAndGet();
                    } catch (IOException closed) {
                        break;
                    }
                    SystemClock.sleep(100);
                }
                // The Binder call itself can remain stuck even after the timeout.
                release.await(8, TimeUnit.SECONDS);
            })));
            assertTrue("The reader received ongoing output", writes.get() > 5);
            assertTrue("Reading must honor the absolute deadline", SystemClock.elapsedRealtime() - start < 4_000);
            IBinder busy = binder(out -> queued.incrementAndGet());
            start = SystemClock.elapsedRealtime();
            for (int i = 0; i < 4; i++) assertEquals("", readPolicy(busy, false));
            assertTrue("Busy lookups must return promptly", SystemClock.elapsedRealtime() - start < 1_000);
        } finally {
            release.countDown();
        }
        IBinder recovered = binder(out -> out.write('y'));
        assertEquals("y", readPolicy(recovered));
        assertEquals("Busy calls must never enter the producer", 0, queued.get());
    }

    private interface Producer { void write(OutputStream output) throws Exception; }

    private static IBinder binder(Producer producer) {
        return new Binder() {
            @Override public void dump(FileDescriptor fd, String[] args) {
                try (OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.dup(fd))) {
                    producer.write(out);
                } catch (Exception failure) {
                    throw new IllegalStateException(failure);
                }
            }
        };
    }

    private static String readPolicy(IBinder policy) throws Exception {
        return readPolicy(policy, true);
    }

    private static String readPolicy(IBinder policy, boolean waitForWorker) throws Exception {
        Method read = PlaybackSessionService.class.getDeclaredMethod("readPolicy", IBinder.class);
        read.setAccessible(true);
        long deadline = SystemClock.elapsedRealtime() + 2_000;
        for (;;) {
            try {
                return (String) read.invoke(null, policy);
            } catch (InvocationTargetException failed) {
                // A completed Future can wake the reader before the worker accepts its next handoff.
                // Only retry submissions that never started, except when testing immediate rejection.
                if (waitForWorker && failed.getCause() instanceof RejectedExecutionException) {
                    if (SystemClock.elapsedRealtime() >= deadline) throw failed;
                    SystemClock.sleep(10);
                    continue;
                }
                if (failed.getCause() instanceof Exception) return ""; // findSession rejects a failed lookup.
                throw failed;
            }
        }
    }
}
