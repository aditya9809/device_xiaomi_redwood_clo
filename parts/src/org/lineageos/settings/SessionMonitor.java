// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

/** Shared by the activity and its single profile worker. No app history is persisted. */
public final class SessionMonitor {
    public static final SessionMonitor INSTANCE = new SessionMonitor();

    public interface Listener {
        void completed(boolean game, SessionStats stats, long now);
    }

    private Listener listener;
    private boolean once;
    private String reason;
    private String selected, gameReport, idleReport;
    private SessionStats game, idle;
    private int level = -1, temperature = Integer.MIN_VALUE, severity = -1;
    private boolean plugged, suspended;

    private SessionMonitor() {}

    public synchronized void listen(Listener listener) { this.listener = listener; }

    public synchronized void select(String pkg) { select(pkg, false); }

    public synchronized void select(String pkg, boolean gaming) {
        once = pkg != null && gaming;
        reason = null;
        selected = pkg;
        game = null;
        gameReport = null;
    }

    public synchronized String selected() { return selected; }

    public synchronized boolean monitoring() {
        return selected != null && (gameReport == null || !once);
    }

    public synchronized boolean armed() { return once && monitoring(); }

    public synchronized boolean temporary(String pkg) {
        return armed() && selected.equals(pkg);
    }

    public synchronized void explain(String pkg, String message) {
        if (pkg != null && pkg.equals(selected) && game != null) reason = message;
    }

    public synchronized String explanation() {
        if (once && gameReport != null) return "One session finished. Temporary mode ended.";
        return once ? "One session armed  ·  Games profile when eligible" : "";
    }

    public synchronized String gameReport(long now) {
        if (game != null) return game.summary(now);
        if (gameReport != null) return gameReport + (reason == null ? "" : "\n" + reason);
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
        if (monitoring() && selected.equals(pkg) && interactive) {
            if (game == null) {
                game = new SessionStats(now, level);
                gameReport = null;
                reason = null;
            }
        } else if (game != null) {
            gameReport = game.summary(now);
            if (listener != null) listener.completed(true, game, now);
            game = null;
        }
        if (!interactive && !suspended) idle = new SessionStats(now, level);
        if (interactive && idle != null) {
            if (idle.seconds(now) >= 60) {
                idleReport = idle.summary(now);
                if (listener != null) listener.completed(false, idle, now);
            }
            idle = null;
        }
        suspended = !interactive;
        sample();
    }
}
