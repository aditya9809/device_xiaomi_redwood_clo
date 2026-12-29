// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

/** Statistics for one continuous gesture, without storing coordinates. */
final class MotionSession {
    private long start, end, previous, moving;
    private int intervals;
    int peakTouches, frames, overBudget, missing;
    long longest;
    boolean active;

    void begin(long time) {
        start = previous = time;
        end = Long.MAX_VALUE;
        moving = longest = 0;
        peakTouches = frames = overBudget = missing = intervals = 0;
        active = true;
    }

    void sample(long time) {
        if (!active || time <= previous) return;
        long delta = time - previous;
        previous = time;
        // A stationary finger may generate no events. Exclude long gaps.
        if (delta <= 100_000_000L) {
            intervals++;
            moving += delta;
        }
    }

    double rate() {
        return moving >= 250_000_000L ? intervals * 1e9 / moving : Double.NaN;
    }

    void finish(long time) {
        active = false;
        end = time;
    }

    void frame(long vsync, long duration, long budget, int dropped) {
        if (vsync <= 0 || vsync < start || vsync > end) return;
        missing += dropped;
        if (duration <= 0 || budget <= 0) return;
        frames++;
        if (duration > budget) overBudget++;
        longest = Math.max(longest, duration);
    }
}
