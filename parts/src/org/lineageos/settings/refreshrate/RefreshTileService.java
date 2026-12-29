/*
 * Copyright (C) 2021 crDroid Android Project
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

package org.lineageos.settings.refreshrate;

import org.lineageos.settings.ProfileSwitch;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import java.util.SortedSet;

public class RefreshTileService extends TileService {
    private void refresh(boolean cycle) {
        Tile tile = getQsTile();
        if (tile == null) return;
        SortedSet<Integer> rates;
        RefreshPolicy.Range range;
        try {
            rates = RefreshUtils.supportedRates(this);
            if (ProfileSwitch.safe(this) || rates.size() < 2) {
                tile.setState(Tile.STATE_UNAVAILABLE);
                tile.updateTile();
                return;
            }
            synchronized (RefreshUtils.class) {
                range = RefreshUtils.read(this);
                if (cycle) {
                    RefreshUtils.apply(this, range, range.next(rates));
                    range = RefreshUtils.read(this);
                }
            }
        } catch (RuntimeException e) {
            android.util.Log.w("RefreshTile", "Unable to change refresh rate", e);
            tile.setState(Tile.STATE_UNAVAILABLE);
            tile.updateTile();
            return;
        }
        int min = Math.min(rates.last(), Math.max(rates.first(), Math.round(range.min)));
        int max = range.peak > 0 ? Math.min(rates.last(), Math.round(range.peak)) : rates.last();
        String label = min == max ? max + " Hz" : min + " – " + max + " Hz";
        tile.setContentDescription(label);
        tile.setSubtitle(label);
        tile.setState(min == max ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.updateTile();
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        refresh(false);
    }

    @Override
    public void onClick() {
        super.onClick();
        refresh(true);
    }
}
