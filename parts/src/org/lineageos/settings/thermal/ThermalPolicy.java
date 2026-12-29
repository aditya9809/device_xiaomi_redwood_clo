// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings.thermal;

import java.util.Map;
import java.util.TreeMap;

final class ThermalPolicy {
    // Preserve XiaomiParts' existing preference format and spinner order.
    private static final String[] KEYS = {
        "thermal.benchmark=", "thermal.camera=", "thermal.dialer=", "thermal.gaming="
    };
    private static final String[] SCENES = {"0", "10", "12", "8", "9"};
    private final Map<String, Integer> profiles = new TreeMap<>();

    ThermalPolicy(String saved) {
        if (saved == null || saved.isEmpty()) {
            profiles.put("com.android.camera", 2);
            profiles.put("com.android.dialer", 3);
            profiles.put("com.google.android.dialer", 3);
            return;
        }
        String[] groups = saved.split(":", -1);
        if (groups.length != KEYS.length) return;
        for (int i = 0; i < KEYS.length; i++) {
            if (!groups[i].startsWith(KEYS[i])) continue;
            for (String pkg : groups[i].substring(KEYS[i].length()).split(",")) {
                if (!pkg.isEmpty()) profiles.put(pkg, i + 1);
            }
        }
    }

    boolean isEmpty() { return profiles.isEmpty(); }

    int state(String pkg) {
        return pkg == null ? 0 : profiles.getOrDefault(pkg, 0);
    }

    static boolean allowProfiles(boolean interactive, boolean onBattery,
            boolean powerSaver, boolean thermalClear) {
        return interactive && onBattery && !powerSaver && thermalClear;
    }

    static String scene(int mode) {
        return mode > 0 && mode < SCENES.length ? SCENES[mode] : SCENES[0];
    }

    String update(String pkg, int mode) {
        if (mode > 0 && mode < SCENES.length) profiles.put(pkg, mode);
        else profiles.remove(pkg);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < KEYS.length; i++) {
            if (i > 0) out.append(':');
            out.append(KEYS[i]);
            for (Map.Entry<String, Integer> entry : profiles.entrySet()) {
                if (entry.getValue() == i + 1) out.append(entry.getKey()).append(',');
            }
        }
        return out.toString();
    }
}
