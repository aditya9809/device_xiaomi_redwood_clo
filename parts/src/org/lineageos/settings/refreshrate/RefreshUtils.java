/*
 * Copyright (C) 2020 The LineageOS Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.lineageos.settings.refreshrate;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.hardware.display.DisplayManager;
import android.view.Display;
import java.util.SortedSet;
import java.util.TreeSet;
import org.lineageos.settings.thermal.ThermalUtils;

import android.provider.Settings;
import androidx.preference.PreferenceManager;

public final class RefreshUtils {

    private static final String REFRESH_CONTROL = "refresh_control";

    private static final String KEY_PEAK_REFRESH_RATE = "peak_refresh_rate";
    private static final String KEY_MIN_REFRESH_RATE = "min_refresh_rate";
    private final Context mContext;

    protected static final int STATE_DEFAULT = 0;
    protected static final int STATE_MEDIUM = 1;
    protected static final int STATE_HIGH = 2;
    protected static final int STATE_EXTREME = 3;

    private final SharedPreferences mPrefs;
    // Settings.System outlives this service. Keep recovery data separate
    // from the profile list and use it only while we still own the range.
    private static final String BASE_MIN = "refresh_base_min";
    private static final String BASE_PEAK = "refresh_base_peak";
    private static final String LAST_MIN = "refresh_last_min";
    private static final String LAST_PEAK = "refresh_last_peak";
    private static final String BASE_DEFAULT_MIN = "refresh_base_default_min";
    private static final String BASE_DEFAULT_PEAK = "refresh_base_default_peak";
    private static final String LAST_DEFAULT_MIN = "refresh_last_default_min";
    private static final String LAST_DEFAULT_PEAK = "refresh_last_default_peak";
    private String mSaved;
    private int mPreviousRequest = -1;
    private final RefreshPolicy.Downshift mDownshift = new RefreshPolicy.Downshift();
    private RefreshPolicy mPolicy;

    public RefreshUtils(Context context) {
        mPrefs = PreferenceManager.getDefaultSharedPreferences(context);
        mContext = context;
    }

    private RefreshPolicy policy() {
        String saved;
        try {
            saved = mPrefs.getString(REFRESH_CONTROL, "");
        } catch (ClassCastException e) {
            saved = "";
        }
        if (!saved.equals(mSaved)) {
            mPolicy = new RefreshPolicy(saved);
            mSaved = saved;
        }
        return mPolicy;
    }

    public String describe(String pkg) {
        int peak = policy().peak(pkg);
        return peak == 0 ? "System refresh policy" : "Saved cap " + peak + " Hz";
    }

    public static synchronized boolean adaptive(Context context) {
        SortedSet<Integer> modes = supportedRates(context);
        if (modes.size() < 2) return false;
        RefreshPolicy.Range target = new RefreshPolicy.Range(modes.first(), modes.last());
        apply(context, read(context), target);
        RefreshPolicy.Range current = read(context);
        if (current.min != target.min || current.peak != target.peak) return false;
        new RefreshUtils(context).forgetOverride();
        return true;
    }

    public boolean hasProfiles() {
        return !policy().isEmpty();
    }

    public void writePackage(String packageName, int mode) {
        RefreshPolicy profiles = policy();
        profiles.set(packageName, mode);
        mPrefs.edit().putString(REFRESH_CONTROL, profiles.encode()).apply();
        ThermalUtils.startService(mContext);
    }

    public int getStateForPackage(String packageName) {
        return policy().state(packageName);
    }

    public static boolean[] availableModes(Context context) {
        boolean[] enabled = new boolean[STATE_EXTREME + 1];
        SortedSet<Integer> rates;
        try {
            rates = supportedRates(context);
        } catch (RuntimeException unavailable) {
            enabled[STATE_DEFAULT] = true;
            return enabled;
        }
        for (int i = 0; i < enabled.length; i++) enabled[i] = RefreshPolicy.supports(i, rates);
        return enabled;
    }

    static SortedSet<Integer> supportedRates(Context context) {
        Display display = context.getSystemService(DisplayManager.class)
                .getDisplay(Display.DEFAULT_DISPLAY);
        SortedSet<Integer> rates = new TreeSet<>();
        if (display != null) {
            Display.Mode active = display.getMode();
            for (Display.Mode mode : display.getSupportedModes()) {
                if (mode.getPhysicalWidth() == active.getPhysicalWidth()
                        && mode.getPhysicalHeight() == active.getPhysicalHeight()) {
                    rates.add(Math.round(mode.getRefreshRate()));
                }
            }
        }
        for (int blocked : context.getResources().getIntArray(
                org.lineageos.settings.R.array.refresh_rate_tile_blocklist)) {
            rates.remove(blocked);
        }
        return rates;
    }

    static RefreshPolicy.Range read(Context context) {
        String min = Settings.System.getString(context.getContentResolver(), KEY_MIN_REFRESH_RATE);
        String peak = Settings.System.getString(context.getContentResolver(), KEY_PEAK_REFRESH_RATE);
        // Match Calcite's default minimum and the Redwood peak overlay. Preserve absent keys.
        return new RefreshPolicy.Range(min == null ? 0f : Float.parseFloat(min),
                peak == null ? 120f : Float.parseFloat(peak), min == null, peak == null);
    }

    private static void write(Context context, RefreshPolicy.Range target, boolean peak, float hz) {
        boolean clear = peak ? target.defaultPeak : target.defaultMin;
        if (!Settings.System.putString(context.getContentResolver(),
                peak ? KEY_PEAK_REFRESH_RATE : KEY_MIN_REFRESH_RATE,
                clear ? null : Float.toString(hz))) {
            throw new IllegalStateException("Refresh setting rejected");
        }
    }

    static void apply(Context context, RefreshPolicy.Range current, RefreshPolicy.Range target) {
        try {
            current.transitionTo(target, (peak, hz) -> write(context, target, peak, hz));
        } catch (RuntimeException e) {
            // A range uses two independent provider writes. Undo a partial transition.
            RefreshPolicy.Range partial = read(context);
            if ((partial.min == current.min || partial.min == target.min)
                    && (partial.peak == current.peak || partial.peak == target.peak)) {
                partial.transitionTo(current, (peak, hz) -> write(context, current, peak, hz));
            }
            throw e;
        }
    }

    private void forgetOverride() {
        mPrefs.edit().remove(BASE_MIN).remove(BASE_PEAK).remove(LAST_MIN).remove(LAST_PEAK)
                .remove(BASE_DEFAULT_MIN).remove(BASE_DEFAULT_PEAK)
                .remove(LAST_DEFAULT_MIN).remove(LAST_DEFAULT_PEAK).apply();
    }

    // Called on the profile worker. Serialize the entire range with manual tile changes.
    public long setRefreshRate(String packageName) {
        synchronized (RefreshUtils.class) {
            int hz = packageName == null ? 0 : policy().peak(packageName);
            boolean pending = mPrefs.contains(LAST_PEAK);
            if (hz == 0) mDownshift.clear();
            if (hz == mPreviousRequest && (hz != 0 || !pending)) return 0;
            mPreviousRequest = -1;
            SortedSet<Integer> modes = hz == 0 ? null : supportedRates(mContext);
            if (hz != 0 && !modes.contains(hz)) hz = 0;
            if (hz != 0 && !pending && hz < modes.last()) {
                float scale = Settings.Global.getFloat(mContext.getContentResolver(),
                        Settings.Global.TRANSITION_ANIMATION_SCALE, 1f);
                long wait = mDownshift.waitMs(packageName, hz, read(mContext).peak,
                        android.os.SystemClock.uptimeMillis(), scale);
                if (wait > 0) return wait;
            }
            mDownshift.clear();
            reconcile(hz, pending);
            mPreviousRequest = hz;
            return 0;
        }
    }

    private void reconcile(int hz, boolean pending) {
        if (hz == 0 && !pending) return;
        RefreshPolicy.Range current = read(mContext);
        RefreshPolicy.Range baseline = current;
        if (pending) {
            RefreshPolicy.Range last = new RefreshPolicy.Range(
                    mPrefs.getFloat(LAST_MIN, -1f), mPrefs.getFloat(LAST_PEAK, -1f),
                    mPrefs.getBoolean(LAST_DEFAULT_MIN, false),
                    mPrefs.getBoolean(LAST_DEFAULT_PEAK, false));
            if (current.matches(last)) {
                baseline = new RefreshPolicy.Range(mPrefs.getFloat(BASE_MIN, current.min),
                        mPrefs.getFloat(BASE_PEAK, current.peak),
                        mPrefs.getBoolean(BASE_DEFAULT_MIN, false),
                        mPrefs.getBoolean(BASE_DEFAULT_PEAK, false));
            } else {
                // A manual change takes precedence over the stale recovery record.
                forgetOverride();
                pending = false;
            }
        }
        RefreshPolicy.Range target = baseline.override(hz);
        if (!current.matches(target)) apply(mContext, current, target);
        if (target.matches(baseline)) {
            if (pending) forgetOverride();
        } else if (!current.matches(target)) {
            mPrefs.edit().putFloat(BASE_MIN, baseline.min).putFloat(BASE_PEAK, baseline.peak)
                    .putBoolean(BASE_DEFAULT_MIN, baseline.defaultMin)
                    .putBoolean(BASE_DEFAULT_PEAK, baseline.defaultPeak)
                    .putFloat(LAST_MIN, target.min).putFloat(LAST_PEAK, target.peak)
                    .putBoolean(LAST_DEFAULT_MIN, target.defaultMin)
                    .putBoolean(LAST_DEFAULT_PEAK, target.defaultPeak).apply();
        }
    }
}
