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

import org.lineageos.settings.PartsGuard;
import org.lineageos.settings.ProfileSwitch;
import org.lineageos.settings.ReportStore;
import org.lineageos.settings.SessionMonitor;
import org.lineageos.settings.SessionStats;
import org.lineageos.settings.refreshrate.RefreshUtils;

import android.app.ActivityTaskManager;
import android.app.KeyguardManager;
import android.app.Service;
import android.app.TaskStackListener;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.Log;

public class ThermalService extends Service {
    private static final String TAG = "ThermalService";
    private final HandlerThread mThread = new HandlerThread(TAG);
    private Handler mWorker;
    private PowerManager mPower;
    private KeyguardManager mKeyguard;
    private final SessionMonitor mSessions = SessionMonitor.INSTANCE;
    private ThermalUtils mUtils;
    private RefreshUtils mRefresh;
    private boolean mOnBattery;
    private boolean mThermalClear;
    private volatile boolean mListening;
    private volatile boolean mStopped;
    // Task callbacks arrive over Binder. Only the worker changes this gate.
    private volatile boolean mTrackTasks;
    private boolean mWasThermalActive;
    private int mRetries;
    private final Runnable mRetry = this::scheduleUpdate;
    private final Runnable mRefreshDue = this::scheduleUpdate;

    private volatile boolean mReceiverRegistered;
    private boolean mTasksRegistered; // Access only on the worker.

    private final Runnable mUpdate = () -> {
        if (!PartsGuard.run("Thermal update", this::updateProfile)) {
            mTrackTasks = false;
            setTaskListener(false);
            mWorker.removeCallbacks(mRefreshDue);
            mSessions.update(true, false, null, SystemClock.elapsedRealtime());
            restoreDefaults();
        }
    };

    private void restoreDefaults() {
        PartsGuard.run("Refresh restore", () -> mRefresh.setRefreshRate(null));
        PartsGuard.run("Thermal restore", () -> mUtils.setThermalProfile(null));
    }

    private void updateProfile() {
        if (mStopped) return;
        boolean safe = ProfileSwitch.safe(this);
        boolean screenOn = mPower.isInteractive();
        boolean awake = mReceiverRegistered && SessionStats.canTrack(
                screenOn, mKeyguard.isKeyguardLocked(), mPower.isDeviceIdleMode(), safe);
        boolean enabled = awake && ProfileSwitch.requested(this);
        boolean saver = !enabled || mPower.isPowerSaveMode();
        boolean allowed = mListening && ThermalPolicy.allowProfiles(
                enabled, mOnBattery, saver, mThermalClear);
        boolean savedThermal = allowed && mUtils.hasProfiles();
        boolean thermal = savedThermal || (allowed && mSessions.armed());
        boolean refresh = enabled && !saver && mListening && mThermalClear && mRefresh.hasProfiles();
        // Passive game measurements never enable a performance profile.
        boolean needFocus = thermal || refresh || (awake && mSessions.monitoring());
        setTaskListener(needFocus);
        mTrackTasks = needFocus && mTasksRegistered;
        if (thermal != mWasThermalActive) {
            mWasThermalActive = thermal;
            mRetries = 0;
        }

        // One authoritative query per update. Never infer a package from a task id.
        String pkg = mTrackTasks ? focusedPackage() : null;
        mSessions.update(screenOn, safe, pkg, SystemClock.elapsedRealtime());
        boolean temporary = mSessions.temporary(pkg);
        if (needFocus && !mSessions.monitoring() && !refresh && !savedThermal) {
            mTrackTasks = false;
            setTaskListener(false);
        }
        mWorker.removeCallbacks(mRefreshDue);
        if (!PartsGuard.run("Refresh profile", () -> {
            long wait = mRefresh.setRefreshRate(refresh ? pkg : null);
            // Query focus again at expiry. Never apply a captured package after a switch.
            if (wait > 0) mWorker.postDelayed(mRefreshDue, wait);
        })) {
            PartsGuard.run("Refresh restore", () -> mRefresh.setRefreshRate(null));
        }
        mWorker.removeCallbacks(mRetry);
        boolean applied = mUtils.setThermalProfile(thermal ? pkg : null, temporary);
        if (pkg != null && pkg.equals(mSessions.selected()) && mSessions.monitoring()) {
            String policy = !enabled ? "Profiles paused" : saver ? "Battery Saver active"
                    : !mListening || !mThermalClear ? "Thermal protection active or unavailable"
                    : !mOnBattery ? "Cooling profile paused on power or unknown battery health"
                    : !applied ? "Cooling profile unavailable"
                    : temporary ? "Temporary Games profile requested" : "Normal profile policy";
            mSessions.explain(pkg, policy + "  ·  " + (refresh
                    ? mRefresh.describe(pkg) : "System refresh policy"));
        }
        if (applied) {
            mRetries = 0;
        } else if (mRetries < 3) {
            mWorker.postDelayed(mRetry, 500L << mRetries++);
        }
    }

