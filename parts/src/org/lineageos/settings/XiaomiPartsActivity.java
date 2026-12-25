// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import androidx.core.widget.NestedScrollView;
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity;

import org.lineageos.settings.dcdimming.DcDimmingActivity;
import org.lineageos.settings.dcdimming.DcDimmingUtils;
import org.lineageos.settings.refreshrate.RefreshActivity;
import org.lineageos.settings.speaker.ClearSpeakerActivity;
import org.lineageos.settings.thermal.ThermalSettingsActivity;

import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class XiaomiPartsActivity extends CollapsingToolbarBaseActivity {
    private enum Page {
        HOME("Xiaomi Parts"), CPU("CPU status"), GPU("GPU status"), RAM("ZRAM"),
        BATTERY("Battery"), TEMP("Temperatures"), ABOUT("About Xiaomi Parts");

        final String title;
        Page(String title) { this.title = title; }
    }

    private Page page = Page.HOME;
    private LinearLayout body;
    private int card, primary, secondary, accent;
    private static final int BLUE = 0xff7297ed;
    private static final int INK = 0xff062452;
    private ScheduledExecutorService worker;
    private final ArrayList<String> labelsShown = new ArrayList<>();
    private final ArrayList<TextView> values = new ArrayList<>();
    private StatusChart chart;
    private Switch master;
    private AppProfiles profiles;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        int index = getIntent().getIntExtra("page", 0);
        if (index >= 0 && index < Page.values().length) page = Page.values()[index];
        setTitle(page.title);
        boolean dark = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        card = dark ? 0xff141417 : 0xffeef1fa;
        primary = dark ? 0xffe6e5ee : 0xff181c25;
        secondary = dark ? 0xffadadb7 : 0xff525866;
        accent = dark ? 0xff90afff : 0xff2855ae;
        NestedScrollView scroll = new NestedScrollView(this);
        scroll.setBackgroundColor(dark ? 0xff000000 : 0xffffffff);
        body = column();
        body.setPadding(dp(16), dp(12), dp(16), dp(40));
        scroll.addView(body);
        ViewGroup frame = findViewById(com.android.settingslib.collapsingtoolbar.R.id.content_frame);
        frame.addView(scroll, -1, -1);
        if (page == Page.HOME) dashboard();
        if (page == Page.ABOUT) about();
    }

    private int dp(int n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private TextView text(String value, int size, int color) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        return v;
    }

    private GradientDrawable shape(int color, boolean first, boolean last) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        float a = dp(first ? 22 : 3), b = dp(last ? 22 : 3);
        d.setCornerRadii(new float[]{a,a,a,a,b,b,b,b});
        return d;
    }

    private void section(String title) {
        TextView v = text(title, 15, accent);
        v.setAccessibilityHeading(true);
        v.setPadding(dp(8), dp(24), 0, dp(10));
        body.addView(v);
    }

    private LinearLayout row(int icon, String title, String summary, boolean first,
            boolean last, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(12), dp(16), dp(12));
        row.setMinimumHeight(dp(72));
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x337297ed),
                shape(card, first, last), null));
        if (icon != 0) {
            ImageView image = new ImageView(this);
            image.setImageResource(icon);
            image.setColorFilter(INK);
            image.setBackground(shape(BLUE, true, true));
            image.setPadding(dp(10), dp(10), dp(10), dp(10));
            row.addView(image, dp(40), dp(40));
        }
        LinearLayout labels = column();
        labels.setPadding(icon == 0 ? 0 : dp(14), 0, dp(8), 0);
        labels.addView(text(title, 17, primary));
        TextView description = text(summary, 14, secondary);
        description.setPadding(0, dp(4), 0, 0);
        labels.addView(description);
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        if (action != null) {
            TextView arrow = text("›", 28, secondary);
            arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(arrow);
            row.setOnClickListener(v -> action.run());
            row.setFocusable(true);
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(2);
        body.addView(row, params);
        return row;
    }

    private Runnable open(Page target) {
        return () -> startActivity(new Intent(this, XiaomiPartsActivity.class)
                .putExtra("page", target.ordinal()));
    }

    private void dashboard() {
        profiles = new AppProfiles(this);
        master = new Switch(this);
        master.setTextColor(INK);
        master.setTextSize(17);
        master.setPadding(dp(20), dp(16), dp(20), dp(16));
        master.setMinimumHeight(dp(84));
        master.setBackground(shape(BLUE, true, true));
        master.setOnCheckedChangeListener((button, checked) -> {
            if (ProfileSwitch.enabled(this) != checked) ProfileSwitch.set(this, checked);
            describeSwitch();
        });
        body.addView(master);
        section("Performance");
        row(R.drawable.ic_thermal_benchmark, Page.CPU.title, "Core groups, clocks and governors",
                true, false, open(Page.CPU));
        row(R.drawable.ic_thermal_gaming, "Thermal management", getString(R.string.thermal_summary),
                false, false, () -> startActivity(new Intent(this, ThermalSettingsActivity.class)));
        row(android.R.drawable.ic_menu_gallery, Page.GPU.title, "Graphics frequency and policy",
                false, false, open(Page.GPU));
        row(R.drawable.ic_touch, "App profiles", "Refresh rate, cooling and supported touch controls",
                false, false, profiles::choose);
        row(android.R.drawable.ic_menu_save, Page.RAM.title, "Capacity, compression and swappiness",
                false, true, open(Page.RAM));

        section("Display");
        row(R.drawable.ic_refresh_tile, getString(R.string.refresh_title),
                getString(R.string.refresh_summary), true, false,
                () -> startActivity(new Intent(this, RefreshActivity.class)));
        boolean supported = DcDimmingUtils.isSupported();
        row(R.drawable.ic_dc_dimming, getString(R.string.dc_dimming_title),
                getString(supported ? R.string.dc_dimming_summary : R.string.xiaomi_parts_dc_unavailable),
                false, false, supported ? () -> startActivity(new Intent(this, DcDimmingActivity.class)) : null);
        android.view.Display.Mode mode = getDisplay().getMode();
        row(android.R.drawable.ic_menu_view, "Display settings",
                mode.getPhysicalWidth() + " × " + mode.getPhysicalHeight() + " • System options",
                false, true, () -> startActivity(new Intent(Settings.ACTION_DISPLAY_SETTINGS)));

        section("Device status");
        row(android.R.drawable.ic_lock_idle_charging, Page.BATTERY.title, "Charge, voltage and health",
                true, false, open(Page.BATTERY));
        row(android.R.drawable.ic_menu_recent_history, Page.TEMP.title, "Thermal status and live history",
                false, true, open(Page.TEMP));
        section("Maintenance");
        row(android.R.drawable.ic_lock_silent_mode_off, getString(R.string.clear_speaker_title),
                getString(R.string.clear_speaker_summary), true, true,
                () -> startActivity(new Intent(this, ClearSpeakerActivity.class)));
        section("About");
        row(android.R.drawable.ic_menu_info_details, Page.ABOUT.title, "Device, software and credits",
                true, true, open(Page.ABOUT));
    }

    private void describeSwitch() {
        master.setText(master.isChecked() ? "Use app profiles\nActive • Thermal, touch and refresh"
                : "Use app profiles\nPaused • Saved choices are kept");
    }

    private void about() {
        TextView banner = text(Build.MODEL + "\nSnapdragon 778G 5G\nAndroid "
                + Build.VERSION.RELEASE + " • " + Build.DEVICE, 20, 0xffffffff);
        GradientDrawable gradient = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff395da8, 0xff102955});
        gradient.setCornerRadius(dp(24));
        banner.setBackground(gradient);
        banner.setGravity(Gravity.CENTER);
        banner.setPadding(dp(16), dp(36), dp(16), dp(36));
        body.addView(banner);
        section("Software");
        row(0, "Kernel", System.getProperty("os.version"), true, false, null);
        row(0, "Build", Build.DISPLAY, false, true, null);
        section("Credits");
        row(0, "Redwood • Aditya Jaiswal", "Xiaomi Parts based on the work of LineageOS, AOSPA and the Redwood community",
                true, true, null);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (master != null) {
            master.setChecked(ProfileSwitch.enabled(this));
            describeSwitch();
            return;
        }
        if (page == Page.ABOUT) return;
        ScheduledExecutorService current = Executors.newSingleThreadScheduledExecutor();
        worker = current;
        current.scheduleWithFixedDelay(() -> {
            Readings data = new Readings();
            try {
                switch (page) {
                    case CPU: data.processor(); break;
                    case GPU: data.graphics(); break;
                    case RAM: data.memory(); break;
                    case TEMP: data.temperatures(this); break;
                    case BATTERY: data.charge(this); break;
                    default: return;
                }
            } catch (RuntimeException e) {
                data.fields.clear();
                data.fields.put("Sensor status", Readings.UNKNOWN);
            }
            runOnUiThread(() -> {
                if (worker == current) render(data);
            });
        }, 0, 2, TimeUnit.SECONDS);
    }

    private void render(Readings data) {
        if (!labelsShown.equals(new ArrayList<>(data.fields.keySet()))) {
            labelsShown.clear();
            labelsShown.addAll(data.fields.keySet());
            body.removeAllViews();
            values.clear();
            if (page == Page.BATTERY || page == Page.TEMP) {
                chart = new StatusChart(this, page == Page.BATTERY, accent);
                chart.setBackground(shape(card, true, true));
                if (page == Page.TEMP) {
                    section("Last 2 minutes • 0–100 °C");
                    body.addView(text("CPU in blue   •   Battery in purple", 14, secondary));
                }
                body.addView(chart, -1, dp(160));
            }
            section("Live readings");
        }
        if (chart != null) chart.add(data);
        int i = 0;
        LinearLayout pair = null;
        boolean grid = chart != null && getResources().getConfiguration().screenWidthDp >= 340
                && getResources().getConfiguration().fontScale <= 1.3f;
        for (Map.Entry<String, String> field : data.fields.entrySet()) {
            if (i == values.size()) {
                LinearLayout item = column();
                item.setPadding(dp(16), dp(14), dp(16), dp(14));
                item.setBackground(shape(card, i == 0, i == data.fields.size() - 1));
                item.addView(text(field.getKey(), 14, secondary));
                TextView value = text("", 18, primary);
                item.addView(value);
                values.add(value);
                if (grid && (page == Page.BATTERY || i > 0)) {
                    if (pair == null) {
                        pair = new LinearLayout(this);
                        body.addView(pair, -1, -2);
                    }
                    item.setMinimumHeight(dp(108));
                    item.setGravity(Gravity.CENTER_VERTICAL);
                    item.setBackground(shape(card, true, true));
                    LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, -1, 1);
                    cell.setMargins(dp(3), dp(3), dp(3), dp(3));
                    pair.addView(item, cell);
                    if (pair.getChildCount() == 2) pair = null;
                } else {
                    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
                    params.bottomMargin = dp(2);
                    body.addView(item, params);
                }
            }
            TextView value = values.get(i++);
            if (!field.getValue().contentEquals(value.getText())) value.setText(field.getValue());
        }
    }

    @Override
    protected void onPause() {
        if (worker != null) worker.shutdownNow();
        worker = null;
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (profiles != null) profiles.close();
        super.onDestroy();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
