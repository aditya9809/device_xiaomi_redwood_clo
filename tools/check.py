#!/usr/bin/env python3
"""Host checks against Suvkernel's actual artifacts. Does not execute device code."""
from graphlib import TopologicalSorter
import hashlib
from pathlib import Path
import re
import struct
import subprocess
import zlib

HERE = Path(__file__).resolve().parents[1]
TOP = HERE.parents[2]
K = HERE.parent / "redwood-kernel-7.3"


def require(ok, reason):
    if not ok:
        raise ValueError(reason)


def board():
    # Only evaluate device declarations. The ROM and vendor includes need Soong.
    lines = (HERE / "BoardConfig.mk").read_text().splitlines()
    source = "\n".join(line for line in lines if not line.lstrip().startswith(("include ", "-include ")))
    source += """
.PHONY: inspect
inspect:
	@$(foreach var,$(sort $(filter AB_OTA_% BOARD_% TARGET_%,$(.VARIABLES))),$(info $(var)=$($(var))))true
"""
    rows = subprocess.check_output(["make", "-s", "-f", "-", "inspect"],
                                   input=source, cwd=TOP, text=True)
    return dict(row.split("=", 1) for row in rows.splitlines() if "=" in row)


def overlay(data):
    magic, total, header, stride, count, start, page, version = struct.unpack_from(">8I", data)
    require(magic == 0xd7b7ab1e and header == 32 and count == 1 and version == 0
            and stride == 32 and start == header and start + stride <= total <= len(data),
            "unexpected DTBO table")
    length, offset = struct.unpack_from(">II", data, start)
    require(offset >= start + stride and offset + length <= total, "DTBO bounds")
    raw = data[offset:offset + length]
    require(struct.unpack_from(">II", raw) == (0xd00dfeed, length)
            and b"xiaomi,redwood\0" in raw, "wrong board overlay")
    return raw


def runtime_config(image, load):
    # The Android 17 post-boot script expects sched-wlt and mmd-managed zram.
    start = image.find(b"IKCFG_ST")
    require(start >= 0, "missing embedded kernel configuration")
    config = set(zlib.decompress(image[start + 8:], wbits=31).decode().splitlines())
    required = {
        "CONFIG_ANDROID_BINDER_IPC_RUST=y", "CONFIG_COMPAT=y",
        "CONFIG_SECURITY_SELINUX=y", "CONFIG_DM_VERITY=y", "CONFIG_DM_USER=y",
        "CONFIG_DM_DEFAULT_KEY=y", "CONFIG_DM_SNAPSHOT=y",
        "CONFIG_BPF_SYSCALL=y", "CONFIG_BPF_JIT=y", "CONFIG_CGROUP_BPF=y",
        "CONFIG_NET_CLS_BPF=y", "CONFIG_NET_ACT_BPF=y", "CONFIG_NET_SCH_INGRESS=y",
        "CONFIG_NETFILTER_XT_MATCH_BPF=y", "CONFIG_TUN=y",
        "CONFIG_CPU_FREQ_DEFAULT_GOV_SCHEDUTIL=y", "CONFIG_UCLAMP_TASK_GROUP=y",
        "CONFIG_PSI=y", "CONFIG_MEMCG=y", "CONFIG_LRU_GEN=y", "CONFIG_LRU_GEN_WALKS_MMU=y",
        "CONFIG_ZRAM=m", "CONFIG_ZRAM_BACKEND_LZ4=y", "CONFIG_ZRAM_BACKEND_ZSTD=y",
        "CONFIG_ZRAM_MULTI_COMP=y", "CONFIG_ZRAM_TRACK_ENTRY_ACTIME=y",
    }
    require(required <= config, f"missing runtime options: {sorted(required - config)}")
    modules = {"scmi-clk.ko", "sched-cass.ko", "zram.ko", "zsmalloc.ko", "sched-wlt.ko", "xiaomi_touch.ko"}
    require(modules <= set(load), f"missing runtime modules: {sorted(modules - set(load))}")
    require("sched-walt.ko" not in load, "review sched-wlt policy before loading WALT")
    print("Kernel scheduler, touch, MGLRU and zram configuration checks passed")


def boot_layout(b):
    partitions = set(b["AB_OTA_PARTITIONS"].split())
    dynamic = set(b["BOARD_QTI_DYNAMIC_PARTITIONS_PARTITION_LIST"].split())
    required = dynamic | {"boot", "vendor_boot", "dtbo", "vbmeta", "vbmeta_system"}
    require(b["AB_OTA_UPDATER"] == "true" and required <= partitions,
            f"incomplete A/B configuration, missing {required - partitions}")
    require(set(b["BOARD_AVB_VBMETA_SYSTEM"].split()) <= dynamic,
            "vbmeta_system contains an unknown logical partition")
    fstab = TOP / b["TARGET_RECOVERY_FSTAB"]
    rows = [line.split() for line in fstab.read_text().splitlines()
            if line.strip() and not line.lstrip().startswith("#")]
    logical = {r[0] for r in rows if "logical" in r[4].split(",")}
    require(logical == dynamic, f"fstab/super mismatch: {logical ^ dynamic}")
    for src, mount, _, _, options in rows:
        flags = set(options.split(","))
        if src in dynamic:
            require({"slotselect", "first_stage_mount"} <= flags and
                    any(f == "avb" or f.startswith("avb=") for f in flags), mount)
        if mount in {"/vendor/firmware_mnt", "/vendor/dsp", "/vendor/bt_firmware"}:
            require("slotselect" in flags, f"unslotted firmware: {mount}")
    print("A/B partition list, logical mounts and firmware slot flags agree")


