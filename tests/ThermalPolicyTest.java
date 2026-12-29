// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings.thermal;

public class ThermalPolicyTest {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    public static void main(String[] args) {
        for (int mask = 0; mask < 16; mask++) {
            boolean allowed = ThermalPolicy.allowProfiles((mask & 1) != 0, (mask & 2) != 0,
                    (mask & 4) != 0, (mask & 8) != 0);
            check(allowed == (mask == 11));
        }
        ThermalPolicy p = new ThermalPolicy(null);
        check(!p.isEmpty() && new ThermalPolicy("broken").isEmpty());
        check(p.state(null) == 0 && ThermalPolicy.scene(0).equals("0"));
        check(p.state("com.android.camera") == 2 && p.state("com.google.android.dialer") == 3);
        check(p.state("android.camera") == 0);
        check(new ThermalPolicy("broken").state("app") == 0);
        p = new ThermalPolicy(p.update("org.example.game", 4));
        p = new ThermalPolicy(p.update("example.game", 1));
        check(p.state("org.example.game") == 4 && p.state("example.game") == 1);
        p = new ThermalPolicy(p.update("example.game", 0));
        check(p.state("org.example.game") == 4 && p.state("example.game") == 0);
        check(ThermalPolicy.scene(-1).equals("0") && ThermalPolicy.scene(99).equals("0"));
        System.out.println("Thermal profile and power-state checks passed");
    }
}
