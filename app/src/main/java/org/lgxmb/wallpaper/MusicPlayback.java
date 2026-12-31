// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import java.util.List;

/** Observe local playback while a wallpaper or dream is visible. Call on the supplied handler. */
final class MusicPlayback {
    private static final String TAG = "XMBWallpaper";
    private static final int RETRY_MS = 2_000;
    private final AudioManager audio;
    private final Handler handler;
    private final Runnable onPlayersChanged;
    private final Runnable retry = () -> refresh(true);
    private AudioManager.AudioPlaybackCallback callback;
    private boolean listening, playing, mediaPlaying;
    private long quietSince, mediaQuietSince;

    MusicPlayback(Context context, Handler handler, Runnable onPlayersChanged) {
        audio = context.getSystemService(AudioManager.class);
        this.handler = handler;
        this.onPlayersChanged = onPlayersChanged;
    }

    void setListening(boolean enabled) {
        if (enabled == listening) return;
        listening = enabled;
        if (audio == null) return;
        if (!enabled) {
            handler.removeCallbacks(retry);
            AudioManager.AudioPlaybackCallback previous = callback;
            callback = null;
            if (previous != null) unregister(previous);
            playing = mediaPlaying = false;
            return;
        }
        quietSince = mediaQuietSince = SystemClock.elapsedRealtime();
        refresh(false);
    }

    private void refresh(boolean retrying) {
        if (!listening) return;
        // A failed snapshot can leave a valid callback registered. Keep that
        // callback while retrying the query for an uninterrupted track.
        if (callback == null && !register()) {
            handler.postDelayed(retry, RETRY_MS);
            return;
        }
        // Register before querying so a player starting or stopping here is observed.
        update(null, retrying);
    }

    private boolean register() {
        callback = new AudioManager.AudioPlaybackCallback() {
            @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
                if (callback != this) return;
                update(configs, true);
            }
        };
        try {
            audio.registerAudioPlaybackCallback(callback, handler);
            return true;
        } catch (RuntimeException unavailable) {
            Log.w(TAG, "Audio playback updates unavailable", unavailable);
            AudioManager.AudioPlaybackCallback failed = callback;
            callback = null;
            unregister(failed);
            return false;
        }
    }

    private void unregister(AudioManager.AudioPlaybackCallback previous) {
        try {
            audio.unregisterAudioPlaybackCallback(previous);
        } catch (RuntimeException unavailable) {
            Log.w(TAG, "Could not unregister audio playback updates", unavailable);
        }
    }

    private void update(List<AudioPlaybackConfiguration> reported, boolean notify) {
        handler.removeCallbacks(retry);
        // A callback already in the queue may predate our initial snapshot.
        // Use its list only when the audio service cannot provide a fresh one.
        try {
            reported = audio.getActivePlaybackConfigurations();
        } catch (RuntimeException unavailable) {
            Log.w(TAG, "Could not query active audio players", unavailable);
        }
        if (reported == null) {
            handler.postDelayed(retry, RETRY_MS);
            return;
        }
        boolean music = false, media = false;
        for (AudioPlaybackConfiguration player : reported) {
            AudioAttributes attributes = player.getAudioAttributes();
            int usage = attributes.getUsage(), content = attributes.getContentType();
            music |= isMusic(usage, content);
            media |= isPlaybackMedia(usage, content);
        }
        if (playing && !music) quietSince = SystemClock.elapsedRealtime();
        if (mediaPlaying && !media) mediaQuietSince = SystemClock.elapsedRealtime();
        playing = music;
        mediaPlaying = media;
        if (notify) onPlayersChanged.run();
    }

    static boolean isMusic(int usage, int content) {
        if (usage == AudioAttributes.USAGE_MEDIA) {
            // Players often leave the content type unset when using the media stream.
            return content == AudioAttributes.CONTENT_TYPE_MUSIC || content == AudioAttributes.CONTENT_TYPE_UNKNOWN;
        }
        return usage == AudioAttributes.USAGE_UNKNOWN && content == AudioAttributes.CONTENT_TYPE_MUSIC;
    }

    static boolean isPlaybackMedia(int usage, int content) {
        return usage == AudioAttributes.USAGE_MEDIA || usage == AudioAttributes.USAGE_GAME
                || isMusic(usage, content);
    }

    int mode(int selected, int previous, boolean includeMedia) {
        if (!listening) return WallpaperSettings.MUSIC_OFF;
        long since = includeMedia ? mediaQuietSince : quietSince;
        return playbackMode(selected, previous, isPlaying(includeMedia), SystemClock.elapsedRealtime() - since);
    }

    boolean isPlaying(boolean includeMedia) {
        return includeMedia ? mediaPlaying : playing;
    }

    static boolean needsPlayback(int selected, boolean manual, int visibleSpectrum) {
        return visibleSpectrum != WallpaperSettings.MUSIC_OFF
                || (manual ? WallpaperSettings.usesSpectrum(selected) : selected != WallpaperSettings.MUSIC_OFF);
    }

    static int spectrumMode(int playingMode, int visibleSpectrum) {
        return WallpaperSettings.usesSpectrum(playingMode) ? playingMode : visibleSpectrum;
    }

    static int spectrumMode(int playingMode, int visibleSpectrum, boolean audible, boolean capturing) {
        if (audible) return spectrumMode(playingMode, visibleSpectrum);
        // A retained visualizer may bridge a short player gap. Only retain a reader
        // already in use, never open one on a silent return from full screen.
        return capturing && WallpaperSettings.usesSpectrum(playingMode) ? playingMode : WallpaperSettings.MUSIC_OFF;
    }

    static int playbackMode(int selected, int previous, boolean playing, long quietMs) {
        if (selected == WallpaperSettings.MUSIC_OFF || playing) return selected;
        // Keep a playing scene through a brief player gap or a new surface's first snapshot.
        return quietMs < 250 ? previous : WallpaperSettings.MUSIC_OFF;
    }
}
