// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.util.Log;
import androidx.core.content.IntentCompat;

/** Holds user-approved playback access across wallpaper and full-screen handoffs. */
public final class PlaybackCaptureService extends Service {
    static final String ACTION_STATE_CHANGED = "org.lgxmb.wallpaper.PLAYBACK_CAPTURE_CHANGED";
    static final String EXTRA_ERROR = "error";
    private static final String ACTION_STOP = "org.lgxmb.wallpaper.STOP_PLAYBACK_CAPTURE";
    private static final String EXTRA_CONSENT = "consent";
    private static final String CHANNEL = "playback_capture";

    private static volatile MediaProjection active;
    private MediaProjection session;
    private final MediaProjection.Callback callback = new MediaProjection.Callback() {
        @Override public void onStop() { stopSelf(); }
    };

    static void start(Context context, int resultCode, Intent data) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || resultCode != Activity.RESULT_OK || data == null) {
            throw new IllegalArgumentException("Playback capture consent is required");
        }
        if (isActive()) return;
        context.startForegroundService(new Intent(context, PlaybackCaptureService.class)
                .putExtra(EXTRA_CONSENT, data));
    }

    static void stop(Context context) {
        context.stopService(new Intent(context, PlaybackCaptureService.class));
    }

    static MediaProjection projection() { return active; }

    static boolean isActive() { return active != null; }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || ACTION_STOP.equals(intent.getAction())
                || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (session != null) return START_NOT_STICKY;
        try {
            startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            Intent data = IntentCompat.getParcelableExtra(intent, EXTRA_CONSENT, Intent.class);
            if (data == null) throw new IllegalArgumentException("Missing playback capture consent");
            MediaProjectionManager manager = getSystemService(MediaProjectionManager.class);
            session = manager.getMediaProjection(Activity.RESULT_OK, data);
            if (session == null) throw new IllegalStateException("Playback capture consent expired");
            session.registerCallback(callback, new Handler(getMainLooper()));
            active = session;
            CanyonAudio.refreshSource();
            reportState(false);
        } catch (RuntimeException error) {
            Log.w("PlaybackCapture", "Could not start playback capture", error);
            reportState(true);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        if (session != null) {
            if (active == session) {
                active = null;
                CanyonAudio.refreshSource();
                reportState(false);
            }
            session.unregisterCallback(callback);
            try {
                session.stop();
            } catch (RuntimeException error) {
                Log.w("PlaybackCapture", "Could not close playback capture", error);
            }
            session = null;
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    private void reportState(boolean error) {
        sendBroadcast(new Intent(ACTION_STATE_CHANGED).setPackage(getPackageName()).putExtra(EXTRA_ERROR, error));
    }

    private Notification notification() {
        NotificationManager notifications = getSystemService(NotificationManager.class);
        String title = getString(R.string.playback_capture_notification_title);
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL, title,
                NotificationManager.IMPORTANCE_LOW));
        Intent stop = new Intent(this, PlaybackCaptureService.class).setAction(ACTION_STOP);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_visualizer_tile)
                .setContentTitle(title)
                .setContentText(getText(R.string.playback_capture_notification_text))
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, getText(R.string.playback_capture_notification_stop),
                        PendingIntent.getService(this, 0, stop, PendingIntent.FLAG_IMMUTABLE)).build())
                .build();
    }
}
