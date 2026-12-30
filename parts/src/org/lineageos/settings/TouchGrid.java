// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

/** Fixed-size hit counts only. No retained paths or global input. */
final class TouchGrid {
    static final int COLS = 12, ROWS = 10;
    final int[] hits = new int[COLS * ROWS];
    int covered;

    void clear() {
        java.util.Arrays.fill(hits, 0);
        covered = 0;
    }

    void add(float x, float y, int width, int height) {
        if (!(x >= 0 && x < width && y >= 0 && y < height)) return;
        int col = Math.min(COLS - 1, (int) (COLS * x / width));
        int row = Math.min(ROWS - 1, (int) (ROWS * y / height));
        int index = col + COLS * row;
        if (hits[index] == 0) covered++;
        if (hits[index] < 12) hits[index]++;
    }
}
