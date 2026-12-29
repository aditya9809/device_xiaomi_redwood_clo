/*
 * Copyright (C) 2015 The CyanogenMod Project
 *               2017-2019 The LineageOS Project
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

package org.lineageos.settings;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.os.UserManager;
import android.view.Display;
import android.view.Display.HdrCapabilities;

import org.lineageos.settings.dcdimming.DcDimmingUtils;
import org.lineageos.settings.thermal.ThermalUtils;

public class BootCompletedReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        // BOOT_COMPLETED and the manifest already gate delivery on unlock.
        // Recheck before touching credential-encrypted state during user switches.
        UserManager users = context.getSystemService(UserManager.class);
        if (users == null || !users.isUserUnlocked()) return;

        PartsGuard.run("app profiles", () -> ThermalUtils.startService(context));
        // At boot the panel already has its defaults. Avoid any panel write in safe mode.
        PartsGuard.run("DC dimming", () -> {
            if (!ProfileSwitch.safe(context)) DcDimmingUtils.restore(context);
        });
        PartsGuard.run("HDR override", () -> {
            if (ProfileSwitch.safe(context)) return;
            DisplayManager dm = context.getSystemService(DisplayManager.class);
            if (dm == null || dm.getDisplay(Display.DEFAULT_DISPLAY) == null) return;
            dm.overrideHdrTypes(Display.DEFAULT_DISPLAY, new int[] {
                    HdrCapabilities.HDR_TYPE_DOLBY_VISION, HdrCapabilities.HDR_TYPE_HDR10,
                    HdrCapabilities.HDR_TYPE_HLG, HdrCapabilities.HDR_TYPE_HDR10_PLUS});
        });
    }
}
