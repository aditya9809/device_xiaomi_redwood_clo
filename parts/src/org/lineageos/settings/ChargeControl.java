// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.os.UserHandle;
import android.widget.Toast;

/** Optional Calcite framework API, kept out of the class path of other ROMs. */
final class ChargeControl implements ChargePolicy.Controller {
    private final Object health;
    private final ChargePolicy policy;

    static ChargeControl find(Context context) {
        if (UserHandle.myUserId() != UserHandle.USER_SYSTEM || ProfileSwitch.safe(context)) return null;
        try {
            return new ChargeControl(context);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    private ChargeControl(Context context) throws ReflectiveOperationException {
        Class<?> type = Class.forName("com.android.internal.lineage.health.HealthInterface");
        health = type.getMethod("getInstance", Context.class).invoke(null, context.getApplicationContext());
        if (!(boolean) get("isChargingControlSupported")) throw new UnsupportedOperationException();
        policy = new ChargePolicy(this, type.getField("MODE_LIMIT").getInt(null));
    }

    private Object get(String name) {
        try {
            return health.getClass().getMethod(name).invoke(health);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private boolean set(String name, Class<?> type, Object value) {
        try {
            return (boolean) health.getClass().getMethod(name, type).invoke(health, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override public int mode() { return (int) get("getMode"); }
    @Override public int limit() { return (int) get("getLimit"); }
    @Override public boolean enabled() { return (boolean) get("getEnabled"); }
    @Override public boolean setLimit(int limit) { return set("setLimit", int.class, limit); }
    @Override public boolean setEnabled(boolean enable) { return set("setEnabled", boolean.class, enable); }
    @Override public boolean setMode(int mode) { return set("setMode", int.class, mode); }

    String description() {
        return policy.active() ? "Limit set to " + policy.limit + "%"
                : policy.enabled ? "System charging schedule active" : "Choose a system charge limit";
    }

    void choose(Activity host) {
        String[] options = policy.active()
                ? new String[]{"80%", "85%", "90%", "95%", "Turn off the limit"}
                : new String[]{"80%", "85%", "90%", "95%"};
        new AlertDialog.Builder(host).setTitle("Charging limit").setItems(options, (d, index) -> {
            int value = index == 4 ? 0 : 80 + index * 5;
            new AlertDialog.Builder(host)
                    .setTitle(value == 0 ? "Turn off the limit?" : "Limit charging to " + value + "%?")
                    .setMessage(value == 0 ? "This disables the system charging control."
                            : "This replaces any active schedule. The limit is a system setting "
                                    + "and stays active after reboot or Xiaomi Parts safe mode.")
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton("Apply", (dialog, which) -> {
                        boolean ok = PartsGuard.run("charging limit", () -> {
                            if (ProfileSwitch.safe(host) || !(boolean) get("isChargingControlSupported")
                                    || !policy.apply(this, value)) {
                                throw new IllegalStateException("Could not verify charging control");
                            }
                        });
                        Toast.makeText(host, ok ? "System setting verified"
                                : "Change unverified. Check system battery settings.", Toast.LENGTH_LONG).show();
                        host.recreate();
                    }).show();
        }).setNegativeButton(android.R.string.cancel, null).show();
    }
}
