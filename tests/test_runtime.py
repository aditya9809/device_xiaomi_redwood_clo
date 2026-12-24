# SPDX-License-Identifier: Apache-2.0
"""Exercise redwood boot scripts against disposable kernel nodes with mksh."""
from pathlib import Path
import re
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]


class RuntimeTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)

    def node(self, path, data=""):
        target = self.root / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(data)
        return target

    def run_script(self, name):
        source = (ROOT / "rootdir/bin" / name).read_text()
        source = re.sub(r'(?<![\w/])/(sys|proc|dev)/', r'./\1/', source)
        stubs = """
getprop() { [ "$1" = ro.build.version.sdk ] && echo 37; }
setprop() { echo "$@" >> properties; }
mkswap() { exit 41; }
swapon() { exit 42; }
"""
        result = subprocess.run(["mksh"], cwd=self.root, input=stubs + source,
                                text=True, capture_output=True)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stderr, "")

    def test_irqs(self):
        self.node("proc/interrupts", """           CPU0 CPU1
  92:  32  0  GICv3 100 Level msm_drm
 133:   0  9  GICv3 172 Level other,kgsl_3d0_irq
 134:   0  1  GICv3 173 Level msm_drm_aux
 150:   0  1  GICv3 174 Level kgsl_3d0_irq
 IPI0:  0  0  Rescheduling interrupts
""")
        nodes = [self.node(f"proc/irq/{irq}/smp_affinity_list", "0-7")
                 for irq in (92, 133, 134)]
        self.run_script("init.lahaina.perf.sh")
        self.assertEqual([n.read_text().strip() for n in nodes], ["2", "1", "0-7"])
        self.node("proc/interrupts", "           CPU0 CPU1\n")
        self.run_script("init.lahaina.perf.sh")

    def test_postboot(self):
        self.node("proc/meminfo", "MemTotal:        7612345 kB\n")
        self.node("proc/sys/vm/swappiness")
        self.node("sys/block/dm-0/queue/read_ahead_kb")
        self.node("sys/power/mem_sleep")
        zram = self.node("sys/block/zram0/disksize", "untouched")
        for cluster in (0, 4, 7):
            base = f"sys/devices/system/cpu/cpufreq/policy{cluster}"
            self.node(base + "/scaling_governor", "powersave\n" if cluster else "schedutil\n")
        self.run_script("init.kernel.post_boot-yupik.sh")
        self.assertEqual(zram.read_text(), "untouched")
        self.assertEqual((self.root / "sys/power/mem_sleep").read_text().strip(), "s2idle")
        self.assertEqual((self.root / "properties").read_text().strip(), "vendor.post_boot.parsed 1")
        for node in self.root.rglob("scaling_governor"):
            self.assertEqual(node.read_text().strip(), "schedutil")

    def test_runtime_owners(self):
        init = "\n".join(p.read_text() for p in (ROOT / "rootdir/etc").glob("*.rc"))
        self.assertNotIn("/sys/power/mem_sleep", init)
        self.assertEqual(init.count("setprop vendor.powerhal.init 1"), 1)
        for group in ("background", "system-background"):
            self.assertEqual(init.count(f"write /dev/cpuctl/{group}/cpu.uclamp.max "), 1)
        props = "\n".join(p.read_text() for p in (ROOT / "configs/props").glob("*.prop"))
        self.assertIn("mmd.zram.enabled=true", props)
        self.assertNotIn("debug.sf.disable_client_composition_cache=1", props)


if __name__ == "__main__":
    unittest.main()
