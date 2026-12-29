// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.IThermalService;
import android.os.PowerManager;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.Temperature;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Locale;

final class Readings {
    final long time = android.os.SystemClock.elapsedRealtime();
    static final String UNKNOWN = "Unavailable";
    final LinkedHashMap<String, String> fields = new LinkedHashMap<>();
    float cpu = Float.NaN;
    float battery = Float.NaN;
    int percent = -1;

    private static String read(String path) {
        try (BufferedReader reader = new BufferedReader(new FileReader(path))) {
            String line = reader.readLine();
            if (line != null && !line.trim().isEmpty()) return line.trim();
        } catch (IOException | SecurityException ignored) {
            // Access varies between kernels and SELinux policies.
        }
        return UNKNOWN;
    }

    private static String number(double value, String pattern) {
        return Double.isFinite(value) ? String.format(Locale.getDefault(), pattern, value) : UNKNOWN;
    }

    private static String scaled(String path, double divisor, String format) {
        try {
            return number(Long.parseLong(read(path)) / divisor, format);
        } catch (NumberFormatException e) {
            return UNKNOWN;
        }
    }

    private void frequency(String label, String dir, String prefix, int divisor) {
        String min = scaled(dir + prefix + "min_freq", divisor, "%.0f MHz");
        String max = scaled(dir + prefix + "max_freq", divisor, "%.0f MHz");
        fields.put(label, scaled(dir + prefix + "cur_freq", divisor, "%.0f MHz")
                + "\nPolicy range  " + min + " – " + max
                + "\nGovernor  " + read(dir + prefix + "governor"));
    }

    void processor() {
        String root = "/sys/devices/system/cpu/";
        fields.put("Online cores", read(root + "online"));
        for (int id : new int[]{0, 4, 7}) {
            String dir = root + "cpufreq/policy" + id + "/";
            String cores = read(dir + "related_cpus");
            frequency(UNKNOWN.equals(cores) ? "Policy " + id : "CPU " + cores,
                    dir, "scaling_", 1000);
        }
    }

    void graphics() {
        frequency("Adreno GPU", "/sys/class/kgsl/kgsl-3d0/devfreq/", "", 1000000);
    }

    void memory() {
        String dir = "/sys/block/zram0/";
        fields.put("ZRAM capacity", scaled(dir + "disksize", 1073741824, "%.2f GiB"));
        String algorithms = read(dir + "comp_algorithm");
        int start = algorithms.indexOf('[');
        int end = algorithms.indexOf(']');
        fields.put("Compression", start >= 0 && end > start
                ? algorithms.substring(start + 1, end) : UNKNOWN);
        fields.put("Swappiness", read("/proc/sys/vm/swappiness"));
    }

    private static String label(int code, String... names) {
        return code >= 0 && code < names.length ? names[code] : UNKNOWN;
    }

    private static String property(BatteryManager manager, int key, String format) {
        int n = manager.getIntProperty(key);
        return n == Integer.MIN_VALUE ? UNKNOWN : number(n / 1000.0, format);
    }

    private Intent sampleBattery(Context context) {
        Intent data = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (data == null) data = new Intent();
        if (data.hasExtra(BatteryManager.EXTRA_TEMPERATURE)) {
            battery = data.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f;
        }
        return data;
    }

    void charge(Context context) {
        Intent data = sampleBattery(context);
        int level = data.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = data.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        if (level >= 0 && scale > 0 && level <= scale) percent = Math.round(level * 100f / scale);
        fields.put("Charging status", label(data.getIntExtra(BatteryManager.EXTRA_STATUS, 0),
                UNKNOWN, UNKNOWN, "Charging", "Discharging", "Not charging", "Full"));
        fields.put("Temperature", number(battery, "%.1f °C"));
        int mv = data.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
        fields.put("Voltage", mv > 0 ? number(mv / 1000.0, "%.3f V") : UNKNOWN);
        BatteryManager manager = context.getSystemService(BatteryManager.class);
        int ua = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
        fields.put("Current", ua == Integer.MIN_VALUE ? UNKNOWN : number(ua / 1000.0, "%+.1f mA"));
        // Signed net battery flow, not USB input. Cast before multiplying to avoid int overflow.
        fields.put("Net battery power", ua == Integer.MIN_VALUE || mv <= 0 ? UNKNOWN
                : number((double) mv * ua / 1e9, "%+.2f W"));
        int cycles = data.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1);
        fields.put("Charge cycles", cycles < 0 ? UNKNOWN : Integer.toString(cycles));
        fields.put("Remaining charge", property(manager,
                BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER, "%.0f mAh"));
        fields.put("Battery health", label(data.getIntExtra(BatteryManager.EXTRA_HEALTH, 0),
                UNKNOWN, UNKNOWN, "Good", "Overheating", "Dead", "Overvoltage", "Failure", "Cold"));
    }

    void temperatures(Context context) {
        sampleBattery(context);
        int status = context.getSystemService(PowerManager.class).getCurrentThermalStatus();
        fields.put("Android thermal status", label(status, "No throttling reported", "Light",
                "Moderate", "Severe", "Critical", "Emergency", "Shutdown"));
        float gpu = Float.NaN;
        float skin = Float.NaN;
        IThermalService service = IThermalService.Stub.asInterface(
                ServiceManager.getService(Context.THERMAL_SERVICE));
        try {
            if (service != null) {
                for (Temperature t : service.getCurrentTemperatures()) {
                    float value = t.getValue();
                    if (!Float.isFinite(value)) continue;
                    switch (t.getType()) {
                        case Temperature.TYPE_CPU:
                            if (Float.isNaN(cpu) || cpu < value) cpu = value;
                            break;
                        case Temperature.TYPE_GPU:
                            if (Float.isNaN(gpu) || gpu < value) gpu = value;
                            break;
                        case Temperature.TYPE_SKIN:
                            if (Float.isNaN(skin) || skin < value) skin = value;
                            break;
                    }
                }
            }
        } catch (RemoteException | SecurityException ignored) {
            // Battery and framework status remain useful without HAL telemetry.
        }
        fields.put("Maximum CPU", number(cpu, "%.1f °C"));
        fields.put("Maximum GPU", number(gpu, "%.1f °C"));
        fields.put("Battery", number(battery, "%.1f °C"));
        fields.put("Maximum casing", number(skin, "%.1f °C"));
    }
}
