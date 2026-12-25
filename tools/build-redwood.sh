#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Run from the extracted source kit, with a dedicated build directory.
set -euo pipefail
kit=$(cd "$(dirname "$0")/.." && pwd)
if [[ $# -lt 1 || $# -gt 2 || ! -f "$kit/REVISION" ]]; then
    echo "Usage: bash tools/build-redwood.sh /path/to/dedicated-build-dir [userdebug|user] (from source kit)" >&2
    exit 2
fi
variant=${2:-userdebug}
case "$variant" in
    userdebug|user) ;;
    *) echo "Expected userdebug or user" >&2; exit 2 ;;
esac
for tool in repo git python3 make readelf fdtoverlay fdtget; do
    command -v "$tool" >/dev/null || { echo "Missing $tool" >&2; exit 1; }
done
revision=$(cat "$kit/REVISION")
[[ $revision =~ ^[0-9a-f]{40}$ ]] || exit 1
mkdir -p "$1"
cd "$1"
if [[ ! -f .redwood-kit ]]; then
    if [[ -n $(ls -A) ]]; then
        echo "Choose an empty build directory. Existing checkout left untouched." >&2
        exit 1
    fi
    echo "$revision" > .redwood-kit
fi
[[ $(cat .redwood-kit) == "$revision" ]] || { echo "Different kit revision" >&2; exit 1; }
stamp=$(date -u +%Y%m%dT%H%M%SZ)
device=device/xiaomi/redwood
build() {
    df -h .
    repo init -u https://github.com/AOSPA/manifest -b calcite
    mkdir -p .repo/local_manifests
    python3 - "$kit/manifests/redwood.xml" "$revision" <<'PYTHON'
import sys
import xml.etree.ElementTree as ET
tree = ET.parse(sys.argv[1])
project = tree.find("project[@path='device/xiaomi/redwood']")
project.set("revision", sys.argv[2])
project.set("upstream", "refs/heads/clo-7.3")
tree.write(".repo/local_manifests/redwood.xml", encoding="utf-8", xml_declaration=True)
PYTHON
    repo sync --current-branch --no-tags -j4
    if [[ $(git -C "$device" rev-parse HEAD) != "$revision" ]]; then
        echo "Unexpected device revision" >&2
        return 1
    fi
    repo manifest -r -o "redwood-$stamp.xml"
    python3 -B "$device/tools/check_hardware.py"
    bash "$device/tools/build-with-motion.sh" -t "$variant"
}
exec > >(tee "redwood-$stamp.log") 2>&1
build
