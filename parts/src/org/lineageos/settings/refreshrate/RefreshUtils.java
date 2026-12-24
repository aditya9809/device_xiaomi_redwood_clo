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
import android.os.UserHandle;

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
    private String mSaved;
    private RefreshPolicy mPolicy;
    private RefreshPolicy.Range mBaseline;
    private RefreshPolicy.Range mApplied;

    protected RefreshUtils(Context context) {
        mPrefs = PreferenceManager.getDefaultSharedPreferences(context);
        mContext = context;
    }

    private RefreshPolicy policy() {
        String saved = mPrefs.getString(REFRESH_CONTROL, "");
        if (!saved.equals(mSaved)) {
            mPolicy = new RefreshPolicy(saved);
            mSaved = saved;
        }
        return mPolicy;
    }

    public static void initialize(Context context) {
        if (!new RefreshUtils(context).policy().isEmpty()) {
            context.startServiceAsUser(new Intent(context, RefreshService.class), UserHandle.CURRENT);
        }
    }

    protected void writePackage(String packageName, int mode) {
        RefreshPolicy profiles = policy();
        profiles.set(packageName, mode);
        mPrefs.edit().putString(REFRESH_CONTROL, profiles.encode()).apply();
        if (profiles.isEmpty()) {
            mContext.stopService(new Intent(mContext, RefreshService.class));
        } else {
            initialize(mContext);
        }
    }

    protected int getStateForPackage(String packageName) {
        return policy().state(packageName);
    }

    static RefreshPolicy.Range read(Context context) {
        return new RefreshPolicy.Range(
                Settings.System.getFloat(context.getContentResolver(), KEY_MIN_REFRESH_RATE, 120f),
                Settings.System.getFloat(context.getContentResolver(), KEY_PEAK_REFRESH_RATE, 120f));
    }

    static void apply(Context context, RefreshPolicy.Range current, RefreshPolicy.Range target) {
        current.transitionTo(target, (peak, value) -> Settings.System.putFloat(
                context.getContentResolver(), peak ? KEY_PEAK_REFRESH_RATE : KEY_MIN_REFRESH_RATE, value));
    }

    void setRefreshRate(String packageName) {
        int peak = packageName == null ? 0 : policy().peak(packageName);
        if (peak == 0 && mApplied == null) return;
        RefreshPolicy.Range current = read(mContext);
        // Respect changes from Quick Settings or Display settings while a profile was active.
        if (mApplied == null || current.min != mApplied.min || current.peak != mApplied.peak) {
            mBaseline = current;
        }
        RefreshPolicy.Range target = mBaseline.override(peak);
        apply(mContext, current, target);
        mApplied = peak == 0 ? null : target;
    }
}
