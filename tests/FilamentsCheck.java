// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

public final class FilamentsCheck {
    public static void main(String[] args) {
        assert FilamentsRenderer.extraSegments(3840, 2160) == 0;
        assert FilamentsRenderer.extraSegments(1920, 1200) == 0;
        assert FilamentsRenderer.extraSegments(1080, 1920) == 0;
        assert FilamentsRenderer.subdivisions(2160) >= 3 : "Faceted crests at 4K";
        assert FilamentsRenderer.subdivisions(900) < FilamentsRenderer.subdivisions(2560);
        for (int scale : new int[]{50, 75, 100}) {
            int width = 6720 * scale / 100, height = 2560 * scale / 100;
            int extra = FilamentsRenderer.extraSegments(width, height);
            assert extra == 31 : "Extend each half of a 16:9 strand to the side display";
            assert FilamentsRenderer.extraSegments(height, width) == extra;
            double step = height / 72.0;
            assert (64 + extra) * step >= width / 2.0 : "A strand stops inside the frame";
            assert (63 + extra) * step < width / 2.0 : "Unnecessary offscreen segments";
        }
        MusicBands expected = notes(60);
        assert expected.bass > .3f && expected.mids > .3f && expected.highs > .3f;
        for (int fps : new int[]{30, 90, 120, 144}) {
            MusicBands actual = notes(fps);
            assert actual.bass == expected.bass && actual.mids == expected.mids && actual.highs == expected.highs
                    : "A transient changed strength at " + fps + " Hz";
        }
        MusicSnapshots history = new MusicSnapshots();
        float[] packet = new float[MusicBands.CANYON_LEVELS];
        packet[64] = 1.75f;
        history.record(4_000_000L, packet);
        MusicBands partial = new MusicBands();
        partial.advanceFilaments(history, 0, 8_000_000L);
        assert partial.bass > 0 && partial.bass < .2f : "The intermediate frame should already respond";
        float beforePause = partial.bass;
        partial.advanceFilaments(history, 8_000_000L, 1_000_000_000L);
        assert Math.abs(partial.bass - beforePause * Math.exp(-.1 / .28)) < 1e-6
                : "A long pause replayed a partial tick";

        MusicBands held = new MusicBands();
        held.advanceFilaments(history, 0, 16_666_667L);
        float attack = held.bass;
        held.advanceFilaments(history, 16_666_667L, 25_000_000L);
        assert held.bass == attack : "A held peak caused a second attack before the next packet";
        packet[64] = 0;
        history.record(30_000_000L, packet);
        held.advanceFilaments(history, 25_000_000L, 33_333_333L);
        assert held.bass < attack : "The first quiet tick should start the release";

        for (int fps : new int[]{60, 90, 120, 144}) {
            sustainedNote(fps, 10_000_000L, 401_000_000L);
            sustainedNote(fps, 16_000_000L, 401_000_000L);
            sustainedNote(fps, 16_000_000L, 49_000_000L);
        }
        mixedPeaks();
    }

    // The quiet packet arrives just after tick 24 or just before the end of tick 3.
    private static void sustainedNote(int fps, long intervalNs, long quietNs) {
        MusicBands levels = new MusicBands();
        MusicSnapshots history = new MusicSnapshots();
        float[] packet = new float[MusicBands.CANYON_LEVELS];
        long previous = 0, next = 1_000_000L;
        for (int frame = 1; frame <= fps; frame++) {
            long now = Math.round(frame * 1e9 / fps);
            while (next <= now) {
                packet[64] = next < quietNs ? 1.75f : 0;
                history.record(next, packet);
                next += intervalNs;
            }
            float last = levels.bass;
            levels.advanceFilaments(history, previous, now);
            double attack = 1 - Math.exp(-Math.min(now, quietNs) / 55_000_000.0);
            double release = Math.exp(-Math.max(0, now - quietNs) / 280_000_000.0);
            assert Math.abs(levels.bass - attack * release) < 1e-6
                    : "Bass timing at " + fps + " Hz, interval " + intervalNs + " ns, frame " + frame;
            if (now <= quietNs) assert levels.bass > last : "Repeated attack frame";
            if (previous >= quietNs) assert levels.bass < last : "Release stopped or reversed";
            previous = now;
        }
    }

    private static void mixedPeaks() {
        MusicBands levels = new MusicBands();
        MusicSnapshots history = new MusicSnapshots();
        float[] packet = new float[MusicBands.CANYON_LEVELS];
        packet[64] = .875f;
        history.record(1_000_000L, packet);
        packet[64] = packet[72] = 1.75f;
        history.record(12_000_000L, packet);
        levels.advanceFilaments(history, 0, 16_666_667L);
        float peak = levels.bass;
        levels.advanceFilaments(history, 16_666_667L, 25_000_000L);
        double expected = peak + (.5 - peak) * (1 - Math.exp(-8_333_333 / 55_000_000.0));
        assert Math.abs(levels.bass - expected) < 1e-6 : "Only the sustained part should keep rising";
        assert levels.mids == peak : "Sustained bass replayed a single midrange peak";
    }

    // Independent 10 ms packets, with one short note per band every 100 ms.
    private static MusicBands notes(int fps) {
        MusicBands levels = new MusicBands();
        MusicSnapshots history = new MusicSnapshots();
        float[] packet = new float[MusicBands.CANYON_LEVELS];
        long previous = 0;
        int next = 1;
        for (int frame = 1; frame <= fps; frame++) {
            long now = Math.round(frame * 1e9 / fps);
            while (next * 10_000_000L <= now) {
                packet[64] = next % 10 == 1 ? 1.75f : 0;
                packet[72] = next % 10 == 5 ? 1.75f : 0;
                packet[96] = next % 10 == 8 ? 1.75f : 0;
                history.record(next * 10_000_000L, packet);
                next++;
            }
            levels.advanceFilaments(history, previous, now);
            previous = now;
        }
        return levels;
    }
}
