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

package org.lineageos.settings.thermal;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemProperties;

import androidx.preference.PreferenceManager;

import org.lineageos.settings.utils.FileUtils;

public final class ThermalUtils {

    private static final String THERMAL_CONTROL = "thermal_control";

    protected static final int STATE_DEFAULT = 0;
    protected static final int STATE_BENCHMARK = 1;
    protected static final int STATE_CAMERA = 2;
    protected static final int STATE_DIALER = 3;
    protected static final int STATE_GAMING = 4;

    private static final String THERMAL_SCONFIG = "/sys/class/thermal/thermal_message/sconfig";

    private boolean mTouchModeChanged;

    private final SharedPreferences mSharedPrefs;
    private String mAppliedScene;
    private String mTouchPackage;
    private String mSaved;
    private ThermalPolicy mPolicy;

    public ThermalUtils(Context context) {
        mSharedPrefs = PreferenceManager.getDefaultSharedPreferences(context);
    }

    public static void startService(Context context) {
        org.lineageos.settings.PartsGuard.run("profile service", () ->
                context.startService(new Intent(context, ThermalService.class)));
    }

    private ThermalPolicy policy() {
        String saved;
        try {
            saved = mSharedPrefs.getString(THERMAL_CONTROL, "");
        } catch (ClassCastException e) {
            saved = "invalid"; // A malformed record yields no active profiles.
        }
        if (!saved.equals(mSaved)) {
            mPolicy = new ThermalPolicy(saved);
            mSaved = saved;
        }
        return mPolicy;
    }

    boolean hasProfiles() {
        return !policy().isEmpty();
    }

    public void writePackage(String packageName, int mode) {
        String saved = policy().update(packageName, mode);
        mSharedPrefs.edit().putString(THERMAL_CONTROL, saved).apply();
    }

    public int getStateForPackage(String packageName) {
        return policy().state(packageName);
    }

    // A null package always restores the vendor normal scene.
    boolean setThermalProfile(String packageName) {
        return setThermalProfile(packageName, false);
    }

    boolean setThermalProfile(String packageName, boolean temporary) {
        int mode = packageName == null ? STATE_DEFAULT
                : temporary ? STATE_GAMING : getStateForPackage(packageName);
        String scene = ThermalPolicy.scene(mode);
        if (!scene.equals(mAppliedScene)) {
            mAppliedScene = FileUtils.writeLine(THERMAL_SCONFIG, scene) ? scene : null;
        }
        if (mAppliedScene != null && (mode == STATE_BENCHMARK || mode == STATE_GAMING)) {
            if (!packageName.equals(mTouchPackage)) {
                updateTouchModes(packageName);
                mTouchPackage = packageName;
            }
        } else {
            mTouchPackage = null;
            resetTouchModes();
        }
        return mAppliedScene != null;
    }

    public static boolean supportsTouchModes() {
        return FileUtils.isFileWritable(Constants.FILE_TOUCH_TOLERANCE)
                && FileUtils.isFileWritable(Constants.FILE_TOUCH_UP_THRESHOLD)
                && FileUtils.isFileWritable(Constants.FILE_TOUCH_EDGE_FILTER);
    }

    private void updateTouchModes(String packageName) {
        String values = Constants.touchValues(mSharedPrefs.getString(packageName, null));
        resetTouchModes();

        if (!values.startsWith("1,") || !supportsTouchModes()) {
            return;
        }

        String[] value = values.split(",");
        String gameMode = value[Constants.TOUCH_GAME_MODE];
        String touchResponse = value[Constants.TOUCH_RESPONSE];
        String touchSensitivity = value[Constants.TOUCH_SENSITIVITY];
        String touchResistant = value[Constants.TOUCH_RESISTANT];

        mTouchModeChanged = true;
        if (!FileUtils.writeLine(Constants.FILE_TOUCH_TOLERANCE, touchSensitivity)
                || !FileUtils.writeLine(Constants.FILE_TOUCH_UP_THRESHOLD, touchResponse)
                || !FileUtils.writeLine(Constants.FILE_TOUCH_EDGE_FILTER, touchResistant)
                || !setGameMode(gameMode)) {
            resetTouchModes();
        }
    }

    private static boolean setGameMode(String value) {
        try {
            SystemProperties.set(Constants.PROP_TOUCH_GAME_MODE, value);
            return true;
        } catch (RuntimeException e) {
            android.util.Log.w("ThermalUtils", "Touch mode unavailable", e);
            return false;
        }
    }

    protected void resetTouchModes() {
        if (!mTouchModeChanged) {
            return;
        }

        FileUtils.writeLine(Constants.FILE_TOUCH_TOLERANCE, Constants.DEFAULT_TOUCH_TOLERANCE);
        FileUtils.writeLine(Constants.FILE_TOUCH_UP_THRESHOLD, Constants.DEFAULT_TOUCH_UP_THRESHOLD);
        FileUtils.writeLine(Constants.FILE_TOUCH_EDGE_FILTER, Constants.DEFAULT_TOUCH_EDGE_FILTER);
        setGameMode("0");

        mTouchModeChanged = false;
    }
}
