// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

/** Wait for a sustained flat mix and limit privileged session rechecks. */
final class PlaybackSessionFallback {
    static final int RECHECKING_SESSION = -1;
    private static final long FLAT_MIX_MS = 750;
    private static final long LOOKUP_INTERVAL_MS = 1500;
    private long flatSince = -1, nextLookup;
    private boolean resuming;

    void reset() {
        flatSince = -1;
        nextLookup = 0;
        resuming = false;
    }

    void resume() { resuming = true; }

    void mixRead(boolean signal, long now) {
        if (signal) reset();
        else if (flatSince < 0) flatSince = now;
    }

    boolean shouldLookup(int session, long now) {
        if (now < nextLookup
                || (session == 0 && (flatSince < 0 || (!resuming && now - flatSince < FLAT_MIX_MS)))) return false;
        resuming = false;
        nextLookup = now + LOOKUP_INTERVAL_MS;
        return true;
    }

    static boolean hasSignal(byte[] samples) {
        int low = 255, high = 0;
        for (byte sample : samples) {
            int value = sample & 255;
            low = Math.min(low, value);
            high = Math.max(high, value);
            if (high - low > 2) return true;
        }
        return false;
    }

    static final class Lookup {
        private static final long SESSION_LEASE_MS = 2_000;
        private static final long EMPTY_RETRY_MS = 8_000;
        private long revision, expiresAt, retryAt;
        private int session;
        private boolean verified;

        long revision() {
            return revision;
        }

        boolean wasVerified() { return verified; }

        boolean canRequest(long now) {
            return now >= retryAt;
        }

        int session(long now) {
            return now < expiresAt ? session : 0;
        }

        void invalidate(long now) {
            revision++;
            retryAt = 0;
            int previous = session(now);
            // Repeated changes cannot extend an existing recheck.
            if (previous > 0) expiresAt = now + SESSION_LEASE_MS;
            session = previous == 0 ? 0 : RECHECKING_SESSION;
        }

        void clear() {
            revision++;
            session = 0;
            expiresAt = retryAt = 0;
        }

        boolean complete(long completedRevision, int found, long now) {
            if (completedRevision != revision) return false;
            session = Math.max(0, found);
            verified |= session > 0;
            expiresAt = session > 0 ? now + SESSION_LEASE_MS : 0;
            retryAt = session == 0 ? now + EMPTY_RETRY_MS : 0;
            return true;
        }
    }
}
