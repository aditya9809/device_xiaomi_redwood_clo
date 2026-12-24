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

    static final class Range {
        final float min;
        final float peak;

        Range(float min, float peak) {
            this.min = min;
            this.peak = peak;
        }

        Range override(int hz) {
            return hz == 0 ? this : new Range(Math.min(min, hz), hz);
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
            if (target.peak > peak) writer.write(true, target.peak);
            if (target.min != min) writer.write(false, target.min);
            if (target.peak < peak) writer.write(true, target.peak);
        }
    }

    interface Writer {
        void write(boolean peak, float value);
    }
}
