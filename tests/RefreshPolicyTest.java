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

        RefreshPolicy.Downshift gate = new RefreshPolicy.Downshift();
        check(gate.waitMs("game", 60, 120, 0, 1) == 433);
        check(gate.waitMs("game", 60, 120, 100, 1) == 333);
        check(gate.waitMs("game", 60, 120, 433, 1) == 0);
        check(gate.waitMs("camera", 90, 120, 450, 1) == 433);
        check(gate.waitMs(null, 0, 120, 470, 1) == 0);
        check(gate.waitMs("camera", 90, 120, 490, 0.5f) == 217);
        check(gate.waitMs("camera", 90, 120, 500, 0) == 0);
        check(gate.waitMs("game", 120, 60, 520, 1) == 0);
        check(gate.waitMs("game", 60, 60, 530, 1) == 0);
        check(gate.waitMs("game", 60, 0, 600, 10) == 433);
        check(gate.waitMs("game", 90, 120, 800, 1) == 433);
        Range defaults = new Range(0, 120, true, true);
        check(defaults.override(120).matches(defaults));
        check(defaults.override(60).defaultMin && !defaults.override(60).defaultPeak);
        check(!defaults.matches(new Range(0, 120)));
        StringBuilder order = new StringBuilder();
        new Range(120, 0).transitionTo(new Range(60, 60),
                (peak, hz) -> order.append(peak ? "P" : "M"));
        check(order.toString().equals("MP"));
        Range adaptive = new Range(60, 120);
        Range fixed = new Range(120, 120);
        check(adaptive.override(90).min == 60);
        check(fixed.override(60).min == 60);
        check(fixed.override(0) == fixed);
        TreeSet<Integer> modes = new TreeSet<>(Arrays.asList(120, 60, 90, 90));
        check(RefreshPolicy.supports(0, modes) && RefreshPolicy.supports(2, modes));
        check(!RefreshPolicy.supports(2, new TreeSet<>(Arrays.asList(60, 120))));
        check(!RefreshPolicy.supports(-1, modes) && !RefreshPolicy.supports(4, modes));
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
