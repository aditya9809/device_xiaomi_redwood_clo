// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

import android.content.Context;
import androidx.preference.PreferenceManager;

import org.lineageos.settings.dcdimming.DcDimmingTileService;
import org.lineageos.settings.dcdimming.DcDimmingUtils;
import org.lineageos.settings.thermal.ThermalUtils;

public final class ProfileSwitch {
    private static final String KEY = "profiles_enabled";
    private static final String SAFETY = "parts_recovery";

    private ProfileSwitch() {}

    public static boolean safe(Context context) {
        try {
            return context.getPackageManager().isSafeMode()
                    || context.getSharedPreferences(SAFETY, Context.MODE_PRIVATE)
                            .getBoolean("safe", false);
        } catch (ClassCastException | IllegalStateException e) {
            // Do not apply overrides when the recovery flag is unreadable.
            return true;
        }
    }

    static void setSafe(Context context, boolean safe) {
        context.getSharedPreferences(SAFETY, Context.MODE_PRIVATE)
                .edit().putBoolean("safe", safe).apply();
        if (safe) SessionMonitor.INSTANCE.clear();
        ThermalUtils.startService(context);
        PartsGuard.run("DC recovery", () -> DcDimmingUtils.restore(context));
        PartsGuard.run("DC tile", () -> DcDimmingTileService.updateTile(context));
    }

    public static boolean enabled(Context context) {
        return !safe(context) && requested(context);
    }

    public static boolean requested(Context context) {
        try {
            return PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY, true);
        } catch (ClassCastException e) {
            return false;
        }
    }

    static void set(Context context, boolean enabled) {
        if (safe(context)) return;
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(KEY, enabled).apply();
        ThermalUtils.startService(context);
    }
}
