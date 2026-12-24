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

    def memory_nodes(self, meminfo):
        self.node("proc/meminfo", meminfo + "\n")
        self.node("proc/sys/vm/swappiness")
        self.node("sys/power/mem_sleep")
        return self.node("proc/sys/vm/watermark_boost_factor", "default")

    def policy(self, cluster, minimum, maximum, available="powersave schedutil"):
        base = f"sys/devices/system/cpu/cpufreq/policy{cluster}"
        self.node(base + "/scaling_governor", "powersave\n")
        self.node(base + "/scaling_available_governors", available + "\n")
        self.node(base + "/scaling_max_freq", f"{maximum}\n")
        return self.node(base + "/scaling_min_freq", f"{minimum}\n")

    def test_postboot(self):
        watermark = self.memory_nodes("MemTotal:        7612345 kB")
        mapped = self.node("sys/block/dm-0/queue/read_ahead_kb")
        zram = self.node("sys/block/zram0/disksize", "untouched")
        silver = self.policy(0, 200000, 1800000)
        gold = self.policy(4, 1651200, 2400000)
        prime = self.policy(7, 300000, 700000)
        self.run_script("init.kernel.post_boot-yupik.sh")
        self.assertEqual(silver.read_text().strip(), "300000")
        self.assertEqual(gold.read_text().strip(), "1651200")  # active boost
        self.assertEqual(prime.read_text().strip(), "300000")  # ceiling below floor
        self.assertEqual(watermark.read_text().strip(), "0")
        self.assertEqual(mapped.read_text().strip(), "128")
        self.assertEqual(zram.read_text(), "untouched")
        self.assertEqual((self.root / "sys/power/mem_sleep").read_text().strip(), "s2idle")
        self.assertEqual((self.root / "properties").read_text().strip(), "vendor.post_boot.parsed 1")
        for node in self.root.rglob("scaling_governor"):
            self.assertEqual(node.read_text().strip(), "schedutil")

    def test_partial_policies_and_ram_sizes(self):
        minimum = self.policy(4, 300000, 2000000, "powersave performance")
        for meminfo, expected in [("MemTotal: 5700000 kB", "0"),
                                  ("MemTotal: 12000000 kB", "default"),
                                  ("MemTotal: invalid kB", "default")]:
            with self.subTest(meminfo=meminfo):
                watermark = self.memory_nodes(meminfo)
                self.run_script("init.kernel.post_boot-yupik.sh")
                self.assertEqual(watermark.read_text().strip(), expected)
                self.assertEqual(minimum.read_text().strip(), "300000")
                self.assertEqual(minimum.with_name("scaling_governor").read_text().strip(),
                                 "powersave")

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
