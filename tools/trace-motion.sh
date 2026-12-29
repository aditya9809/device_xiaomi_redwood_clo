#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Capture on one authorized device. No root or persistent setting changes.
set -euo pipefail
if [[ $# != 1 || -e "$1" || -L "$1" ]]; then
    echo "Usage: bash tools/trace-motion.sh NEW_OUTPUT.perfetto-trace" >&2
    exit 2
fi
umask 077
device=$(adb shell getprop ro.product.device | tr -d '\r')
[[ "$device" == redwood ]] || { echo "Expected redwood, found $device" >&2; exit 1; }
tmp=$(mktemp "$1.XXXXXX")
trap 'rm -f -- "$tmp"' EXIT
adb shell 'getprop ro.build.fingerprint; settings get system min_refresh_rate; settings get system peak_refresh_rate; settings get global transition_animation_scale; settings get global low_power'
echo "For 30 seconds, repeat the same app launch and swipe-home sequence." >&2
adb shell -T perfetto --txt -c - -o - > "$tmp" <<'CONFIG'
duration_ms: 30000
buffers { size_kb: 16384 fill_policy: RING_BUFFER }
data_sources { config { name: "android.surfaceflinger.frametimeline" } }
data_sources { config { name: "linux.process_stats" process_stats_config { scan_all_processes_on_start: true } } }
CONFIG
[[ -s "$tmp" ]] || { echo "No Perfetto data received" >&2; exit 1; }
mv -- "$tmp" "$1"
echo "Saved $1. Keep traces private. They can include app and layer names."
