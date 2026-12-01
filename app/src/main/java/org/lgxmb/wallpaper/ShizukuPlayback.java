// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.ComponentName;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.os.RemoteException;
import android.os.SystemClock;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import rikka.shizuku.Shizuku;

/** An optional, temporary lookup of eligible metadata for the audio reader. */
final class ShizukuPlayback {
    private static final Object LOCK = new Object();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(0, 1, 5, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(), task -> new Thread(task, "Waves session lookup"));
    private static final int USER_ID = Process.myUid() / 100_000;
    private static final long BIND_TIMEOUT_MS = 30_000;
    private static final long RETRY_MS = 2_000;
    private static final long IDLE_GRACE_MS = 30_000;
    private static boolean enabled;
    private static boolean lastRouteNeededSession;
    private static Connection current;
    private static int generation;
    private static long retryAt;

    static {
        Shizuku.addBinderDeadListener(() -> {
            synchronized (LOCK) {
                if (current != null && !current.managerAlive()) discardLocked(current);
            }
        }, MAIN);
    }

    private ShizukuPlayback() {}

    static boolean isAvailable() {
        try {
            return Build.VERSION.SDK_INT >= 29 && Shizuku.pingBinder() && Shizuku.getVersion() >= 13;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    static boolean isAuthorized() {
        try {
            return isAvailable() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    static void requestAuthorization(int requestCode) {
        if (!isAvailable()) throw new IllegalStateException("Shizuku is unavailable");
        Shizuku.requestPermission(requestCode);
    }

    static void setEnabled(boolean value) {
        synchronized (LOCK) {
            enabled = value;
            if (!value) releaseLocked();
            else if (current != null) {
                MAIN.removeCallbacks(current.idleTimeout);
                if (SystemClock.elapsedRealtime() >= current.idleUntil) discardLocked(current);
                else current.idleUntil = Long.MAX_VALUE;
            }
        }
    }

    static void pause() {
        synchronized (LOCK) {
            long now = SystemClock.elapsedRealtime();
            enabled = false;
            if (current == null || current.remote == null || !current.managerAlive()
                    || !current.remote.asBinder().isBinderAlive()
                    || !current.result.wasVerified()) {
                releaseLocked();
                return;
            }
            current.result.clear();
            if (WORKER.remove(current.lookup)) current.pending = false;
            current.idleUntil = now + IDLE_GRACE_MS;
            MAIN.postDelayed(current.idleTimeout, IDLE_GRACE_MS);
        }
    }

    static boolean prefersSessionOnResume() {
        synchronized (LOCK) {
            return lastRouteNeededSession;
        }
    }

    static void releasePaused() {
        synchronized (LOCK) {
            lastRouteNeededSession = false;
            if (!enabled) releaseLocked();
        }
    }

    private static void releaseLocked() {
        retryAt = 0;
        discardLocked(current);
    }

    static void requestSession() {
        synchronized (LOCK) {
            if (!enabled || SystemClock.elapsedRealtime() < retryAt) return;
            if (current != null && !current.managerAlive()) discardLocked(current);
            if (current == null) {
                IBinder manager = Shizuku.getBinder();
                if (manager == null || !manager.isBinderAlive()) return;
                current = new Connection(++generation, manager);
                MAIN.post(current::open);
            } else {
                current.requestLocked();
            }
        }
    }

    static void refreshSession() {
        synchronized (LOCK) {
            if (current != null) current.result.invalidate(SystemClock.elapsedRealtime());
            requestSession();
        }
    }

    static int latestSession() {
        synchronized (LOCK) {
            if (!enabled || current == null || !current.managerAlive() || current.remote == null
                    || !current.remote.asBinder().isBinderAlive()) return 0;
            return current.result.session(SystemClock.elapsedRealtime());
        }
    }

    private static void discardLocked(Connection connection) {
        if (connection == null || current != connection) return;
        current = null;
        MAIN.removeCallbacks(connection.idleTimeout);
        WORKER.remove(connection.lookup);
        MAIN.post(connection::close);
    }

    private static final class Connection implements ServiceConnection {
        final IBinder manager;
        final Shizuku.UserServiceArgs args;
        final Runnable lookup = this::resolve;
        final Runnable timeout = () -> fail();
        final Runnable idleTimeout = this::closeIfIdle;
        final PlaybackSessionFallback.Lookup result = new PlaybackSessionFallback.Lookup();
        IPlaybackSessionService remote;
        boolean pending;
        long idleUntil = Long.MAX_VALUE;
        boolean bindAttempted; // Main thread only.

        Connection(int generation, IBinder manager) {
            this.manager = manager;
            args = new Shizuku.UserServiceArgs(new ComponentName("org.lgxmb.wallpaper",
                    PlaybackSessionService.class.getName()))
                    // A late callback from a retiring binding must never connect its successor.
                    .tag("waves-playback-" + Process.myPid() + "-" + generation)
                    .processNameSuffix("playback")
                    .daemon(false);
        }

        boolean managerAlive() {
            return manager == Shizuku.getBinder() && manager.isBinderAlive();
        }

        void open() {
            synchronized (LOCK) {
                if (current != this) return;
            }
            if (!managerAlive() || !isAuthorized()) {
                fail();
                return;
            }
            try {
                bindAttempted = true;
                Shizuku.bindUserService(args, this);
                MAIN.postDelayed(timeout, BIND_TIMEOUT_MS);
            } catch (RuntimeException unavailable) {
                fail();
            }
        }

        void close() {
            MAIN.removeCallbacks(timeout);
            if (!bindAttempted) return;
            if (!managerAlive()) {
                stopRemote(remote);
                return;
            }
            try {
                Shizuku.unbindUserService(args, this, true);
            } catch (RuntimeException unavailable) {
                stopRemote(remote);
            }
            try {
                Shizuku.unbindUserService(args, this, false); // Also release the SDK's local callback.
            } catch (RuntimeException unavailable) {
                // The SDK releases clients on binder death.
            }
        }

        void requestLocked() {
            if (!enabled || remote == null || pending || !result.canRequest(SystemClock.elapsedRealtime())) return;
            pending = true;
            WORKER.execute(lookup);
        }

        void resolve() {
            IPlaybackSessionService service;
            long revision;
            synchronized (LOCK) {
                if (current != this) return;
                if (!enabled) {
                    pending = false;
                    return;
                }
                service = remote;
                revision = result.revision();
            }
            if (!managerAlive() || !isAuthorized()) {
                fail();
                return;
            }
            try {
                int found = service.findSession(USER_ID);
                synchronized (LOCK) {
                    if (current != this) return;
                    pending = false;
                    if (!enabled) return;
                    if (!managerAlive()) discardLocked(this);
                    else if (!result.complete(revision, found, SystemClock.elapsedRealtime())) requestLocked();
                    else if (found > 0) lastRouteNeededSession = true;
                }
            } catch (RemoteException | RuntimeException unavailable) {
                fail();
            }
        }

        void closeIfIdle() {
            synchronized (LOCK) {
                if (!enabled && SystemClock.elapsedRealtime() >= idleUntil) discardLocked(this);
            }
        }

        void fail() {
            synchronized (LOCK) {
                if (current != this) return;
                retryAt = SystemClock.elapsedRealtime() + RETRY_MS;
                discardLocked(this);
            }
        }

        @Override public void onServiceConnected(ComponentName component, IBinder service) {
            IPlaybackSessionService connected = IPlaybackSessionService.Stub.asInterface(service);
            synchronized (LOCK) {
                if (current == this && enabled && managerAlive()) {
                    MAIN.removeCallbacks(timeout);
                    remote = connected;
                    requestLocked();
                    return;
                }
            }
            stopRemote(connected);
        }

        @Override public void onServiceDisconnected(ComponentName component) {
            fail();
        }
    }

    private static void stopRemote(IPlaybackSessionService remote) {
        if (remote == null) return;
        try {
            remote.destroy();
        } catch (RemoteException | RuntimeException unavailable) {
            // The service may have already stopped.
        }
    }
}
