// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

final class RecoveryPolicy {
    private static final long WINDOW = 10 * 60_000L;
    private final long since, now;
    private int faults;

    RecoveryPolicy(long now, long acknowledged) {
        this.now = now;
        since = Math.max(now - WINDOW, acknowledged > now ? 0 : acknowledged);
    }

    boolean add(long timestamp, boolean appFault) {
        if (appFault && timestamp > since && timestamp <= now) faults++;
        return faults >= 3;
    }
}