    private void setTaskListener(boolean wanted) {
        if (mTasksRegistered == wanted) return;
        try {
            if (wanted) {
                ActivityTaskManager.getService().registerTaskStackListener(mTasks);
            } else {
                ActivityTaskManager.getService().unregisterTaskStackListener(mTasks);
            }
            mTasksRegistered = wanted;
        } catch (RemoteException | RuntimeException e) {
            Log.w(TAG, "Cannot change task listener", e);
        }
    }

    private String focusedPackage() {
        try {
            ActivityTaskManager.RootTaskInfo task =
                    ActivityTaskManager.getService().getFocusedRootTaskInfo();
            if (task != null && task.topActivity != null && task.userId == getUserId()) {
                return task.topActivity.getPackageName();
            }
        } catch (RemoteException | RuntimeException e) {
            Log.w(TAG, "Foreground unavailable, restoring defaults", e);
        }
        return null;
    }

    private synchronized void scheduleUpdate() {
        if (mStopped) return;
        mWorker.removeCallbacks(mUpdate);
        mWorker.post(mUpdate);
    }

    private final TaskStackListener mTasks = new TaskStackListener() {
        @Override
        public void onTaskFocusChanged(int taskId, boolean focused) {
            // Calcite delays onTaskStackChanged. Handle focus gains immediately,
            // then let stack changes reconcile same-task and multi-window launches.
            if (focused && mTrackTasks) scheduleUpdate();
        }

        @Override
        public void onTaskStackChanged() {
            if (mTrackTasks) scheduleUpdate();
        }
    };

    private final PowerManager.OnThermalStatusChangedListener mThermals = status -> {
        mSessions.thermal(status);
        mThermalClear = status == PowerManager.THERMAL_STATUS_NONE;
        scheduleUpdate();
    };

    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) {
                PartsGuard.run("charging history", () -> ReportStore.battery(context, intent));
                mSessions.battery(intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
                        intent.getIntExtra(BatteryManager.EXTRA_SCALE, 0),
                        intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE),
                        intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0);
                boolean onBattery = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) == 0
                        && intent.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)
                                == BatteryManager.BATTERY_HEALTH_GOOD;
                if (mOnBattery == onBattery) return;
                mOnBattery = onBattery;
            }
            scheduleUpdate();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        mSessions.listen((game, stats, now) -> PartsGuard.run("daily report",
                () -> ReportStore.completed(getApplicationContext(), game, stats, now)));
        mThread.start();
        mWorker = new Handler(mThread.getLooper());
        mUtils = new ThermalUtils(this);
        mRefresh = new RefreshUtils(this);
        mPower = getSystemService(PowerManager.class);
        mKeyguard = getSystemService(KeyguardManager.class);
        // All policy changes and sysfs writes are serialized on the same worker.
        try {
            mPower.addThermalStatusListener(mWorker::post, mThermals);
            mListening = true;
        } catch (RuntimeException e) {
            Log.w(TAG, "Thermal status unavailable, keeping normal cooling", e);
        }
        IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        filter.addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED);
        filter.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
        mReceiverRegistered = PartsGuard.run("Thermal receiver", () ->
                registerReceiver(mReceiver, filter, null, mWorker, Context.RECEIVER_NOT_EXPORTED));
        scheduleUpdate();
    }

    @Override
    public void onDestroy() {
        mStopped = true;
        mSessions.listen(null);
        ReportStore.pause();
        if (mReceiverRegistered) {
            PartsGuard.run("receiver cleanup", () -> unregisterReceiver(mReceiver));
        }
        if (mListening) {
            try {
                mPower.removeThermalStatusListener(mThermals);
            } catch (RuntimeException e) {
                Log.w(TAG, "Could not unregister thermal listener", e);
            }
        }
        mWorker.removeCallbacksAndMessages(null);
        mWorker.post(() -> {
            mTrackTasks = false;
            setTaskListener(false);
            mSessions.update(true, false, null, SystemClock.elapsedRealtime());
            restoreDefaults();
        });
        mThread.quitSafely();
        super.onDestroy();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        scheduleUpdate();
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
