#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Run from a device checkout or from the synced ROM root.
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
for jdk in "$root"/../../../prebuilts/jdk/jdk{21,17}/linux-x86; do
    if [[ -x "$jdk/bin/javac" ]]; then
        export PATH="$jdk/bin:$PATH"
        break
    fi
done
cd "$root"
out=$(mktemp -d)
trap 'rm -rf -- "$out"' EXIT
src=parts/src/org/lineageos/settings
javac -d "$out" "$src/refreshrate/RefreshPolicy.java" "$src/thermal/ThermalPolicy.java" \
    "$src/SessionStats.java" "$src/SessionMonitor.java" tests/SessionMonitorTest.java \
    "$src/ChargePolicy.java" tests/ChargePolicyTest.java \
    "$src"/{RecoveryPolicy,ReportBook,ProfileFormat,TouchGrid}.java tests/DailyTest.java \
    "$src/MotionSession.java" tests/MotionSessionTest.java \
    tests/RefreshPolicyTest.java tests/ThermalPolicyTest.java
java -cp "$out" org.lineageos.settings.MotionSessionTest
java -cp "$out" org.lineageos.settings.SessionMonitorTest
java -cp "$out" org.lineageos.settings.DailyTest
java -cp "$out" org.lineageos.settings.ChargePolicyTest
java -cp "$out" org.lineageos.settings.refreshrate.RefreshPolicyTest
java -cp "$out" org.lineageos.settings.thermal.ThermalPolicyTest
