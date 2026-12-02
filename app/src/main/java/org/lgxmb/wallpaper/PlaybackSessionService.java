// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioPlaybackConfiguration;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.SystemClock;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import androidx.annotation.Keep;
import androidx.annotation.RequiresApi;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Shizuku runs this service outside the app. It returns only a verified session ID. */
@Keep
public final class PlaybackSessionService extends IPlaybackSessionService.Stub {
    private static final int UID_RANGE = 100_000;
    private static final int MAX_DUMP_BYTES = 512 * 1024;
    private static final int DUMP_TIMEOUT_MS = 2_000;
    // A timed-out Binder call can keep running. Never queue another dump behind it.
    private static final ThreadPoolExecutor DUMP_WORKER = new ThreadPoolExecutor(0, 1, 5, TimeUnit.SECONDS,
            new SynchronousQueue<>(), task -> new Thread(task, "Waves policy lookup"));
    private final AtomicBoolean lookingUp = new AtomicBoolean();
    private final int appUid;

    public PlaybackSessionService() {
        appUid = -1;
    }

    public PlaybackSessionService(Context context) {
        appUid = context.getApplicationInfo().uid;
    }

    @Override
    public int findSession(int userId) {
        int callerUid = Binder.getCallingUid();
        if (callerUid != appUid || callerUid / UID_RANGE != userId
                || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !lookingUp.compareAndSet(false, true)) {
            return 0;
        }
        long identity = Binder.clearCallingIdentity();
        try {
            return findEligibleSession(userId);
        } catch (Exception | LinkageError unavailable) {
            return 0;
        } finally {
            Binder.restoreCallingIdentity(identity);
            lookingUp.set(false);
        }
    }

    @Override
    public void destroy() {
        int callerUid = Binder.getCallingUid();
        if (callerUid == appUid || callerUid == Process.myUid()) System.exit(0);
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private static int findEligibleSession(int userId) throws Exception {
        Class<?> serviceManager = Class.forName("android.os.ServiceManager");
        Method getService = serviceManager.getMethod("getService", String.class);
        IBinder audioBinder = (IBinder) getService.invoke(null, "audio");
        Class<?> audioStub = Class.forName("android.media.IAudioService$Stub");
        Object audio = audioStub.getMethod("asInterface", IBinder.class).invoke(null, audioBinder);
        Method playerList = Class.forName("android.media.IAudioService").getMethod("getActivePlaybackConfigurations");
        Method getSessionId = AudioPlaybackConfiguration.class.getMethod("getSessionId");
        Method getClientUid = AudioPlaybackConfiguration.class.getMethod("getClientUid");
        Method isActive = AudioPlaybackConfiguration.class.getMethod("isActive");

        Session session = eligiblePlayer(playerList, audio, isActive, getClientUid, getSessionId, userId);
        if (session == null) return 0;
        IBinder policy = (IBinder) getService.invoke(null, "media.audio_policy");
        if (policy == null || !PlaybackSessionPolicy.permits(readPolicy(policy), session.uid(), session.id())) return 0;
        // A player can stop or change its policy while the native route is being inspected.
        return session.equals(eligiblePlayer(playerList, audio, isActive, getClientUid, getSessionId, userId))
                ? session.id() : 0;
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private static Session eligiblePlayer(Method playerList, Object audio, Method isActive,
            Method getClientUid, Method getSessionId, int userId) throws ReflectiveOperationException {
        Session result = null;
        for (Object item : (List<?>) playerList.invoke(audio)) {
            AudioPlaybackConfiguration player = (AudioPlaybackConfiguration) item;
            AudioAttributes attributes = player.getAudioAttributes();
            if (attributes.getUsage() != AudioAttributes.USAGE_MEDIA || !(Boolean) isActive.invoke(player)) continue;
            int uid = (Integer) getClientUid.invoke(player);
            int sessionId = (Integer) getSessionId.invoke(player);
            if (result != null || uid < 0 || uid / UID_RANGE != userId || sessionId <= 0
                    || attributes.getAllowedCapturePolicy() != AudioAttributes.ALLOW_CAPTURE_BY_ALL) return null;
            result = new Session(uid, sessionId);
        }
        return result;
    }

    private static String readPolicy(IBinder policy) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + DUMP_TIMEOUT_MS;
        ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
        try (ParcelFileDescriptor input = pipe[0]) {
            Future<?> writer;
            try {
                writer = DUMP_WORKER.submit(() -> {
                    try (ParcelFileDescriptor output = pipe[1]) {
                        // On Pixel, an asynchronous dump runs at audio priority and can stall rendering.
                        Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT);
                        policy.dump(output.getFileDescriptor(), new String[0]);
                    }
                    return null;
                });
            } catch (RuntimeException | Error failure) {
                pipe[1].close(); // The worker never took ownership.
                throw failure;
            }
            StructPollfd poll = new StructPollfd();
            poll.fd = input.getFileDescriptor();
            poll.events = (short) OsConstants.POLLIN;
            StructPollfd[] descriptors = {poll};
            ByteArrayOutputStream dump = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (;;) {
                long remaining = deadline - SystemClock.elapsedRealtime();
                if (remaining <= 0 || Os.poll(descriptors, (int) remaining) == 0) return "";
                int count = Os.read(poll.fd, buffer, 0, buffer.length);
                if (count == 0) {
                    // A failed transaction can leave a well-formed but incomplete dump in the pipe.
                    writer.get(Math.max(0, deadline - SystemClock.elapsedRealtime()), TimeUnit.MILLISECONDS);
                    return new String(dump.toByteArray(), StandardCharsets.UTF_8);
                }
                if (dump.size() + count > MAX_DUMP_BYTES) return "";
                dump.write(buffer, 0, count);
            }
        }
    }

    private record Session(int uid, int id) {}
}