def kernel(b):
    boot_layout(b)
    for row in (HERE / "tests/kernel.sha256").read_text().splitlines():
        digest, name = row.split("  ", 1)
        require(hashlib.sha256((K / name).read_bytes()).hexdigest() == digest, f"hash: {name}")
    info = dict(line.split("=", 1) for line in (K / "build-info.txt").read_text().splitlines())
    require((TOP / b["TARGET_BOARD_KERNEL_HEADERS"] / "linux").is_dir(), "missing headers")
    require(b["TARGET_PREBUILT_KERNEL"] + ":kernel" in (HERE / "device.mk").read_text(),
            "device.mk and BoardConfig.mk disagree on Image")
    image = (TOP / b["TARGET_PREBUILT_KERNEL"]).read_bytes()
    require(image[56:60] == b"ARM\x64" and b"Linux version " + info["release"].encode() in image,
            "wrong kernel image")
    dtb, = (TOP / b["BOARD_PREBUILT_DTBIMAGE_DIR"]).glob("*.dtb")
    require(b"qcom,yupik\0" in dtb.read_bytes(), "wrong SoC")
    dtbo = (TOP / b["BOARD_PREBUILT_DTBOIMAGE"]).read_bytes()
    require(len(dtbo) < int(b["BOARD_DTBOIMG_PARTITION_SIZE"]), "overlay too large")
    overlay(dtbo)
    modules = [TOP / f for f in b["BOARD_VENDOR_RAMDISK_KERNEL_MODULES"].split()]
    load = b["BOARD_VENDOR_RAMDISK_KERNEL_MODULES_LOAD"].split()
    require(len(modules) == int(info["modules"]), "module count")
    require(len(load) == len(set(load)) and set(load) <= {p.name for p in modules}
            and "rust_binder.ko" not in load, "invalid modules.load")
    runtime_config(image, load)
    names, dependencies = set(), set()
    graph = {}
    roots = set()
    for path in modules:
        data = path.read_bytes()
        require(data[:5] == b"\x7fELF\x02" and data[18:20] == b"\xb7\0", path.name)
        def field(key):
            values = re.findall(b"\x00" + key + b"=([^\x00]*)", data)
            return values[-1].decode()
        require(field(b"vermagic").split()[0] == info["release"], f"vermagic {path}")
        name = field(b"name").replace("-", "_")
        require(name not in names, f"duplicate module name: {name}")
        names.add(name)
        graph[name] = set(field(b"depends").replace("-", "_").split(",")) - {""}
        dependencies.update(graph[name])
        if path.name in load:
            roots.add(name)
        if name == "qti_battery_charger":
            for attr in (b"smart_batt", b"input_suspend"):
                require(b"class_attr_" + attr + b"\0" in data, f"missing charger attribute {attr}")
    missing = dependencies - names - {""}
    require(not missing, f"missing module dependencies {missing}")
    # Module dependencies are resolved by modprobe, not by list position.
    TopologicalSorter(graph).prepare()
    # The pinned build pulls the charger in as a dependency of other drivers.
    pending = list(roots)
    while pending:
        for dep in graph[pending.pop()] - roots:
            roots.add(dep)
            pending.append(dep)
    require({"mi_thermal", "qti_battery_charger"} <= roots, "unreachable thermal or charger driver")
    print("Thermal and charging module dependencies passed")
    groups = {
        "UFS storage": "ufs_qcom phy_qcom_ufs phy_qcom_ufs_qmp_v4_yupik ufshcd_crypto_qti",
        "Wi-Fi": "wlan cfg80211 icnss2 wlan_firmware_service qcom_q6v5_pas",
        "Bluetooth": "btpower bluetooth btqca",
        "Cellular data": "qrtr rmnet_core rmnet_ctl ipam",
        "Audio": "q6_dlkm wcd938x_dlkm snd_soc_aw88261",
        "Camera and video": "camera msm_vidc",
        "Display and GPU": "msm_drm msm_kgsl panel_event_notifier",
        "Sensors and DSP": "frpc_adsprpc qti_qmi_sensor",
        "Touch and fingerprint": "goodix_berlin_spi focaltech_touch goodix_fp",
        "USB": "usbrole ucsi_qti_glink",
        "Haptics, IR and NFC": "aw8697_haptic ir_spi nxp_nci",
    }
    for group, drivers in groups.items():
        missing = set(drivers.split()) - roots
        require(not missing, f"{group}: unreachable modules {missing}")
    require({"cfg80211", "icnss2"} <= graph["wlan"], "unexpected WLAN dependencies")
    print(f"{len(groups)} hardware groups reachable from modules.load")
    print(f"{info['release']}: {len(modules)} modules, {len(load)} load entries, dependencies present")


if __name__ == "__main__":
    values = board()
    kernel(values)
    print("Board and kernel checks passed")
