// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

public final class SessionMonitorTest {
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }

    public static void main(String[] args) {
        for (int flags = 0; flags < 16; flags++) {
            check(SessionStats.canTrack((flags & 1) != 0, (flags & 2) != 0,
                    (flags & 4) != 0, (flags & 8) != 0) == (flags == 1));
        }
        SessionMonitor monitor = SessionMonitor.INSTANCE;
        monitor.select("game");
        monitor.battery(160, 200, 329, false);
        monitor.update(true, false, "other.game", 0);
        check(monitor.gameReport(1000).contains("Waiting"));
        monitor.update(true, false, "game", 1000);
        monitor.thermal(2);
        monitor.battery(74, 100, 398, false);
        monitor.update(true, false, "game", 30000);
        monitor.thermal(0);
        monitor.battery(72, 100, 367, false);
        monitor.update(false, false, null, 121000);
        String last = monitor.gameReport(300000);
        check(last.contains("2 min 0 s") && last.contains("80% → 72%"));
        check(last.contains("39.8 °C") && last.contains("Moderate"));

        monitor.update(true, false, null, 170000);
        check(monitor.idleReport().startsWith("No completed"));
        monitor.update(false, false, null, 180000);
        monitor.battery(74, 100, 310, true);
        monitor.update(false, false, null, 200000);
        monitor.battery(75, 100, 308, false);
        monitor.update(true, false, null, 240000);
        check(monitor.idleReport().contains("72% → 75%"));
        check(monitor.idleReport().contains("External power"));
        check(last.equals(monitor.gameReport(350000)));
        monitor.update(true, true, "game", 360000);
        check(!monitor.monitoring() && monitor.idleReport().startsWith("No completed"));
        check(!monitor.gameReport(360001).contains("80%"));
        monitor.select("new");
        monitor.battery(-1, 0, Integer.MIN_VALUE, false);
        monitor.update(true, false, "new", 400000);
        check(monitor.gameReport(401000).contains("Battery unavailable"));
        monitor.clear();
        check(!monitor.monitoring());
        System.out.println("Safe mode, smart idle and gaming session checks passed");
    }
}
