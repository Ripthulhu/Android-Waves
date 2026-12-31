package org.lgxmb.wallpaper;

import static android.media.AudioAttributes.*;

public final class MusicPlaybackCheck {
    public static void main(String[] args) {
        assert MusicPlayback.isMusic(USAGE_MEDIA, CONTENT_TYPE_MUSIC);
        assert MusicPlayback.isMusic(USAGE_MEDIA, CONTENT_TYPE_UNKNOWN);
        assert MusicPlayback.isMusic(USAGE_UNKNOWN, CONTENT_TYPE_MUSIC);
        assert !MusicPlayback.isMusic(USAGE_UNKNOWN, CONTENT_TYPE_UNKNOWN);
        for (int content : new int[]{CONTENT_TYPE_MOVIE, CONTENT_TYPE_SPEECH, CONTENT_TYPE_SONIFICATION})
            assert !MusicPlayback.isMusic(USAGE_MEDIA, content);
        for (int usage : new int[]{USAGE_ALARM, USAGE_NOTIFICATION, USAGE_NOTIFICATION_RINGTONE,
                USAGE_VOICE_COMMUNICATION, USAGE_ASSISTANCE_SONIFICATION, USAGE_GAME})
            assert !MusicPlayback.isMusic(usage, CONTENT_TYPE_MUSIC);
        assert MusicPlayback.isPlaybackMedia(USAGE_MEDIA, CONTENT_TYPE_MOVIE);
        assert MusicPlayback.isPlaybackMedia(USAGE_MEDIA, CONTENT_TYPE_SPEECH);
        assert MusicPlayback.isPlaybackMedia(USAGE_GAME, CONTENT_TYPE_UNKNOWN);
        assert !MusicPlayback.isPlaybackMedia(USAGE_NOTIFICATION, CONTENT_TYPE_MUSIC);
        assert !MusicPlayback.isPlaybackMedia(USAGE_VOICE_COMMUNICATION, CONTENT_TYPE_SPEECH);
        int off = WallpaperSettings.MUSIC_OFF, canyon = WallpaperSettings.MUSIC_CANYON;
        // A media player can keep a non-reactive scene visible without keeping the audio capture open.
        boolean media = MusicPlayback.isPlaybackMedia(USAGE_MEDIA, CONTENT_TYPE_MOVIE);
        for (int target : new int[]{WallpaperSettings.MUSIC_GAIA, WallpaperSettings.MUSIC_WAVE}) {
            assert MusicPlayback.playbackMode(target, canyon, media, 1000) == target;
            assert MusicPlayback.spectrumMode(target, off, media, false) == off;
        }
        for (int mode : WallpaperSettings.MUSIC_MODES) {
            assert MusicPlayback.needsPlayback(mode, false, off) == (mode != off);
            assert MusicPlayback.needsPlayback(mode, true, off) == (mode != off
                    && mode != WallpaperSettings.MUSIC_WAVE && mode != WallpaperSettings.MUSIC_GAIA);
            if (WallpaperSettings.usesSpectrum(mode)) {
                for (int target : new int[]{off, WallpaperSettings.MUSIC_WAVE, WallpaperSettings.MUSIC_GAIA}) {
                    assert MusicPlayback.needsPlayback(target, true, mode);
                    assert MusicPlayback.needsPlayback(target, false, mode);
                    assert MusicPlayback.spectrumMode(target, mode) == mode; // Room mic during a fade.
                    for (boolean capturing : new boolean[]{true, false}) {
                        assert MusicPlayback.spectrumMode(target, mode, true, capturing) == mode;
                        assert MusicPlayback.spectrumMode(target, mode, false, capturing) == off;
                        assert MusicPlayback.spectrumMode(target, off, true, capturing) == off;
                    }
                }
                assert MusicPlayback.spectrumMode(mode, off) == mode;
                assert MusicPlayback.spectrumMode(mode, off, true, false) == mode;
                // Inherit the full-screen scene on a quiet Home screen, or bridge
                // a gap in playback with the same reader until grace expires.
                for (int quietMs : new int[]{0, 100, 249, 250}) {
                    int retained = MusicPlayback.playbackMode(mode, mode, false, quietMs);
                    assert MusicPlayback.spectrumMode(retained, mode, false, false) == off;
                    assert MusicPlayback.spectrumMode(retained, mode, false, true) == (quietMs < 250 ? mode : off);
                    assert MusicPlayback.spectrumMode(retained, mode, true, false) == mode;
                }
            }
        }
        assert MusicPlayback.playbackMode(canyon, off, false, 0) == off;
        assert MusicPlayback.playbackMode(canyon, canyon, false, 0) == canyon;
        assert MusicPlayback.playbackMode(canyon, canyon, false, 249) == canyon;
        assert MusicPlayback.playbackMode(canyon, canyon, false, 250) == off;
        assert MusicPlayback.playbackMode(canyon, off, true, 1000) == canyon;
        assert MusicPlayback.playbackMode(canyon, WallpaperSettings.MUSIC_WAVE, true, 0) == canyon;
        assert MusicPlayback.playbackMode(off, canyon, true, 0) == off;
        System.out.println("Music playback classification and surface handoff passed");
    }
}
