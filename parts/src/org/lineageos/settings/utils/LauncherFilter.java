// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings.utils;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import com.android.settingslib.applications.ApplicationsState;

import java.util.HashSet;
import java.util.Set;

/** ApplicationsState initializes the filter on its rebuild worker. */
public final class LauncherFilter implements ApplicationsState.AppFilter {
    private final PackageManager packages;
    private final Set<String> launchers = new HashSet<>();

    public LauncherFilter(PackageManager packages) {
        this.packages = packages;
    }

    @Override
    public void init() {
        launchers.clear();
        Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo info : packages.queryIntentActivities(intent, 0)) {
            launchers.add(info.activityInfo.packageName);
        }
    }

    @Override
    public boolean filterApp(ApplicationsState.AppEntry entry) {
        return launchers.contains(entry.info.packageName);
    }
}
