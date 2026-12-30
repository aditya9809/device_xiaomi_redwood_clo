// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;

enum PartsPalette {
    SAGE("Sage", 0xff396348, 0xffb0d8ae),
    CLAY("Terracotta", 0xff95412c, 0xffffb299),
    HONEY("Honey", 0xff815606, 0xfff4cd83),
    GOLD("Champagne", 0xff785524, 0xffefd5aa),
    LAVENDER("Lavender", 0xff764a80, 0xffdfc3ed),
    ROSE("Dusty rose", 0xff963d60, 0xfff3aec9),
    IRIS("Orchid", 0xff783e87, 0xffe6b3ee),
    SYSTEM("Wallpaper", 0, 0);

    final String label;
    private final int light, dark;
    private static final String FILE = "parts_appearance";
    private static final String KEY = "palette";

    PartsPalette(String label, int light, int dark) {
        this.label = label;
        this.light = light;
        this.dark = dark;
    }

    static PartsPalette current(Context context) {
        String saved = context.getSharedPreferences(FILE, 0).getString(KEY, SAGE.name());
        for (PartsPalette palette : values()) {
            if (palette.name().equals(saved)) return palette;
        }
        return SAGE;
    }

    void select(Context context) {
        context.getSharedPreferences(FILE, 0).edit().putString(KEY, name()).apply();
    }

    static boolean amoled(Context context) {
        return context.getSharedPreferences(FILE, 0).getBoolean("amoled", false);
    }

    static void setAmoled(Context context, boolean enabled) {
        context.getSharedPreferences(FILE, 0).edit().putBoolean("amoled", enabled).apply();
    }

    static boolean night(Context context) {
        return (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    int color(Context context) {
        boolean night = night(context);
        if (this != SYSTEM) return night ? dark : light;
        int system = context.getColor(night ? android.R.color.system_accent1_200
                : android.R.color.system_accent1_700);
        float[] hsv = new float[3];
        Color.colorToHSV(system, hsv);
        // Keep blue wallpapers in the warm palette family.
        if (hsv[0] >= 170 && hsv[0] <= 275) return SAGE.color(context);
        return system;
    }

    static int blend(int base, int tint, float weight) {
        return Color.rgb(
                Math.round(Color.red(base) * (1 - weight) + Color.red(tint) * weight),
                Math.round(Color.green(base) * (1 - weight) + Color.green(tint) * weight),
                Math.round(Color.blue(base) * (1 - weight) + Color.blue(tint) * weight));
    }
}
