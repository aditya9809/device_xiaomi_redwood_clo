#!/usr/bin/env python3
"""Test header v3 packing in a temporary directory. No flashable output."""
from pathlib import Path
import shutil
import subprocess as sp
import sys
import tempfile

from check import TOP, K, board, kernel, overlay, require


def smoke(tools, work):
    b = board()
    kernel(b)
    dtb, = (TOP / b["BOARD_PREBUILT_DTBIMAGE_DIR"]).glob("*.dtb")
    (work / "overlay").write_bytes(overlay((TOP / b["BOARD_PREBUILT_DTBOIMAGE"]).read_bytes()))
    sp.run(["fdtoverlay", "-i", dtb, "-o", work / "merged", work / "overlay"], check=True)
    print("Redwood overlay applied to Yupik")

    root = work / "stage"
    release = (K / "build-info.txt").read_text().splitlines()[0].split("=")[1]
    mods = root / "lib/modules" / release
    shutil.copytree(K / "vendor_ramdisk", mods)
    for name in ("modules.order", "modules.builtin", "modules.builtin.modinfo"):
        (mods / name).touch()
    sp.run(["depmod", "-b", root, release], check=True)
    require(len((mods / "modules.dep").read_text().splitlines()) ==
            len(b["BOARD_VENDOR_RAMDISK_KERNEL_MODULES"].split()), "depmod skipped modules")
    for p in mods.iterdir():
        p.rename(mods.parent / p.name)
    mods.rmdir()
    (root / "first_stage_ramdisk").mkdir()
    shutil.copy(TOP / b["TARGET_RECOVERY_FSTAB"], root / "first_stage_ramdisk/fstab.default")
    files = sorted(str(p.relative_to(root)) for p in root.rglob("*"))
    with (work / "cpio").open("wb") as stream:
        sp.run(["cpio", "-o", "--quiet", "-H", "newc", "--owner=0:0"], cwd=root,
               input=("\n".join(files) + "\n").encode(), stdout=stream, check=True)
    sp.run(["lz4", "-l", "-12", "-q", work / "cpio", work / "ramdisk"], check=True)
    mk = [sys.executable, tools / "mkbootimg.py", *b["BOARD_MKBOOTIMG_ARGS"].split(),
          "--pagesize", b["BOARD_KERNEL_PAGESIZE"], "--base", b["BOARD_KERNEL_BASE"]]
    image = TOP / b["TARGET_PREBUILT_KERNEL"]
    sp.run(mk + ["--kernel", image, "--output", work / "boot"], cwd=TOP, check=True)
    sp.run(mk + ["--vendor_ramdisk", work / "ramdisk", "--dtb", dtb,
                 "--vendor_cmdline", b["BOARD_KERNEL_CMDLINE"],
                 "--vendor_boot", work / "vendor_boot"], cwd=TOP, check=True)
    for name, parts in [("boot", {"kernel": image}),
                        ("vendor_boot", {"dtb": dtb, "vendor_ramdisk": work / "ramdisk"})]:
        packed = work / name
        size = packed.stat().st_size
        limit = int(b[f"BOARD_{name.upper()}IMAGE_PARTITION_SIZE"])
        require(size < limit, f"{name} exceeds partition")
        out = work / (name + "_unpacked")
        log = sp.check_output([sys.executable, tools / "unpack_bootimg.py",
                               "--boot_img", packed, "--out", out], text=True)
        if name == "vendor_boot":
            require(b["BOARD_KERNEL_CMDLINE"] in log, "vendor cmdline mismatch")
        for component, original in parts.items():
            require((out / component).read_bytes() == original.read_bytes(), component)
        print(f"{name}: {size} / {limit} bytes, round trip passed")
    print("Partial images only. No Android init, recovery, proprietary payload or signing.")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit("usage: python3 tools/smoke.py /path/to/system/tools/mkbootimg")
    with tempfile.TemporaryDirectory() as work:
        smoke(Path(sys.argv[1]).resolve(), Path(work))
