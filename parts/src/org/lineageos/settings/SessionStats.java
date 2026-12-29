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

    String summary(long now) {
        long seconds = seconds(now);
        String time = seconds >= 3600 ? seconds / 3600 + " h " + seconds / 60 % 60 + " min"
                : seconds / 60 + " min " + seconds % 60 + " s";
        String charge = initial < 0 || level < 0 ? "Battery unavailable"
                : "Battery " + initial + "% → " + level + "%";
        String temp = hottest == Integer.MIN_VALUE ? "Unavailable" : hottest / 10f + " °C";
        String[] statuses = {"None", "Light", "Moderate", "Severe", "Critical",
                "Emergency", "Shutdown"};
        String thermal = worst >= 0 && worst < statuses.length ? statuses[worst] : "Unavailable";
        return time + "  ·  " + charge + (externalPower ? "\nExternal power detected" : "")
                + "\nPeak battery temperature  " + temp + "\nPeak throttling  " + thermal;
    }

    public static boolean canTrack(boolean interactive, boolean locked, boolean dozing, boolean safe) {
        return interactive && !locked && !dozing && !safe;
    }
}
