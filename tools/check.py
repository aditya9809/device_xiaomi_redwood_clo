#!/usr/bin/env python3
"""Host checks against Suvkernel's actual artifacts. Does not execute device code."""
import hashlib
from pathlib import Path
import re
import struct
import subprocess

HERE = Path(__file__).resolve().parents[1]
TOP = HERE.parents[2]
K = HERE.parent / "redwood-kernel-6.18"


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
	@$(foreach var,$(sort $(filter BOARD_% TARGET_%,$(.VARIABLES))),$(info $(var)=$($(var))))true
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


def kernel(b):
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
            and "rust_binder.ko" in load, "invalid modules.load")
    names, dependencies = set(), set()
    for path in modules:
        data = path.read_bytes()
        require(data[:5] == b"\x7fELF\x02" and data[18:20] == b"\xb7\0", path.name)
        def field(key):
            values = re.findall(b"\x00" + key + b"=([^\x00]*)", data)
            return values[-1].decode()
        require(field(b"vermagic").split()[0] == info["release"], f"vermagic {path}")
        names.add(field(b"name").replace("-", "_"))
        dependencies.update(field(b"depends").replace("-", "_").split(","))
    missing = dependencies - names - {""}
    require(not missing, f"missing module dependencies {missing}")
    print(f"{info['release']}: {len(modules)} modules, {len(load)} load entries, dependencies present")


if __name__ == "__main__":
    values = board()
    kernel(values)
    print("Board and kernel checks passed")
