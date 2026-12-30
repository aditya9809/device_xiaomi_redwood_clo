// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

/** One uninterrupted interval. Time is elapsed realtime, including deep sleep. */
public final class SessionStats {
    private final long start;
    private final int initial;
    private int level;
    private int hottest = Integer.MIN_VALUE;
    private int worst = -1;
    private boolean externalPower;

    SessionStats(long start, int initial) {
        this.start = start;
        this.initial = initial;
        level = initial;
    }

    void sample(int percent, int tenths, int severity, boolean plugged) {
        level = percent;
        hottest = Math.max(hottest, tenths);
        worst = Math.max(worst, severity);
        externalPower |= plugged;
    }

    long seconds(long now) { return Math.max(0, now - start) / 1000; }

    boolean startedBefore(long when) { return start < when; }
    int hottest() { return hottest; }
    int worst() { return worst; }
    int loss() {
        return externalPower || initial < 0 || level < 0 ? -1 : Math.max(0, initial - level);
    }

    String charge() {
        return initial < 0 || level < 0 ? "Battery unavailable"
                : "Battery " + initial + "% → " + level + "%";
    }

    static String status(int worst) {
        String[] statuses = {"None", "Light", "Moderate", "Severe", "Critical",
                "Emergency", "Shutdown"};
        return worst >= 0 && worst < statuses.length ? statuses[worst] : "Unavailable";
    }

    String summary(long now) {
        long seconds = seconds(now);
        String time = seconds >= 3600 ? seconds / 3600 + " h " + seconds / 60 % 60 + " min"
                : seconds / 60 + " min " + seconds % 60 + " s";
        String temp = hottest == Integer.MIN_VALUE ? "Unavailable" : hottest / 10f + " °C";
        return time + "  ·  " + charge() + (externalPower ? "\nExternal power detected" : "")
                + "\nPeak battery temperature  " + temp + "\nPeak throttling  " + status(worst);
    }

    public static boolean canTrack(boolean interactive, boolean locked, boolean dozing, boolean safe) {
        return interactive && !locked && !dozing && !safe;
    }
}
