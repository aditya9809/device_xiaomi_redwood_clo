#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Run a build from the Calcite source root with temporary ROM changes.
set -euo pipefail
dir=$(cd "$(dirname "$0")" && pwd)
repos=()
patches=()
cleanup() {
    local i failed=0
    for ((i=${#repos[@]}-1; i>=0; i--)); do
        if ! git -C "${repos[i]}" apply --reverse "${patches[i]}"; then
            echo "Could not restore ${repos[i]}. Review its diff before syncing." >&2
            failed=1
        fi
    done
    if ((failed)); then exit 1; fi
}
trap cleanup EXIT

apply_tap() {
    local repo=$1 name=$2 patch
    if git -C "$repo" apply --reverse --check "$dir/$name-clean.patch" 2>/dev/null; then
        return
    fi
    for patch in "$dir/$name-tick.patch" "$dir/$name-upgrade.patch" "$dir/$name-clean.patch"; do
        if git -C "$repo" apply --check "$patch" 2>/dev/null; then
            git -C "$repo" apply "$patch"
            repos+=("$repo")
            patches+=("$patch")
            return
        fi
    done
    echo "Unrecognized $repo haptic code. Review the Calcite patch before building." >&2
    exit 1
}

apply_tap packages/apps/Launcher3 Launcher3
apply_tap frameworks/base frameworks_base
"$@"
