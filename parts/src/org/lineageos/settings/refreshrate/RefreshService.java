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

import org.lineageos.settings.PartsGuard;
import org.lineageos.settings.ProfileSwitch;

import android.app.ActivityTaskManager;
import android.app.ActivityTaskManager.RootTaskInfo;
import android.app.IActivityTaskManager;
import android.app.Service;
import android.app.TaskStackListener;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.os.IBinder;
import android.util.Log;
import android.os.RemoteException;

public class RefreshService extends Service {

    private static final String TAG = "RefreshService";
    private final HandlerThread mThread = new HandlerThread(TAG);
    private Handler mWorker;
    private RefreshUtils mRefreshUtils;
    private IActivityTaskManager mTasks;
    private String mPreviousApp;
    private volatile boolean mStopped;
    private volatile boolean mTrackTasks;

    private volatile boolean mReceiverRegistered;
    private volatile boolean mTasksRegistered;

    private final Runnable mUpdate = () -> {
        if (!PartsGuard.run("Refresh update", this::updateProfile)) {
            mTrackTasks = false;
            mPreviousApp = null;
            restoreDefaults();
        }
    };

    private void restoreDefaults() {
        PartsGuard.run("Refresh restore", () -> mRefreshUtils.setRefreshRate(null));
    }

    private void updateProfile() {
        if (mStopped) return;
        String pkg = null;
        PowerManager power = getSystemService(PowerManager.class);
        mTrackTasks = mReceiverRegistered && mTasksRegistered && ProfileSwitch.enabled(this)
                && power.isInteractive() && !power.isPowerSaveMode();
        if (mTrackTasks) {
            try {
                RootTaskInfo info = mTasks.getFocusedRootTaskInfo();
                if (info != null && info.topActivity != null) {
                    pkg = info.topActivity.getPackageName();
                }
            } catch (RemoteException | RuntimeException e) {
                Log.w(TAG, "Could not read foreground task", e);
            }
        }
        // Also reconcile a pending override after a sticky service restart.
        if (pkg == null || !pkg.equals(mPreviousApp)) {
            mRefreshUtils.setRefreshRate(pkg);
            mPreviousApp = pkg;
        }
    }

    private void scheduleUpdate() {
        if (mStopped) return;
        mWorker.removeCallbacks(mUpdate);
        mWorker.post(mUpdate);
    }

    private final TaskStackListener mTaskListener = new TaskStackListener() {
        @Override
        public void onTaskStackChanged() {
            if (mTrackTasks) scheduleUpdate();
        }
    };

    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            scheduleUpdate();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        mThread.start();
        mWorker = new Handler(mThread.getLooper());
        mRefreshUtils = new RefreshUtils(this);
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
        mReceiverRegistered = PartsGuard.run("Refresh receiver", () ->
                registerReceiver(mReceiver, filter, Context.RECEIVER_NOT_EXPORTED));
        try {
            mTasks = ActivityTaskManager.getService();
            mTasks.registerTaskStackListener(mTaskListener);
            mTasksRegistered = true;
        } catch (RemoteException | RuntimeException e) {
            Log.w(TAG, "Could not register task listener", e);
        }
    }

    @Override
    public void onDestroy() {
        mStopped = true;
        if (mReceiverRegistered) {
            PartsGuard.run("receiver cleanup", () -> unregisterReceiver(mReceiver));
        }
        try {
            if (mTasksRegistered) mTasks.unregisterTaskStackListener(mTaskListener);
        } catch (RemoteException | RuntimeException e) {
            Log.w(TAG, "Could not unregister task listener", e);
        }
        mWorker.removeCallbacksAndMessages(null);
        mWorker.post(this::restoreDefaults);
        mThread.quitSafely();
        super.onDestroy();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        mWorker.post(() -> {
            mPreviousApp = null;
            mUpdate.run();
        });
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
