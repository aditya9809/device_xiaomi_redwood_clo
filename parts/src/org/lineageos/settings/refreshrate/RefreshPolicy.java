// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings.refreshrate;

import java.util.Map;
import java.util.TreeMap;
import java.util.SortedSet;

/** Device profile storage and rate transitions, independent of Android services. */
final class RefreshPolicy {
    private static final String[] PREFIX = {"refresh.medium", "refresh.high=", "refresh.extreme="};
    private static final int[] HZ = {0, 60, 90, 120};
    private final Map<String, Integer> profiles = new TreeMap<>();

    RefreshPolicy(String saved) {
        if (saved == null) return;
        String[] groups = saved.split(":", -1);
        for (int i = 0; i < Math.min(groups.length, PREFIX.length); i++) {
            if (!groups[i].startsWith(PREFIX[i])) continue;
            for (String pkg : groups[i].substring(PREFIX[i].length()).split(",")) {
                if (!pkg.isEmpty()) profiles.put(pkg, i + 1);
            }
        }
    }

    static boolean supports(int state, SortedSet<Integer> rates) {
        return state == 0 || (state > 0 && state < HZ.length && rates.contains(HZ[state]));
    }

    boolean isEmpty() { return profiles.isEmpty(); }
    int state(String pkg) { return profiles.getOrDefault(pkg, 0); }
    int peak(String pkg) { return HZ[state(pkg)]; }

    void set(String pkg, int mode) {
        if (mode == 0) profiles.remove(pkg);
        else if (mode > 0 && mode < HZ.length) profiles.put(pkg, mode);
    }

    String encode() {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < PREFIX.length; i++) {
            if (i > 0) out.append(':');
            out.append(PREFIX[i]);
            for (Map.Entry<String, Integer> entry : profiles.entrySet()) {
                if (entry.getValue() == i + 1) out.append(entry.getKey()).append(',');
            }
        }
        return out.toString();
    }

    // Delay only a new cap that would lower the current ceiling during launch.
    // Repeated focus/stack notifications must not restart the deadline.
    static final class Downshift {
        private static final long LAUNCH_MS = 433;
        private String owner;
        private int rate;
        private long deadline;

        long waitMs(String pkg, int hz, float currentPeak, long now, float scale) {
            if (pkg == null || hz <= 0 || (currentPeak > 0 && hz >= currentPeak)
                    || !Float.isFinite(scale) || scale <= 0) {
                clear();
                return 0;
            }
            if (!pkg.equals(owner) || hz != rate) {
                owner = pkg;
                rate = hz;
                deadline = now + Math.round(LAUNCH_MS * Math.min(1f, scale));
            }
            return Math.max(0L, deadline - now);
        }

        void clear() { owner = null; }
    }

    static final class Range {
        final float min;
        final float peak;

        final boolean defaultMin;
        final boolean defaultPeak;

        Range(float min, float peak) {
            this(min, peak, false, false);
        }

        Range(float min, float peak, boolean defaultMin, boolean defaultPeak) {
            this.min = min;
            this.peak = peak;
            this.defaultMin = defaultMin;
            this.defaultPeak = defaultPeak;
        }

        boolean matches(Range other) {
            return min == other.min && peak == other.peak && defaultMin == other.defaultMin
                    && defaultPeak == other.defaultPeak;
        }

        // A zero peak means uncapped. Infinity requests the highest supported rate.
        private float ceiling() {
            return peak == 0 ? Float.POSITIVE_INFINITY : peak;
        }

        Range override(int hz) {
            if (hz == 0) return this;
            return new Range(Math.min(min, hz), hz, defaultMin && min <= hz,
                    defaultPeak && peak == hz);
        }

        // Adaptive -> highest fixed -> lower fixed modes -> adaptive.
        Range next(SortedSet<Integer> rates) {
            if (rates.isEmpty()) return this;
            int hz = rates.last();
            if (min == peak) {
                SortedSet<Integer> lower = rates.headSet(Math.round(peak));
                if (lower.isEmpty()) return new Range(rates.first(), hz);
                hz = lower.last();
            }
            return new Range(hz, hz);
        }

        void transitionTo(Range target, Writer writer) {
            // Raise the ceiling first when increasing, lower the floor first when decreasing.
            boolean changePeak = peak != target.peak || defaultPeak != target.defaultPeak;
            boolean raise = target.ceiling() > ceiling();
            if (changePeak && raise) writer.write(true, target.peak);
            if (target.min != min || target.defaultMin != defaultMin) writer.write(false, target.min);
            if (changePeak && !raise) writer.write(true, target.peak);
        }
    }

    interface Writer {
        void write(boolean peak, float value);
    }
}
