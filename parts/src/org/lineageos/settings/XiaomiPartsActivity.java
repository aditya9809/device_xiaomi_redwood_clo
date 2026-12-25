// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

import android.content.Intent;
import android.os.Bundle;
import android.view.MenuItem;

import androidx.preference.Preference;
import androidx.preference.PreferenceFragment;

import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity;

import org.lineageos.settings.dcdimming.DcDimmingActivity;
import org.lineageos.settings.dcdimming.DcDimmingUtils;
import org.lineageos.settings.refreshrate.RefreshActivity;
import org.lineageos.settings.speaker.ClearSpeakerActivity;
import org.lineageos.settings.thermal.ThermalSettingsActivity;

public class XiaomiPartsActivity extends CollapsingToolbarBaseActivity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state == null) {
            getFragmentManager().beginTransaction()
                    .replace(com.android.settingslib.collapsingtoolbar.R.id.content_frame,
                            new PartsFragment())
                    .commit();
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    public static class PartsFragment extends PreferenceFragment {
        private Preference mDimming;

        @Override
        public void onCreatePreferences(Bundle state, String rootKey) {
            setPreferencesFromResource(R.xml.xiaomi_parts, rootKey);
            link("open_refresh", RefreshActivity.class);
            mDimming = link("open_dc", DcDimmingActivity.class);
            link("open_thermal", ThermalSettingsActivity.class);
            link("open_speaker", ClearSpeakerActivity.class);
        }

        private Preference link(String key, Class<?> target) {
            Preference row = findPreference(key);
            row.setIntent(new Intent(getActivity(), target));
            return row;
        }

        @Override
        public void onResume() {
            super.onResume();
            boolean supported = DcDimmingUtils.isSupported();
            mDimming.setEnabled(supported);
            mDimming.setSummary(supported ? R.string.dc_dimming_summary
                    : R.string.xiaomi_parts_dc_unavailable);
        }
    }
}
