// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

public final class MotionSessionTest {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    public static void main(String[] args) {
        MotionSession session = new MotionSession();
        session.begin(1_000_000L);
        check(Double.isNaN(session.rate()));
        for (int i = 1; i <= 60; i++) session.sample(1_000_000L + i * 5_000_000L);
        check(session.rate() == 200);
        session.sample(301_000_000L); // duplicate
        session.sample(570_000_000L); // stationary gap
        check(session.rate() == 200);
        session.frame(500, 10, 8, 0);
        session.frame(2_000_000, 8, 8, 0);
        session.finish(600_000_000L);
        session.frame(610_000_000, 20, 8, 0);
        session.frame(550_000_000, 11, 8, 2);
        check(session.frames == 2 && session.overBudget == 1);
        check(session.longest == 11 && session.missing == 2);
        session.begin(700_000_000L);
        session.frame(555_000_000, 17, 8, 0);
        check(session.frames == 0 && Double.isNaN(session.rate()));
        System.out.println("Touch sample and frame window checks passed");
    }
}
