// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

import android.app.ActivityManager;
import android.app.Application;
import android.app.ApplicationExitInfo;

/** Inspect Android's exit records once before receivers and services can apply profiles. */
public final class PartsApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        PartsGuard.run("crash recovery", () -> {
            if (ProfileSwitch.safe(this)) return;
            RecoveryPolicy policy = new RecoveryPolicy(System.currentTimeMillis(),
                    ProfileSwitch.acknowledged(this));
            for (ApplicationExitInfo exit : getSystemService(ActivityManager.class)
                    .getHistoricalProcessExitReasons(getPackageName(), 0, 16)) {
                // Other platform packages share the system UID.
                if (!getPackageName().equals(exit.getProcessName())) continue;
                int reason = exit.getReason();
                if (policy.add(exit.getTimestamp(), reason == ApplicationExitInfo.REASON_CRASH
                        || reason == ApplicationExitInfo.REASON_CRASH_NATIVE
                        || reason == ApplicationExitInfo.REASON_ANR)) {
                    ProfileSwitch.recover(this);
                    return;
                }
            }
        });
        PartsGuard.run("media presets", () -> MediaTone.refresh(this));
    }
}
