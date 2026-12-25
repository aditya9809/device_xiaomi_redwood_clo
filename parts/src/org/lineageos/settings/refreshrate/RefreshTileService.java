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

import android.hardware.display.DisplayManager;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.view.Display;

import java.util.SortedSet;
import java.util.TreeSet;

public class RefreshTileService extends TileService {
    private void refresh(boolean cycle) {
        Tile tile = getQsTile();
        if (tile == null) return;
        Display display = getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        SortedSet<Integer> rates = new TreeSet<>();
        if (display != null) {
            Display.Mode active = display.getMode();
            for (Display.Mode mode : display.getSupportedModes()) {
                if (mode.getPhysicalWidth() == active.getPhysicalWidth()
                        && mode.getPhysicalHeight() == active.getPhysicalHeight()) {
                    rates.add(Math.round(mode.getRefreshRate()));
                }
            }
        }
        for (int blocked : getResources().getIntArray(
                org.lineageos.settings.R.array.refresh_rate_tile_blocklist)) {
            rates.remove(blocked);
        }
        if (rates.size() < 2) {
            tile.setState(Tile.STATE_UNAVAILABLE);
            tile.updateTile();
            return;
        }
        RefreshPolicy.Range range = RefreshUtils.read(this);
        if (cycle) {
            RefreshUtils.apply(this, range, range.next(rates));
            range = RefreshUtils.read(this);
        }
        int min = Math.max(rates.first(), Math.round(range.min));
        int max = range.peak > 0 ? Math.round(range.peak) : rates.last();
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
