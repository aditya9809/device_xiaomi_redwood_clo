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
import org.lineageos.settings.refreshrate.RefreshUtils;

import android.app.ActivityTaskManager;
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
import android.util.Log;

public class ThermalService extends Service {
    private static final String TAG = "ThermalService";
    private final HandlerThread mThread = new HandlerThread(TAG);
    private Handler mWorker;
    private PowerManager mPower;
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
    private volatile boolean mTasksRegistered;

    private final Runnable mUpdate = () -> {
        if (!PartsGuard.run("Thermal update", this::updateProfile)) {
            mTrackTasks = false;
            restoreDefaults();
        }
    };

    private void restoreDefaults() {
        PartsGuard.run("Refresh restore", () -> mRefresh.setRefreshRate(null));
        PartsGuard.run("Thermal restore", () -> mUtils.setThermalProfile(null));
    }

    private void updateProfile() {
        if (mStopped) return;
        boolean enabled = mReceiverRegistered && mTasksRegistered && ProfileSwitch.enabled(this);
        boolean interactive = enabled && mPower.isInteractive();
        boolean saver = !interactive || mPower.isPowerSaveMode();
        boolean thermal = mListening && ThermalPolicy.allowProfiles(
                interactive, mOnBattery, saver, mThermalClear) && mUtils.hasProfiles();
        boolean refresh = interactive && !saver && mRefresh.hasProfiles();
        mTrackTasks = thermal || refresh;
        if (thermal != mWasThermalActive) {
            mWasThermalActive = thermal;
            mRetries = 0;
        }

        // One authoritative query per update. Never infer a package from a task id.
        String pkg = mTrackTasks ? focusedPackage() : null;
        mWorker.removeCallbacks(mRefreshDue);
        if (!PartsGuard.run("Refresh profile", () -> {
            long wait = mRefresh.setRefreshRate(refresh ? pkg : null);
            // Query focus again at expiry. Never apply a captured package after a switch.
            if (wait > 0) mWorker.postDelayed(mRefreshDue, wait);
        })) {
            PartsGuard.run("Refresh restore", () -> mRefresh.setRefreshRate(null));
        }
        mWorker.removeCallbacks(mRetry);
        if (mUtils.setThermalProfile(thermal ? pkg : null)) {
            mRetries = 0;
        } else if (mRetries < 3) {
            mWorker.postDelayed(mRetry, 500L << mRetries++);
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
        mThermalClear = status == PowerManager.THERMAL_STATUS_NONE;
        scheduleUpdate();
    };

    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) {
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
        mThread.start();
        mWorker = new Handler(mThread.getLooper());
        mUtils = new ThermalUtils(this);
        mRefresh = new RefreshUtils(this);
        mPower = getSystemService(PowerManager.class);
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
        filter.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
        mReceiverRegistered = PartsGuard.run("Thermal receiver", () ->
                registerReceiver(mReceiver, filter, null, mWorker, Context.RECEIVER_NOT_EXPORTED));
        try {
            ActivityTaskManager.getService().registerTaskStackListener(mTasks);
            mTasksRegistered = true;
        } catch (RemoteException | RuntimeException e) {
            Log.w(TAG, "Cannot register task listener", e);
        }
        scheduleUpdate();
    }

    @Override
    public void onDestroy() {
        mStopped = true;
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
        try {
            if (mTasksRegistered) ActivityTaskManager.getService().unregisterTaskStackListener(mTasks);
        } catch (RemoteException | RuntimeException e) {
            Log.w(TAG, "Cannot unregister task listener", e);
        }
        mWorker.removeCallbacksAndMessages(null);
        mWorker.post(this::restoreDefaults);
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
