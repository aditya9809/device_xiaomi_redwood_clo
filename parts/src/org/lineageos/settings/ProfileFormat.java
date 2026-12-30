// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/** Versioned text file. Only validated per-app choices can enter preferences. */
final class ProfileFormat {
    static final int MAX_BYTES = 64 * 1024;
    static final String REFRESH = "refresh_control";
    static final String THERMAL = "thermal_control";
    private static final String HEADER = "redwood-profiles-v1";
    private static final Pattern PACKAGE = Pattern.compile("[a-zA-Z][a-zA-Z0-9_]*+(?:\\.[a-zA-Z][a-zA-Z0-9_]*+)++");
    private static final Pattern TOUCH = Pattern.compile("[01],[0-3],[0-2],[0-3]");
    private static final String[] RATES = {"refresh.medium", "refresh.high=", "refresh.extreme="};
    private static final String[] SCENES = {
        "thermal.benchmark=", "thermal.camera=", "thermal.dialer=", "thermal.gaming="
    };
    private final TreeMap<String, String> entries = new TreeMap<>();

    private static boolean valid(String pkg) {
        return pkg.length() <= 255 && PACKAGE.matcher(pkg).matches();
    }

    private static void check(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Invalid Redwood profile file");
    }

    private static String groups(String value, String[] keys, boolean[] supported) {
        if (value.isEmpty()) return "";
        String[] groups = value.split(":", -1);
        check(groups.length == keys.length);
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < keys.length; i++) {
            check(groups[i].startsWith(keys[i]));
            for (String pkg : groups[i].substring(keys[i].length()).split(",", -1)) {
                if (pkg.isEmpty()) continue;
                check(valid(pkg) && seen.add(pkg) && (supported == null || supported[i + 1]));
            }
        }
        return value;
    }

    private void put(String key, String value, boolean[] rates) {
        if (REFRESH.equals(key)) groups(value, RATES, rates);
        else if (THERMAL.equals(key)) groups(value, SCENES, null);
        else check(valid(key) && TOUCH.matcher(value).matches());
        check(entries.put(key, value) == null);
    }

    static ProfileFormat from(Map<String, ?> prefs) {
        ProfileFormat file = new ProfileFormat();
        for (String key : new String[]{REFRESH, THERMAL}) {
            Object value = prefs.get(key);
            file.put(key, value == null ? "" : (String) value, null);
        }
        prefs.forEach((key, value) -> {
            if (value instanceof String && isTouch(key, value)) file.put(key, (String) value, null);
        });
        return file;
    }

    static boolean isTouch(String key, Object value) {
        return valid(key) && value instanceof String && TOUCH.matcher((String) value).matches();
    }

    String encode() {
        StringBuilder out = new StringBuilder(HEADER).append('\n');
        entries.forEach((key, value) -> out.append(key).append('\t').append(value).append('\n'));
        check(out.length() <= MAX_BYTES);
        return out.toString();
    }

    static ProfileFormat decode(String data, boolean[] rates) {
        check(data.length() <= MAX_BYTES && rates.length == 4);
        String[] lines = data.split("\n", -1);
        check(HEADER.equals(lines[0]) && lines[lines.length - 1].isEmpty());
        ProfileFormat file = new ProfileFormat();
        for (int i = 1; i < lines.length - 1; i++) {
            int tab = lines[i].indexOf('\t');
            check(tab > 0);
            file.put(lines[i].substring(0, tab), lines[i].substring(tab + 1), rates);
        }
        check(file.entries.containsKey(REFRESH) && file.entries.containsKey(THERMAL));
        return file;
    }

    Map<String, String> entries() { return java.util.Collections.unmodifiableMap(entries); }
}
