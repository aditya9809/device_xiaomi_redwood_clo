// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

public final class DailyTest {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    private static void reject(String data, boolean[] support) {
        try {
            ProfileFormat.decode(data, support);
            throw new AssertionError("Accepted an invalid profile");
        } catch (IllegalArgumentException expected) {}
    }

    private static void profiles() {
        boolean[] rates = {true, true, true, true};
        Map<String, Object> data = new HashMap<>();
        data.put("refresh_control", "refresh.mediuma.foo,:refresh.high=:refresh.extreme=com.game,");
        data.put("thermal_control", "thermal.benchmark=:thermal.camera=:thermal.dialer=:thermal.gaming=com.game,");
        data.put("com.game", "1,3,2,1");
        data.put("profiles_enabled", true);
        data.put("dc_dimming", true);
        data.put("refresh_last_peak", 120f);
        data.put("safe", "false");
        String encoded = ProfileFormat.from(data).encode();
        check(!encoded.contains("safe") && !encoded.contains("dc_dimming"));
        ProfileFormat decoded = ProfileFormat.decode(encoded, rates);
        check(decoded.entries().size() == 3 && decoded.encode().equals(encoded));
        check(ProfileFormat.decode(ProfileFormat.from(Map.of()).encode(), rates).entries().size() == 2);
        reject(encoded, new boolean[]{true, true, true, false});
        reject(encoded + "profiles_enabled\t1,2,1,1\n", rates);
        reject(encoded + "evil.app\t1,8,1,1\n", rates);
        reject(encoded + "com.game\t1,2,1,1\n", rates);
        reject(encoded.replace("com.game,", "com.game,com.game,"), rates);
        reject(encoded.replace("redwood", "other"), rates);
        reject(encoded.replace("a.foo", "/system/bin"), rates);
        reject(encoded.substring(0, encoded.length() - 1), rates);
        reject("X".repeat(65537), rates);
    }

    private static void reports() {
        LocalDateTime now = LocalDateTime.of(2026, 4, 12, 6, 30);
        LocalDate date = now.toLocalDate();
        ReportBook book = new ReportBook();
        book.battery(90, 310, false, 0, 0, now);
        book.battery(86, 315, false, 0, 4000, now);
        book.battery(86, 325, true, 12.5, 5000, now);
        book.battery(95, 405, true, Double.NaN, 500000, now);
        book.battery(95, 398, false, 0, 605000, now);
        check(book.history().contains("86% → 95%") && book.history().contains("10 min"));
        check(book.summary(date).contains("4 percentage points"));
        check(book.summary(date).contains("warmed up"));
        check(book.history().contains("peak net"));
        book.battery(-1, -20, false, 0, 606000, now);
        book.battery(76, 300, false, 0, 608000, now);
        check(book.summary(date).contains("4 percentage points"));

        SessionStats idle = new SessionStats(0, 90);
        idle.sample(70, 340, 0, false);
        book.finish(false, idle, 8 * 3600000, now.withHour(20));
        check(!book.summary(date).contains("Overnight"));
        book.finish(false, idle, 8 * 3600000, now);
        check(book.summary(date).contains("Overnight   8 h 0 min  ·  20 points lost"));
        check(book.summary(date).contains("background battery use"));
        String old = book.encode();
        idle.sample(72, 340, 0, true);
        idle.sample(70, 340, 0, false);
        book.finish(false, idle, 8 * 3600000, now);
        check(old.equals(book.encode()));
        book.finish(false, new SessionStats(0, -1), 8 * 3600000, now);
        check(old.equals(book.encode()));
        SessionStats game = new SessionStats(0, 80);
        game.sample(72, 409, 3, false);
        book.finish(true, game, 1000000, now);
        check(book.summary(date).contains("40.9 °C") && book.summary(date).contains("Severe"));
        check(book.summary(date).contains("lower game frame cap"));
        String saved = book.encode();
        check(ReportBook.load("bad\n+xx\n" + saved, date).encode().equals(saved));
        check(ReportBook.load(saved, date.plusDays(7)).encode().isEmpty());
        for (int i = 0; i < 10; i++) {
            book.battery(10, 310, true, 0, i * 60000L, now.plusDays(1));
            book.battery(11, 310, false, 0, i * 60000L + 30000, now.plusDays(1));
        }
        check(book.history().split("\n\n").length == 7 && book.history().contains("Net power unavailable"));
        for (int i = 2; i < 20; i++) book.finish(true, game, 60000, now.plusDays(i));
        check(book.encode().lines().count() == 7);
    }

    private static void session() {
        SessionMonitor monitor = SessionMonitor.INSTANCE;
        int[] counts = {0, 0};
        monitor.listen((game, stats, now) -> counts[game ? 0 : 1]++);
        monitor.select("com.game", true);
        monitor.update(true, false, "other", 0);
        check(!monitor.temporary("other") && monitor.monitoring());
        monitor.update(true, false, "com.game", 1000);
        check(monitor.temporary("com.game"));
        monitor.explain("com.game", "Battery Saver");
        monitor.update(true, false, "launcher", 2000);
        check(!monitor.monitoring() && !monitor.temporary("com.game"));
        monitor.update(true, false, "com.game", 3000);
        check(monitor.gameReport(4000).contains("Battery Saver") && counts[0] == 1);
        monitor.select("com.game", true);
        monitor.update(true, false, "com.game", 5000);
        monitor.update(false, false, null, 10000);
        monitor.update(true, false, null, 70000);
        check(counts[1] == 1 && counts[0] == 2 && !monitor.monitoring());
        monitor.select("com.game");
        monitor.update(true, false, "com.game", 71000);
        check(!monitor.temporary("com.game"));
        monitor.update(true, true, "com.game", 72000);
        check(!monitor.monitoring() && counts[0] == 2);
        monitor.listen(null);
    }

    public static void main(String[] args) {
        RecoveryPolicy policy = new RecoveryPolicy(900000, 0);
        check(!policy.add(100000, true) && !policy.add(400000, false));
        check(!policy.add(400000, true) && !policy.add(600000, true));
        check(!policy.add(901000, true) && policy.add(800000, true));
        policy = new RecoveryPolicy(900000, 700000);
        check(!policy.add(400000, true) && !policy.add(600000, true) && !policy.add(800000, true));
        TouchGrid grid = new TouchGrid();
        grid.add(1, 1, 0, 0);
        grid.add(-1, 1, 2, 2);
        grid.add(Float.NaN, 0, 5, 5);
        check(grid.covered == 0);
        for (int i = 0; i < 40; i++) grid.add(99, 99, 100, 100);
        check(grid.hits[119] == 12 && grid.covered == 1);
        grid.clear();
        check(grid.covered == 0 && grid.hits[119] == 0);
        profiles();
        reports();
        session();
        System.out.println("Daily reports, recovery, touch coverage, backup and temporary gaming checks passed");
    }
}
