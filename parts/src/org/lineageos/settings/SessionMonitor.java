// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

/** Shared by the activity and its single profile worker. No app history is persisted. */
public final class SessionMonitor {
    public static final SessionMonitor INSTANCE = new SessionMonitor();

    private String selected, gameReport, idleReport;
    private SessionStats game, idle;
    private int level = -1, temperature = Integer.MIN_VALUE, severity = -1;
    private boolean plugged, suspended;

    private SessionMonitor() {}

    public synchronized void select(String pkg) {
        selected = pkg;
        game = null;
        gameReport = null;
    }

    public synchronized String selected() { return selected; }

    public synchronized boolean monitoring() { return selected != null; }

    public synchronized String gameReport(long now) {
        if (game != null) return game.summary(now);
        if (gameReport != null) return gameReport;
        return selected == null ? "Choose a game to begin." : "Waiting for the selected app.";
    }

    public synchronized String idleReport() {
        return idleReport == null ? "No completed screen-off interval of at least one minute."
                : idleReport;
    }

    public synchronized void clear() {
        select(null);
        idleReport = null;
        idle = null;
    }

    public synchronized void battery(int value, int scale, int tenths, boolean plugged) {
        level = value >= 0 && scale > 0 && value <= scale ? Math.round(100f * value / scale) : -1;
        temperature = tenths;
        this.plugged = plugged;
        sample();
    }

    public synchronized void thermal(int status) {
        severity = status;
        sample();
    }

    private void sample() {
        if (game != null) game.sample(level, temperature, severity, plugged);
        if (idle != null) idle.sample(level, temperature, severity, plugged);
    }

    public synchronized void update(boolean interactive, boolean safe, String pkg, long now) {
        if (safe) {
            clear();
            suspended = false;
            return;
        }
        if (selected != null && selected.equals(pkg) && interactive) {
            if (game == null) game = new SessionStats(now, level);
        } else if (game != null) {
            gameReport = game.summary(now);
            game = null;
        }
        if (!interactive && !suspended) idle = new SessionStats(now, level);
        if (interactive && idle != null) {
            if (idle.seconds(now) >= 60) idleReport = idle.summary(now);
            idle = null;
        }
        suspended = !interactive;
        sample();
    }
}
