#!/usr/bin/env python3
"""Validate device wiring on the host. No phone or firmware execution required."""
import argparse
import json
from pathlib import Path
import re
import subprocess
import tempfile
import xml.etree.ElementTree as ET

from check import HERE, TOP, K, board, kernel, overlay, require


def radio(work):
    base, = (K / "dtb").glob("*.dtb")
    merged = work / "redwood.dtb"
    fragment = work / "redwood.dtbo"
    fragment.write_bytes(overlay((K / "dtbo.img").read_bytes()))
    subprocess.run(["fdtoverlay", "-i", base, "-o", merged, fragment], check=True)

    def prop(node, key, default=None):
        cmd = ["fdtget", "-t", "s"]
        if default is not None:
            cmd.extend(["-d", default])
        return subprocess.check_output(cmd + [merged, node, key], text=True).strip()

    for symbol, compatible, module in [
        ("icnss2", "qcom,wcn6750", "icnss2"),
        ("bluetooth", "qcom,wcn6750-bt", "btpower"),
        ("wpss_pas", "qcom,yupik-wpss-pas", "qcom_q6v5_pas"),
    ]:
        node = prop("/__symbols__", symbol)
        require(compatible in prop(node, "compatible").split(), node)
        require(prop(node, "status", "okay") in ("okay", "ok"), f"disabled {node}")
        driver = (K / "vendor_ramdisk" / (module + ".ko")).read_bytes()
        require(compatible.encode() + b"\0" in driver, f"{module} binding")
    require(prop(prop("/__symbols__", "wpss_pas"), "firmware-name") == "wpss.mdt", "WPSS firmware name")
    print("Merged DTB and drivers match WCN6750, Bluetooth and Yupik WPSS")


def wiring():
    device = (HERE / "device.mk").read_text()
    copies = re.findall(r'\$\(LOCAL_PATH\)/([^:\s$]+):', device)
    missing = [name for name in copies if not (HERE / name).is_file()]
    require(not missing, f"missing copy sources: {missing}")
    xml = list(HERE.rglob("*.xml"))
    for path in xml:
        ET.parse(path)
    print(f"{len(xml)} XML files parsed, {len(copies)} literal local copy sources present")
    cfg = "WCNSS_qcom_cfg.ini"
    location = "wlan/qca_cld/" + cfg
    bp = (HERE / "Android.bp").read_text()
    require(location.encode() in (K / "vendor_ramdisk/wlan.ko").read_bytes(), "WLAN lookup")
    require(f'installed_location: "firmware/{location}"' in bp and
            f'symlink_target: "/vendor/etc/wifi/{cfg}"' in bp and
            f"wifi/{cfg}:$(TARGET_COPY_OUT_VENDOR)/etc/wifi/{cfg}" in device, "WLAN path")
    lines = [s.strip() for s in (HERE / "wifi" / cfg).read_text().splitlines()
             if s.strip() and not s.lstrip().startswith("#")]
    keys = [s.split("=", 1)[0].strip() for s in lines if "=" in s]
    require(len(keys) == len(set(keys)) and lines[-1] == "END", "WLAN settings")
    init = (HERE / "rootdir/etc/init.target.rc").read_text()
    require("cnss-qca6490" not in init and " cnss2" not in init, "stale WLAN startup")
    fstab = (HERE / "rootdir/etc/fstab.qcom").read_text()
    for mount in ["/vendor/firmware_mnt", "/vendor/bt_firmware", "/mnt/vendor/persist"]:
        require(mount in fstab, f"missing {mount}")
    print("Wi-Fi configuration, driver lookup and firmware mount declarations passed")


def vendor(index):
    if index:
        data = json.loads(index.read_text())
        project = ET.parse(HERE / "manifests/redwood.xml").find(
            "project[@path='vendor/xiaomi/redwood']")
        require(not data["truncated"] and data["sha"] == project.get("revision"),
                "incomplete vendor index or wrong revision")
        paths = {item["path"] for item in data["tree"] if item["type"] == "blob"}
    else:
        root = TOP / "vendor/xiaomi/redwood"
        require((root / "proprietary").is_dir(), "sync vendor or pass --vendor-index")
        paths = {str(p.relative_to(root)) for p in root.rglob("*") if p.is_file()}
    expected = set()
    for line in (HERE / "proprietary-files.txt").read_text().splitlines():
        if line.strip() and not line.lstrip().startswith("#"):
            dest = re.split(r"[;|]", line.strip().lstrip("-"))[0].split(":")[-1]
            expected.add("proprietary/" + dest)
    require(expected <= paths, f"vendor paths missing: {sorted(expected - paths)}")
    print(f"{len(expected)} proprietary destination paths present (path check only)")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--vendor-index", type=Path, help="GitHub recursive Git tree JSON")
    args = parser.parse_args()
    kernel(board())
    wiring()
    with tempfile.TemporaryDirectory() as directory:
        radio(Path(directory))
    vendor(args.vendor_index)
