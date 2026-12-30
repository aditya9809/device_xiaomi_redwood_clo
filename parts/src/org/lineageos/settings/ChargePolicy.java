// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

/** User-initiated changes only. Let the ROM own charging and unplug handling. */
final class ChargePolicy {
    interface Controller {
        int mode();
        int limit();
        boolean enabled();
        boolean setMode(int value);
        boolean setLimit(int value);
        boolean setEnabled(boolean value);
    }

    final int mode, limit, limitMode;
    final boolean enabled;

    ChargePolicy(Controller service, int limitMode) {
        this.limitMode = limitMode;
        mode = service.mode();
        limit = service.limit();
        enabled = service.enabled();
    }

    boolean active() { return enabled && mode == limitMode; }

    boolean apply(Controller service, int value) {
        if (value != 0 && value != 80 && value != 85 && value != 90 && value != 95) return false;
        if (limitMode <= 0 || limit < 0 || limit > 100 || mode != service.mode()
                || limit != service.limit() || enabled != service.enabled()) return false;
        if (value == 0) return active() && service.setEnabled(false) && !service.enabled();
        boolean changedLimit = false, changedMode = false, changedEnabled = false;
        boolean verified = false;
        try {
            if (limit != value) {
                changedLimit = service.setLimit(value);
                if (!changedLimit || service.limit() != value) return false;
            }
            if (mode != limitMode) {
                changedMode = service.setMode(limitMode);
                if (!changedMode || service.mode() != limitMode) return false;
            }
            if (!enabled) {
                changedEnabled = service.setEnabled(true);
                if (!changedEnabled) return false;
            }
            verified = service.enabled() && service.mode() == limitMode && service.limit() == value;
            return verified;
        } finally {
            if (!verified) {
                // Best effort if the service disappears during a change.
                try { if (changedEnabled) service.setEnabled(false); } catch (RuntimeException ignored) {}
                try { if (changedMode) service.setMode(mode); } catch (RuntimeException ignored) {}
                try { if (changedLimit) service.setLimit(limit); } catch (RuntimeException ignored) {}
            }
        }
    }
}
