// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.preference.PreferenceManager;

import org.lineageos.settings.refreshrate.RefreshUtils;
import org.lineageos.settings.thermal.ThermalUtils;
import org.lineageos.settings.thermal.TouchSettingsActivity;

import java.text.Collator;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

final class AppProfiles {
    private final Activity host;
    private final RefreshUtils refresh;
    private final ThermalUtils thermal;
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private AlertDialog dialog;

    AppProfiles(Activity host) {
        this.host = host;
        refresh = new RefreshUtils(host);
        thermal = new ThermalUtils(host);
    }

    void choose() { choose(null); }

    void choose(Consumer<String> game) {
        AlertDialog progress = new AlertDialog.Builder(host).setMessage("Loading apps…").show();
        dialog = progress;
        Future<?> query = loader.submit(() -> {
            if (!PartsGuard.run("launcher application list", () -> loadApps(progress, game))) {
                host.runOnUiThread(() -> {
                    if (!progress.isShowing() || host.isFinishing() || host.isDestroyed()) return;
                    progress.dismiss();
                    android.widget.Toast.makeText(host, "Unable to load apps",
                            android.widget.Toast.LENGTH_SHORT).show();
                });
            }
        });
        progress.setOnCancelListener(d -> query.cancel(true));
    }

    private void loadApps(AlertDialog progress, Consumer<String> game) {
        PackageManager pm = host.getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        // Resolve each app label once. ResolveInfo.DisplayNameComparator reloads
        // both labels on every comparison, even for repeated launcher aliases.
        LinkedHashMap<String, String> names = new LinkedHashMap<>();
        for (ResolveInfo app : pm.queryIntentActivities(launcher, 0)) {
            if (Thread.currentThread().isInterrupted()) return;
            String pkg = app.activityInfo.packageName;
            if (!names.containsKey(pkg)) names.put(pkg, app.loadLabel(pm).toString());
        }
        String[] packages = names.keySet().toArray(new String[0]);
        Collator collator = Collator.getInstance();
        Arrays.sort(packages, (a, b) -> collator.compare(names.get(a), names.get(b)));
        String[] labels = new String[packages.length];
        for (int i = 0; i < packages.length; i++) {
            labels[i] = names.get(packages[i]) + "\n" + packages[i];
        }
        host.runOnUiThread(() -> {
            if (!progress.isShowing() || host.isFinishing() || host.isDestroyed()) return;
            progress.dismiss();
            String title = game == null ? "App profiles" : "Select a game";
            dialog = new AlertDialog.Builder(host)
                    .setTitle(labels.length == 0 ? "No launchable apps" : title)
                    .setItems(labels, (d, i) -> {
                        if (game == null) edit(packages[i], names.get(packages[i]));
                        else game.accept(packages[i]);
                    })
                    .setNegativeButton(android.R.string.cancel, null).show();
        });
    }

    private Spinner choice(LinearLayout layout, String title, int selected, boolean[] enabled, int... strings) {
        TextView label = new TextView(host);
        label.setText(title);
        layout.addView(label);
        ArrayAdapter<String> options = new ArrayAdapter<String>(
                host, android.R.layout.simple_spinner_item) {
            @Override
            public boolean areAllItemsEnabled() { return enabled == null; }

            @Override
            public boolean isEnabled(int position) { return enabled == null || enabled[position]; }

            @Override
            public android.view.View getDropDownView(int position, android.view.View view,
                    android.view.ViewGroup parent) {
                android.view.View row = super.getDropDownView(position, view, parent);
                row.setEnabled(isEnabled(position));
                return row;
            }
        };
        options.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        for (int id : strings) options.add(host.getString(id));
        Spinner spinner = new Spinner(host);
        spinner.setAdapter(options);
        spinner.setSelection(selected);
        spinner.setContentDescription(title);
        layout.addView(spinner, -1, (int) (56 * host.getResources().getDisplayMetrics().density));
        return spinner;
    }

    private void edit(String pkg, String name) {
        ScrollView scroll = new ScrollView(host);
        LinearLayout layout = new LinearLayout(host);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * host.getResources().getDisplayMetrics().density);
        layout.setPadding(pad, pad, pad, 0);
        scroll.addView(layout);
        Spinner rate = choice(layout, "Refresh rate", refresh.getStateForPackage(pkg),
                RefreshUtils.availableModes(host), R.string.refresh_default,
                R.string.refresh_medium, R.string.refresh_high,
                R.string.refresh_extreme);
        Spinner scene = choice(layout, "Thermal profile", thermal.getStateForPackage(pkg), null,
                R.string.thermal_default, R.string.thermal_benchmark, R.string.thermal_camera,
                R.string.thermal_dialer, R.string.thermal_gaming);
        TextView hint = new TextView(host);
        boolean touch = ThermalUtils.supportsTouchModes();
        hint.setText((ProfileSwitch.enabled(host) ? "" : "App profiles are paused. ")
                + host.getString(R.string.thermal_summary)
                + (touch ? ". Performance and Games open touch options after saving." : ""));
        layout.addView(hint);
        dialog = new AlertDialog.Builder(host).setTitle(name).setMessage(pkg).setView(scroll)
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton("Reset", (d, i) -> {
                    PreferenceManager.getDefaultSharedPreferences(host).edit().remove(pkg).apply();
                    save(pkg, 0, 0);
                })
                .setPositiveButton("Save", (d, i) -> {
                    int mode = scene.getSelectedItemPosition();
                    save(pkg, rate.getSelectedItemPosition(), mode);
                    if (touch && (mode == 1 || mode == 4)) {
                        host.startActivity(new Intent(host, TouchSettingsActivity.class)
                                .putExtra("packageName", pkg).putExtra("appName", name));
                    }
                }).show();
    }

    private void save(String pkg, int rate, int scene) {
        thermal.writePackage(pkg, scene);
        // Signal the shared worker only after both choices are saved.
        refresh.writePackage(pkg, rate);
    }

    void close() {
        loader.shutdownNow();
        if (dialog != null) dialog.dismiss();
    }
}
