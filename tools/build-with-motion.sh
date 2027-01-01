#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Invoke from a synced AOSPA root. Apply motion and gesture feedback for this build.
set -euo pipefail
tools=$(cd "$(dirname "$0")" && pwd)
patch="$tools/launcher-motion.patch"
launcher=packages/apps/Launcher3
if [[ ! -x ./rom-build.sh || ! -e "$launcher/.git" ]]; then
    echo "Run from a synced Calcite checkout with Launcher3." >&2
    exit 2
fi

# Catch profile regressions before touching the launcher checkout.
bash "$tools/check-profiles.sh"

apply() {
    git -C "$launcher" apply "$@" "$patch"
}
cleanup() {
    if ! apply --reverse; then
        echo "Launcher3 changed during the build. Check its diff before syncing." >&2
        exit 1
    fi
}

if apply --reverse --check 2>/dev/null; then
    echo "Launcher3 already has Redwood motion tuning. Leaving it in place."
else
    apply --check
    apply
    trap cleanup EXIT
fi
bash "$tools/haptics/with-soft-taps.sh" ./rom-build.sh redwood "$@"
