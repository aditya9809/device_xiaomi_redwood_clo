// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.os.BatteryManager;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Three small meters. Values change only while the dashboard is visible. */
final class DashboardMeters extends LinearLayout {
    private final Activity host;
    private final TextView[] labels = new TextView[3];
    private final ProgressBar[] bars = new ProgressBar[3];
    private ScheduledExecutorService worker;

    DashboardMeters(Activity context, int text, int accent, int companion) {
        super(context);
        host = context;
        setOrientation(VERTICAL);
        float density = getResources().getDisplayMetrics().density;
        String[] names = {"Battery", "Battery temperature", "RAM in use"};
        for (int i = 0; i < names.length; i++) {
            LinearLayout row = new LinearLayout(context);
            row.setPadding(0, Math.round(12 * density), 0, Math.round(3 * density));
            TextView name = label(names[i], text);
            labels[i] = label("—", text);
            row.addView(name, new LayoutParams(0, -2, 1));
            row.addView(labels[i]);
            addView(row);
            ProgressBar bar = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
            bar.setProgressTintList(ColorStateList.valueOf(i == 1 ? companion : accent));
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(0x24000000 | (text & 0xffffff)));
            bar.setMax(i == 1 ? 600 : 100);
            addView(bar, -1, Math.round(6 * density));
            bars[i] = bar;
        }
    }

    private TextView label(String s, int color) {
        TextView label = new TextView(host);
        label.setText(s);
        label.setTextColor(color);
        label.setTextSize(14);
        return label;
    }

    void start() {
        stop();
        ScheduledExecutorService job = Executors.newSingleThreadScheduledExecutor();
        worker = job;
        job.scheduleWithFixedDelay(() -> PartsGuard.run("dashboard", () -> {
            Intent data = host.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            int level = data == null ? -1 : data.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = data == null ? 0 : data.getIntExtra(BatteryManager.EXTRA_SCALE, 0);
            int temp = data == null ? Integer.MIN_VALUE
                    : data.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
            ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
            host.getSystemService(ActivityManager.class).getMemoryInfo(memory);
            int percent = scale > 0 && level >= 0 && level <= scale ? Math.round(level * 100f / scale) : -1;
            int ram = memory.totalMem > 0 && memory.availMem >= 0 && memory.availMem <= memory.totalMem
                    ? Math.round(100f * (memory.totalMem - memory.availMem) / memory.totalMem) : -1;
            host.runOnUiThread(() -> {
                if (worker != job) return;
                set(0, percent, percent < 0 ? "—" : percent + "%");
                set(1, temp, temp == Integer.MIN_VALUE ? "—"
                        : String.format(Locale.getDefault(), "%.1f °C", temp / 10f));
                set(2, ram, ram < 0 ? "—" : ram + "%");
            });
        }), 0, 5, TimeUnit.SECONDS);
    }

    private void set(int i, int value, String label) {
        if (label.contentEquals(labels[i].getText())) return;
        labels[i].setText(label);
        bars[i].setProgress(Math.max(0, value), android.animation.ValueAnimator.areAnimatorsEnabled());
    }

    void stop() {
        if (worker != null) worker.shutdownNow();
        worker = null;
    }
}
