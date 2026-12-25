// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

import android.util.Log;

/** Keep an optional device feature from terminating the shared Parts process. */
public final class PartsGuard {
    private PartsGuard() {}

    public static boolean run(String feature, Runnable action) {
        try {
            action.run();
            return true;
        } catch (RuntimeException | LinkageError e) {
            Log.w("XiaomiParts", "Skipping " + feature, e);
            return false;
        }
    }
}
