/* LG-XMB, 2026. SPDX-License-Identifier: GPL-3.0-or-later */
package org.lgxmb.wallpaper;

/** Screen-space camera pan, accepted page changes and a brief speed pulse. */
final class ScrollMotion {
    private static final int NO_NAVIGATION = 4;
    private float target = .5f, position = .5f, filteredOffset = .5f, pulse;
    private final PageAxis horizontal = new PageAxis(), vertical = new PageAxis();
    private boolean initialized;

    private static final class PageAxis {
        float pageStep;
        int acceptedPage, pending;

        void update(float offset, float step) {
            if (!Float.isFinite(offset)) return;
            float pagePosition = Math.max(0, Math.min(1, offset)) / step;
            if (!(step > 0 && step <= 1) || !Float.isFinite(pagePosition)) {
                reset();
                return;
            }
            if (step != pageStep) {
                pageStep = step;
                acceptedPage = Math.round(pagePosition);
                pending = 0;
                return;
            }
            // The 0.1-page dead band also applies if coalescing skips an intermediate page.
            int nextPage = acceptedPage;
            if (pagePosition > acceptedPage + .6f) nextPage = (int) Math.floor(pagePosition + .4f);
            else if (pagePosition < acceptedPage - .6f) nextPage = (int) Math.ceil(pagePosition - .4f);
            if (nextPage != acceptedPage) {
                pending = Integer.compare(nextPage, acceptedPage);
                acceptedPage = nextPage;
            }
        }

        void reset() { pageStep = 0; pending = 0; }
    }

    void setOffsets(float x, float y, float xStep, float yStep) {
        if (Float.isFinite(x)) {
            target = Math.max(0, Math.min(1, x));
            if (!initialized) {
                initialized = true;
                position = filteredOffset = target;
            }
        }
        horizontal.update(x, xStep);
        vertical.update(y, yStep);
    }

    int consumeNavigationDirection() {
        // Firmware consumes one direction per update. Prefer horizontal on a diagonal page change.
        int direction = NO_NAVIGATION;
        if (horizontal.pending != 0) direction = horizontal.pending > 0 ? 1 : 0;
        else if (vertical.pending != 0) direction = vertical.pending > 0 ? 3 : 2;
        horizontal.pending = vertical.pending = 0;
        return direction;
    }

    void reset() {
        position = filteredOffset = target;
        pulse = 0;
        horizontal.reset();
        vertical.reset();
    }

    void advance(float seconds) {
        if (!(seconds > 0) || !Float.isFinite(seconds)) return;
        float dt = Math.min(.1f, seconds);
        // The launcher already animates offsets; only the extra motion pulse needs smoothing.
        position = target;
        if (filteredOffset == target && pulse == 0) return;
        float previous = filteredOffset;
        filteredOffset += (target - filteredOffset) * (1 - (float) Math.exp(-14 * dt));
        if (Math.abs(target - filteredOffset) < .0001f) filteredOffset = target;
        float velocity = Math.abs(filteredOffset - previous) / dt;
        float desiredPulse = Math.min(.45f, velocity * .18f);
        pulse += (desiredPulse - pulse) * (1 - (float) Math.exp(-10 * dt));
        if (pulse < .0001f) pulse = 0;
    }

    float pan(float aspectCorrection, boolean enabled, float distance) {
        // Keep the left page at the scene's left edge; distance changes travel,
        // not the starting view, so a gentle pan still reveals that side.
        return enabled ? (1 - 2 * position * distance) * Math.max(0, aspectCorrection - 1) : 0;
    }

    float speed(float strength) {
        return 1 + pulse * strength;
    }
}
