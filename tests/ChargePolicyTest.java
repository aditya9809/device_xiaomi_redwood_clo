// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

public final class ChargePolicyTest implements ChargePolicy.Controller {
    private int mode = 1, limit = 100;
    private boolean enabled, rejectMode, rejectEnable;

    public int mode() { return mode; }
    public int limit() { return limit; }
    public boolean enabled() { return enabled; }
    public boolean setMode(int value) {
        if (rejectMode) return false;
        mode = value;
        return true;
    }
    public boolean setLimit(int value) { limit = value; return true; }
    public boolean setEnabled(boolean value) {
        if (rejectEnable) return false;
        enabled = value;
        return true;
    }

    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }

    public static void main(String[] args) {
        ChargePolicyTest c = new ChargePolicyTest();
        ChargePolicy before = new ChargePolicy(c, 3);
        check(!before.apply(c, 0) && !before.apply(c, 20));
        c.rejectMode = true;
        check(!before.apply(c, 80) && c.limit == 100 && c.mode == 1);
        c.rejectMode = false;
        c.rejectEnable = true;
        check(!before.apply(c, 85) && c.limit == 100 && c.mode == 1 && !c.enabled);
        c.rejectEnable = false;
        check(before.apply(c, 90) && c.limit == 90 && c.mode == 3 && c.enabled);
        check(!before.apply(c, 95)); // another change invalidates the old dialog
        check(new ChargePolicy(c, 3).apply(c, 95) && c.limit == 95);
        check(new ChargePolicy(c, 3).apply(c, 0) && !c.enabled);
        System.out.println("Charging limit and rollback checks passed");
    }
}
