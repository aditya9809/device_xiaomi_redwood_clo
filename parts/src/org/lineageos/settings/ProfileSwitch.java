// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

import android.content.Context;
import androidx.preference.PreferenceManager;
import org.lineageos.settings.refreshrate.RefreshUtils;
import org.lineageos.settings.thermal.ThermalUtils;

public final class ProfileSwitch {
    private static final String KEY = "profiles_enabled";

    private ProfileSwitch() {}

    public static boolean enabled(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY, true);
    }

    static void set(Context context, boolean enabled) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(KEY, enabled).apply();
        ThermalUtils.startService(context);
        RefreshUtils.initialize(context);
    }
}
