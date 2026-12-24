// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings.refreshrate;

import java.util.Arrays;
import java.util.TreeSet;
import org.lineageos.settings.refreshrate.RefreshPolicy.Range;

public class RefreshPolicyTest {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    private static void transition(Range from, Range to) {
        float[] actual = {from.min, from.peak};
        from.transitionTo(to, (peak, value) -> {
            int i = peak ? 1 : 0;
            check(actual[i] != value);
            actual[i] = value;
            check(actual[0] <= actual[1]);
        });
        check(actual[0] == to.min && actual[1] == to.peak);
    }

    public static void main(String[] args) {
        RefreshPolicy profiles = new RefreshPolicy(
                "refresh.mediumorg.example.game,:refresh.high=com.test,:refresh.extreme=");
        check(profiles.peak("example.game") == 0);
        profiles.set("example.game", 3);
        profiles.set("com.test", 0);
        profiles = new RefreshPolicy(profiles.encode());
        check(profiles.peak("org.example.game") == 60);
        check(profiles.peak("example.game") == 120);
        check(profiles.peak("com.test") == 0);
        check(new RefreshPolicy("broken").isEmpty());
        check(new RefreshPolicy(null).isEmpty());

        Range adaptive = new Range(60, 120);
        Range fixed = new Range(120, 120);
        check(adaptive.override(90).min == 60);
        check(fixed.override(60).min == 60);
        check(fixed.override(0) == fixed);
        TreeSet<Integer> modes = new TreeSet<>(Arrays.asList(120, 60, 90, 90));
        Range current = adaptive;
        for (int expected : new int[]{120, 90, 60, 120}) {
            Range next = current.next(modes);
            transition(current, next);
            check(next.peak == expected);
            current = next;
        }
        check(current.min == 60);
        check(current.next(new TreeSet<>()) == current);
        for (int lo : modes) for (int hi : modes) {
            if (lo > hi) continue;
            Range base = new Range(lo, hi);
            for (int hz : modes) {
                transition(base, base.override(hz));
                transition(base.override(hz), base);
                transition(base, base);
            }
        }
        System.out.println("Refresh policy checks passed");
    }
}
