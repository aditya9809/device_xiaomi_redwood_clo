/*
 * Copyright (C) 2021 Chaldeaprjkt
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

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

import androidx.annotation.Nullable;

import org.lineageos.settings.dcdimming.DcDimmingActivity;
import org.lineageos.settings.dcdimming.DcDimmingTileService;
import org.lineageos.settings.refreshrate.RefreshActivity;
import org.lineageos.settings.refreshrate.RefreshTileService;

public class TileEntryActivity extends Activity {
    private static final String TAG = "TileEntryActivity";

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ComponentName source = getIntent().getParcelableExtra(
                Intent.EXTRA_COMPONENT_NAME, ComponentName.class);
        if (new ComponentName(this, RefreshTileService.class).equals(source)) {
            openActivitySafely(new Intent(this, RefreshActivity.class));
        } else if (new ComponentName(this, DcDimmingTileService.class).equals(source)) {
            openActivitySafely(new Intent(this, DcDimmingActivity.class));
        } else {
            openActivitySafely(new Intent(this, XiaomiPartsActivity.class));
        }
    }

    private void openActivitySafely(Intent dest) {
        try {
            dest.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_TASK_ON_HOME);
            finish();
            startActivity(dest);
        } catch (ActivityNotFoundException e) {
            Log.e(TAG, "No activity found for " + dest);
            finish();
        }
    }
}
