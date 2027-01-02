// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

import android.app.AlertDialog;
import android.content.Intent;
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
import org.lineageos.settings.refreshrate.RefreshUtils;
import org.lineageos.settings.speaker.ClearSpeakerActivity;
import org.lineageos.settings.thermal.ThermalSettingsActivity;
import org.lineageos.settings.thermal.ThermalUtils;

import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class XiaomiPartsActivity extends CollapsingToolbarBaseActivity {
    private enum Page {
        HOME("Xiaomi Parts"), CPU("CPU status"), GPU("GPU status"), RAM("ZRAM"),
        BATTERY("Battery"), TEMP("Temperatures"), ABOUT("About Xiaomi Parts"),
        LAB("Touch & Display Lab"), SESSIONS("Gaming & idle"),
        DAILY("Daily report"), HEALTH("Hardware checks");

        final String title;
        Page(String title) { this.title = title; }
    }

    private Page page = Page.HOME;
    private LinearLayout body;
    private int card, primary, secondary, accent;
    private PartsPalette palette;
    private int background, companion, ripple;
    private TextView profileState;
    private ScheduledExecutorService worker;
    private final ArrayList<String> labelsShown = new ArrayList<>();
    private final ArrayList<TextView> values = new ArrayList<>();
    private StatusChart chart;
    private TouchPad pad;
    private Switch master;
    private AppProfiles profiles;
    private TextView gameSummary, idleSummary, dailySummary, chargingSummary, limits;
    private DashboardMeters meters;
    private HardwareChecks checks;
    private ProfileFiles files;
    private final Runnable refreshReports = this::updateReports;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        int index = getIntent().getIntExtra("page", 0);
        if (index >= 0 && index < Page.values().length) page = Page.values()[index];
        setTitle(page.title);
        boolean dark = PartsPalette.night(this);
        palette = PartsPalette.current(this);
        accent = palette.color(this);
        companion = (android.graphics.Color.red(accent) > android.graphics.Color.green(accent)
                ? PartsPalette.SAGE : PartsPalette.CLAY).color(this);
        boolean amoled = dark && PartsPalette.amoled(this);
        background = amoled ? 0xff000000 : dark ? 0xff131412 : 0xfff7f5ef;
        card = amoled ? 0xff10100f : dark ? 0xff21221f : 0xfffffefa;
        primary = dark ? 0xfff5f1e9 : 0xff25261f;
        secondary = dark ? 0xffc6c4bb : 0xff57594f;
        ripple = (accent & 0xffffff) | 0x30000000;
        NestedScrollView scroll = new NestedScrollView(this);
        scroll.setBackgroundColor(background);
        body = column();
        body.setPadding(dp(16), dp(12), dp(16), dp(40));
        scroll.addView(body);
        ViewGroup frame = findViewById(com.android.settingslib.collapsingtoolbar.R.id.content_frame);
        frame.addView(scroll, -1, -1);
        if (page == Page.HOME) dashboard();
        if (page == Page.ABOUT) about();
        if (page == Page.LAB) lab();
        if (page == Page.SESSIONS) sessions();
        if (page == Page.DAILY) daily();
        if (page == Page.HEALTH) health();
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
        TextView v = text(title, 22, primary);
        v.setTypeface(android.graphics.Typeface.create("serif", 0));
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
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple),
                shape(card, first, last), null));
        if (icon != 0) {
            ImageView image = new ImageView(this);
            image.setImageResource(icon);
            image.setColorFilter(accent);
            image.setPadding(dp(2), dp(2), dp(2), dp(2));
            row.addView(image, dp(28), dp(28));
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

    private void appearance() {
        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setPadding(dp(4), dp(22), dp(4), dp(8));
        heading.addView(text("Accent colour", 16, primary), new LinearLayout.LayoutParams(0, -2, 1));
        String label = palette.label;
        if (palette == PartsPalette.SYSTEM && accent == PartsPalette.SAGE.color(this)) {
            label += " · Sage";
        }
        heading.addView(text(label, 14, accent));
        body.addView(heading);
        android.widget.HorizontalScrollView rail = new android.widget.HorizontalScrollView(this);
        rail.setHorizontalScrollBarEnabled(false);
        rail.setFillViewport(true);
        LinearLayout swatches = new LinearLayout(this);
        swatches.setGravity(Gravity.CENTER);
        rail.addView(swatches);
        for (PartsPalette option : PartsPalette.values()) {
            int tint = option.color(this);
            boolean selected = option == palette;
            TextView swatch = text(selected ? "✓" : "", 18, background);
            swatch.setGravity(Gravity.CENTER);
            swatch.setSelected(selected);
            String hint = option == PartsPalette.SYSTEM
                    ? "Wallpaper colour, with Sage for blue accents" : option.label;
            swatch.setContentDescription(hint);
            swatch.setTooltipText(hint);
            swatch.setFocusable(true);
            GradientDrawable dot = shape(tint, true, true);
            dot.setShape(GradientDrawable.OVAL);
            if (option == PartsPalette.SYSTEM) {
                dot.setColors(new int[]{tint, companion});
                dot.setOrientation(GradientDrawable.Orientation.TL_BR);
            }
            if (selected) dot.setStroke(dp(2), primary);
            swatch.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40888888),
                    new android.graphics.drawable.InsetDrawable(dot, dp(6)), null));
            swatch.setOnClickListener(v -> {
                if (!selected) {
                    option.select(this);
                    recreate();
                }
            });
            swatches.addView(swatch, dp(48), dp(48));
        }
        body.addView(rail);
        boolean black = PartsPalette.amoled(this);
        row(0, "AMOLED black", (black ? "On" : "Off") + "  ·  Pure black background in dark mode",
                true, true, () -> {
                    PartsPalette.setAmoled(this, !black);
                    recreate();
                });
    }

    private void hardwareTile(LinearLayout strip, Page target, String name, int icon, int tint) {
        LinearLayout tile = column();
        tile.setGravity(Gravity.CENTER);
        tile.setMinimumHeight(dp(100));
        tile.setPadding(dp(4), dp(12), dp(4), dp(12));
        tile.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple),
                shape(PartsPalette.blend(card, tint, .11f), true, true), null));
        ImageView glyph = new ImageView(this);
        glyph.setImageResource(icon);
        glyph.setColorFilter(tint);
        tile.addView(glyph, dp(26), dp(26));
        TextView title = text(name, 15, primary);
        title.setPadding(0, dp(10), 0, 0);
        tile.addView(title);
        tile.setContentDescription(target.title);
        tile.setFocusable(true);
        tile.setOnClickListener(v -> open(target).run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1);
        params.setMargins(dp(3), 0, dp(3), 0);
        strip.addView(tile, params);
    }

    private void dashboard() {
        profiles = new AppProfiles(this);
        LinearLayout hero = column();
        hero.setPadding(dp(22), dp(20), dp(22), dp(20));
        hero.setBackground(wash());
        TextView device = text("REDWOOD   /   " + Build.MODEL, 12, primary);
        device.setLetterSpacing(.09f);
        hero.addView(device);
        master = new Switch(this);
        master.setTextColor(primary);
        master.setTypeface(android.graphics.Typeface.create("serif", 0));
        master.setTextSize(26);
        master.setMinimumHeight(dp(56));
        master.setText("App profiles");
        master.setThumbTintList(ColorStateList.valueOf(card));
        master.setTrackTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}}, new int[]{accent, secondary}));
        master.setOnCheckedChangeListener((button, checked) -> {
            if (ProfileSwitch.enabled(this) != checked) ProfileSwitch.set(this, checked);
            describeSwitch();
        });
        hero.addView(master);
        profileState = text("", 14, primary);
        hero.addView(profileState);
        meters = new DashboardMeters(this, primary, accent, companion);
        hero.addView(meters);
        body.addView(hero);
        boolean safe = ProfileSwitch.safe(this);
        master.setEnabled(!safe);
        boolean systemSafe = getPackageManager().isSafeMode();
        row(R.drawable.parts_profiles, "Xiaomi Parts safe mode",
                systemSafe ? "Active until Android exits safe mode"
                        : ProfileSwitch.recovered(this) ? "Paused after repeated app failures  ·  Tap to resume"
                        : safe ? "On  ·  Tap to restore saved settings" : "Off  ·  Pause custom hardware settings",
                true, true, systemSafe ? null : () -> confirmRecovery(!safe));
        appearance();
        section("Hardware");
        LinearLayout strip = new LinearLayout(this);
        hardwareTile(strip, Page.CPU, "CPU", R.drawable.parts_cpu, accent);
        hardwareTile(strip, Page.GPU, "GPU", R.drawable.parts_gpu, companion);
        hardwareTile(strip, Page.RAM, "ZRAM", R.drawable.parts_ram, accent);
        body.addView(strip, -1, -2);

        section("Performance");
        row(R.drawable.parts_profiles, "Manage profiles", "Refresh rate, cooling and touch by app",
                true, false, profiles::choose);
        row(R.drawable.parts_heat, "Thermal management", getString(R.string.thermal_summary),
                false, true, () -> startActivity(new Intent(this, ThermalSettingsActivity.class)));


        section("Display");
        if (!safe) row(R.drawable.parts_screen, "Use adaptive refresh",
                "Let Android switch rates for touch, video and idle", true, true,
                () -> new AlertDialog.Builder(this).setTitle("Use adaptive refresh?")
                        .setMessage("Replace the system range with the lowest and highest supported rates. "
                                + "App profiles and power limits still apply.")
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton("Apply", (d, i) -> {
                            boolean applied = PartsGuard.run("adaptive refresh", () -> {
                                if (ProfileSwitch.safe(this) || !RefreshUtils.adaptive(this)) {
                                    throw new IllegalStateException("Unavailable range");
                                }
                            });
                            android.widget.Toast.makeText(this, applied ? "Adaptive refresh enabled"
                                    : "Adaptive refresh unavailable", android.widget.Toast.LENGTH_SHORT).show();
                        }).show());
        row(R.drawable.ic_refresh_tile, getString(R.string.refresh_title),
                getString(R.string.refresh_summary), true, false,
                () -> startActivity(new Intent(this, RefreshActivity.class)));
        boolean supported = !safe && DcDimmingUtils.isSupported();
        row(R.drawable.ic_dc_dimming, getString(R.string.dc_dimming_title),
                safe ? "Paused by safe mode" : getString(supported
                        ? R.string.dc_dimming_summary : R.string.xiaomi_parts_dc_unavailable),
                false, false, supported ? () -> startActivity(new Intent(this, DcDimmingActivity.class)) : null);
        android.view.Display.Mode mode = getDisplay().getMode();
        row(R.drawable.parts_screen, "Display settings",
                mode.getPhysicalWidth() + " × " + mode.getPhysicalHeight() + " • System options",
                false, true, () -> startActivity(new Intent(Settings.ACTION_DISPLAY_SETTINGS)));

        section("Device status");
        row(R.drawable.parts_battery, Page.DAILY.title,
                "Overnight drain, charging history and recommendations", true, true, open(Page.DAILY));
        row(R.drawable.parts_battery, Page.BATTERY.title, "Charge, voltage and health",
                true, false, open(Page.BATTERY));
        row(R.drawable.parts_heat, Page.TEMP.title, "Thermal status and live history",
                false, false, open(Page.TEMP));
        row(R.drawable.ic_touch, Page.LAB.title, "Test multi-touch and frame timing",
                false, false, open(Page.LAB));
        row(R.drawable.ic_thermal_gaming, Page.SESSIONS.title,
                "Game sessions and screen-off battery use", false, true, open(Page.SESSIONS));
        section("Sound");
        row(R.drawable.parts_speaker, "Media tone",
                "Warmth, speech clarity and softer treble for supported players",
                true, true, () -> new AlertDialog.Builder(this).setTitle("Media tone")
                        .setSingleChoiceItems(MediaTone.LABELS, MediaTone.selected(this),
                                (dialog, choice) -> {
                                    dialog.dismiss();
                                    MediaTone.select(this, choice);
                                    if (choice != 0 && !ProfileSwitch.enabled(this)) {
                                        android.widget.Toast.makeText(this,
                                                "Saved. Enable Xiaomi Parts to apply.",
                                                android.widget.Toast.LENGTH_SHORT).show();
                                    }
                                })
                        .setNegativeButton(android.R.string.cancel, null).show());
        section("Maintenance");
        row(R.drawable.parts_info, Page.HEALTH.title, "Audio, vibration, sensors and connectivity",
                true, true, open(Page.HEALTH));
        files = new ProfileFiles(this);
        row(R.drawable.parts_profiles, "Back up profiles", "Save per-app settings and package names to a file",
                true, false, () -> files.choose(ProfileFiles.EXPORT));
        row(0, "Restore profiles", "Replace per-app settings from a backup",
                false, true, () -> files.choose(ProfileFiles.IMPORT));
        row(R.drawable.parts_speaker, getString(R.string.clear_speaker_title),
                getString(R.string.clear_speaker_summary), true, true,
                () -> startActivity(new Intent(this, ClearSpeakerActivity.class)));
        section("About");
        row(R.drawable.parts_info, Page.ABOUT.title, "Device, software and credits",
                true, true, open(Page.ABOUT));
    }

    private void describeSwitch() {
        if (ProfileSwitch.safe(this)) {
            profileState.setText("Safe mode  ·  Saved choices are paused");
            return;
        }
        profileState.setText(master.isChecked() ? "Active  ·  Thermal, touch and refresh rate"
                : "Paused  ·  Your settings are saved");
    }

    private GradientDrawable wash() {
        GradientDrawable gradient = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{PartsPalette.blend(card, accent, .22f),
                        PartsPalette.blend(card, companion, .12f)});
        gradient.setCornerRadius(dp(28));
        return gradient;
    }

    private void confirmRecovery(boolean enter) {
        new AlertDialog.Builder(this)
                .setTitle(enter ? "Enable safe mode?" : "Resume Xiaomi Parts?")
                .setMessage(enter
                        ? "Pause app profiles, DC dimming and both tiles. Session reports will clear. "
                          + "Your saved choices stay intact. Restart to skip the HDR override at boot."
                        : "Resume your saved choices. The boot HDR override resumes after a restart.")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(enter ? "Enable" : "Resume", (dialog, which) -> {
                    ProfileSwitch.setSafe(this, enter);
                    recreate();
                }).show();
    }

    private TextView reportCard() {
        TextView report = text("", 16, primary);
        report.setPadding(dp(18), dp(18), dp(18), dp(18));
        report.setBackground(wash());
        report.setLineSpacing(dp(6), 1f);
        body.addView(report);
        return report;
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result == RESULT_OK && files != null && data != null
                && (request == ProfileFiles.EXPORT || request == ProfileFiles.IMPORT)) {
            files.handle(request, data.getData());
        }
    }

    private void health() {
        section("Motion and environment");
        TextView sensors = reportCard();
        row(0, "Move the phone", "Tilt, rotate and cover the sensors to check for changing readings.",
                true, true, null);
        section("Connectivity");
        TextView network = reportCard();
        checks = new HardwareChecks(this, sensors, network);
        row(0, "Refresh network status", "Check the current connection", true, false, checks::network);
        row(0, "Wi-Fi", "Check available networks", false, false,
                () -> systemSettings(Settings.ACTION_WIFI_SETTINGS));
        row(0, "Bluetooth", "Check paired devices", false, true,
                () -> systemSettings(Settings.ACTION_BLUETOOTH_SETTINGS));
        section("Audio and haptics");
        row(R.drawable.parts_speaker, "Play test tone",
                "Short beep on the media output. Disconnect headphones to test the speaker.",
                true, false, checks::beep);
        row(0, "Search and Assistant", "Preview the soft activation pulse", false, false,
                () -> checks.haptic(3));
        row(0, "Soft tick", "A crisp, low intensity selection feel", false, false,
                () -> checks.haptic(0));
        row(0, "Balanced click", "A clear everyday confirmation", false, false,
                () -> checks.haptic(1));
        row(0, "Firm click", "A stronger deliberate confirmation", false, true,
                () -> checks.haptic(2));
    }

    private void systemSettings(String action) {
        if (!PartsGuard.run("system settings", () -> startActivity(new Intent(action)
                .setPackage("com.android.settings")))) {
            android.widget.Toast.makeText(this, "System settings unavailable",
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private void daily() {
        boolean enabled = ReportStore.enabled(this);
        boolean safe = ProfileSwitch.safe(this);
        row(R.drawable.parts_battery, enabled ? "Turn off and erase history" : "Enable local history",
                safe ? "Recording paused by safe mode" : "Keep seven days of totals on this phone. "
                        + "No app names or touch paths are saved.", true, true, safe && !enabled ? null
                        : () -> new AlertDialog.Builder(this)
                                .setTitle(enabled ? "Erase all reports?" : "Save daily reports?")
                                .setMessage(enabled ? "This removes daily and charging history."
                                        : "Save battery loss, overnight drain, charging and selected "
                                                + "game totals locally for up to seven days.")
                                .setNegativeButton(android.R.string.cancel, null)
                                .setPositiveButton(enabled ? "Erase" : "Enable", (dialog, which) -> {
                                    ReportStore.enable(this, !enabled);
                                    if (!enabled) ReportStore.start(this);
                                    ThermalUtils.startService(this);
                                    recreate();
                                }).show());
        if (enabled) {
            section("Daily totals");
            dailySummary = reportCard();
            row(0, "How to read the totals",
                    "Completed sessions count on their end date. Overnight needs 3 hours off screen "
                            + "with at least 2 hours between midnight and 7 am, unplugged. "
                            + "Only observed battery drops count. Restarts can leave gaps.",
                    true, true, null);
            section("Charging history");
            chargingSummary = reportCard();
            row(0, "Last seven plug-ins", "Time on external power includes pauses. "
                    + "Power is sampled at the battery and can miss peaks.", true, true, null);
        }
        section("Battery protection");
        ChargeControl charging = ChargeControl.find(this);
        if (charging != null) {
            row(0, "Charging limit", charging.description(), true, true, () -> charging.choose(this));
        }
        row(0, "Battery settings", "Check battery usage and available system charging options",
                true, true, () -> systemSettings(Intent.ACTION_POWER_USAGE_SUMMARY));
    }

    private void sessions() {
        profiles = new AppProfiles(this);
        if (ProfileSwitch.safe(this)) {
            row(0, "Safe mode is active", "Exit safe mode to collect session reports.",
                    true, true, null);
            return;
        }
        section("Gaming diagnostics");
        gameSummary = reportCard();
        row(R.drawable.ic_thermal_gaming, "Select a game",
                "Track the next foreground session without changing its profile",
                true, false, () -> profiles.choose(pkg -> {
                    SessionMonitor.INSTANCE.select(pkg);
                    ThermalUtils.startService(this);
                    updateReports();
                }));
        if (ProfileSwitch.enabled(this)) {
            row(0, "Games profile for one session", "Choose an app. Ends when it loses focus. "
                    + "Charging and thermal protections stay active.", false, false,
                    () -> profiles.choose(pkg -> {
                        SessionMonitor.INSTANCE.select(pkg, true);
                        ThermalUtils.startService(this);
                        updateReports();
                    }));
        }
        row(0, "Stop and clear", "Forget this game and both session reports. Daily totals stay saved.",
                false, true, () -> {
                    SessionMonitor.INSTANCE.clear();
                    ThermalUtils.startService(this);
                    updateReports();
                });
        section("Current limits");
        limits = reportCard();
        section("Smart idle");
        idleSummary = reportCard();
        TextView note = text("App monitoring pauses while locked, asleep or in Doze. "
                + "Session details stay in memory. Daily totals are optional. "
                + "Battery and thermal readings are sampled from Android events. "
                + "Use a Perfetto trace for game frame drops.", 14, secondary);
        note.setPadding(dp(8), dp(16), dp(8), dp(16));
        body.addView(note);
    }

    private void updateReports() {
        if (gameSummary == null) return;
        SessionMonitor sessions = SessionMonitor.INSTANCE;
        String pkg = sessions.selected();
        limits.setText("System status unavailable");
        PartsGuard.run("current limits", () -> {
            android.os.PowerManager power = getSystemService(android.os.PowerManager.class);
            String state = ProfileSwitch.enabled(this) ? "Profiles enabled" : "Profiles paused";
            limits.setText(state + "  ·  " + Math.round(getDisplay().getRefreshRate()) + " Hz now"
                    + "\nBattery Saver   " + (power.isPowerSaveMode() ? "On" : "Off")
                    + "\nAndroid throttling   " + SessionStats.status(power.getCurrentThermalStatus()));
        });
        String once = sessions.explanation();
        gameSummary.setText((pkg == null ? "" : pkg + "\n") + (once.isEmpty() ? "" : once + "\n")
                + sessions.gameReport(android.os.SystemClock.elapsedRealtime()));
        idleSummary.setText(sessions.idleReport());
    }

    private void lab() {
        TextView tip = text("Slide one or more fingers across the dots. Lift to view the result. "
                + "Darker or brighter dots show more hits. Empty cells may simply be untouched.", 15, secondary);
        tip.setPadding(dp(6), 0, dp(6), dp(16));
        body.addView(tip);
        TextView readings = text("", 16, primary);
        pad = new TouchPad(this, readings, accent, companion);
        pad.setBackground(wash());
        int height = Math.max(160, Math.min(300,
                getResources().getConfiguration().screenHeightDp / 3));
        body.addView(pad, -1, dp(height));
        section("Gesture results");
        readings.setBackground(shape(card, true, true));
        readings.setPadding(dp(16), dp(16), dp(16), dp(16));
        readings.setLineSpacing(dp(6), 1f);
        body.addView(readings);
        TextView note = text("Touch rate estimates motion samples delivered to this screen. "
                + "Frame timing covers this window only. Neither measures hardware input latency.",
                14, secondary);
        note.setPadding(dp(6), dp(14), dp(6), dp(18));
        body.addView(note);
        row(0, "Save smoothness baseline", "Compare a similar gesture at the same refresh rate. "
                + "Only frame totals and display rate are saved.", true, false, () -> pad.baseline(true));
        row(0, "Forget baseline", "Remove the saved comparison", false, false, () -> pad.baseline(false));
        row(0, "Clear results", "Discard this gesture and coverage map", false, true, pad::reset);
    }

    private void about() {
        TextView banner = text(Build.MODEL + "\nSnapdragon 778G 5G\nAndroid "
                + Build.VERSION.RELEASE + " • " + Build.DEVICE, 20, primary);
        banner.setBackground(wash());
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
            meters.start();
            master.setChecked(ProfileSwitch.enabled(this));
            describeSwitch();
            return;
        }
        if (pad != null) {
            pad.start(getWindow());
            return;
        }
        if (page == Page.SESSIONS) {
            updateReports();
            // The focus notification can reach the service just after onResume.
            body.postDelayed(refreshReports, 350);
            return;
        }
        if (page == Page.DAILY) {
            if (dailySummary != null) {
                ReportBook book = ReportStore.snapshot(this);
                dailySummary.setText(book.summary(java.time.LocalDate.now()));
                chargingSummary.setText(book.history());
            }
            return;
        }
        if (checks != null) {
            PartsGuard.run("sensor checks", checks::start);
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
                chart = new StatusChart(this, page == Page.BATTERY, accent, companion);
                chart.setBackground(shape(card, true, true));
                if (page == Page.TEMP) {
                    section("Last 2 minutes • 0–100 °C");
                    LinearLayout legend = new LinearLayout(this);
                    legend.setPadding(dp(8), 0, dp(8), dp(8));
                    legend.addView(text("━  CPU      ", 14, accent));
                    legend.addView(text("┄  Battery", 14, companion));
                    body.addView(legend);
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
        body.removeCallbacks(refreshReports);
        if (checks != null) PartsGuard.run("sensor cleanup", checks::stop);
        if (meters != null) meters.stop();
        if (pad != null) pad.stop();
        if (worker != null) worker.shutdownNow();
        worker = null;
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (profiles != null) profiles.close();
        if (files != null) files.close();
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
