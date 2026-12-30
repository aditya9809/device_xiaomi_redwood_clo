// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.SystemClock;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** Called by the profile worker on existing events. No wakeups or sampling timer. */
public final class ReportStore {
    private static final String FILE = "parts_reports";
    private static ReportBook active;
    private static long since;

    private ReportStore() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static boolean enabled(Context context) {
        return prefs(context).getBoolean("enabled", false);
    }

    static synchronized void enable(Context context, boolean value) {
        prefs(context).edit().clear().putBoolean("enabled", value).apply();
        active = null;
        since = SystemClock.elapsedRealtime();
    }

    static synchronized ReportBook snapshot(Context context) {
        return ReportBook.load(prefs(context).getString("book", ""), LocalDate.now());
    }

    private static void save(Context context) {
        if (active.dirty) {
            prefs(context).edit().putString("book", active.encode()).apply();
            active.dirty = false;
        }
    }

    static void start(Context context) {
        // Seed a new opt-in with the current sticky event, even if the worker was already active.
        PartsGuard.run("first battery sample", () -> {
            Intent current = context.registerReceiver(null,
                    new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (current != null) battery(context, current);
        });
    }

    public static synchronized void pause() {
        active = null;
        since = SystemClock.elapsedRealtime();
    }

    public static synchronized void completed(Context context, boolean game, SessionStats stats,
            long now) {
        if (stats.startedBefore(since) || !enabled(context) || ProfileSwitch.safe(context)) return;
        if (active == null) active = snapshot(context);
        active.finish(game, stats, now, LocalDateTime.now());
        save(context);
    }

    public static synchronized void battery(Context context, Intent data) {
        if (!enabled(context) || ProfileSwitch.safe(context)) return;
        int source = data.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1);
        if (source < 0) return;
        int level = data.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = data.getIntExtra(BatteryManager.EXTRA_SCALE, 0);
        int percent = level >= 0 && scale > 0 && level <= scale ? Math.round(100f * level / scale) : -1;
        int mv = data.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
        double watts = Double.NaN;
        if (source != 0 && mv > 0) {
            try {
                int ua = context.getSystemService(BatteryManager.class)
                        .getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
                if (ua > 0) watts = (double) mv * ua / 1e9;
            } catch (RuntimeException ignored) {
                // Some HALs cannot supply signed net battery current.
            }
        }
        if (active == null) active = snapshot(context);
        active.battery(percent, data.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE),
                source != 0, watts, SystemClock.elapsedRealtime(), LocalDateTime.now());
        save(context);
    }
}
