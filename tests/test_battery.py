# SPDX-License-Identifier: Apache-2.0
"""Check the battery policy across Android overlays and init scripts."""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]


class BatteryTest(unittest.TestCase):
    def test_adaptive_defaults(self):
        for region in ("GL", "IN", "CN"):
            path = ROOT / f"rro_overlays/SettingsProviderOverlayRedwood{region}/res/values/defaults.xml"
            self.assertEqual(ET.parse(path).findtext("integer[@name='def_min_refresh_rate']"), "60")
        config = ROOT / "rro_overlays/FrameworkOverlayRedwood/res/values/config.xml"
        self.assertEqual(ET.parse(config).findtext("integer[@name='config_defaultPeakRefreshRate']"), "120")

    def test_thermal_startup(self):
        init = (ROOT / "rootdir/etc/init.mi_thermald.rc").read_text()
        for action in ("boot", "charger"):
            block = init.split(f"on {action}\n")[1].split("\non ")[0].split("\nservice ")[0]
            self.assertLess(block.index("write /sys/class/thermal/thermal_message/sconfig 0"),
                            block.index("start vendor.mi_thermald"))
        blobs = (ROOT / "proprietary-files.txt").read_text().splitlines()
        for blob in ("vendor/bin/mi_thermald", "vendor/etc/thermal-normal.conf",
                     "vendor/etc/thermal-india-normal.conf"):
            self.assertIn(blob, blobs)

    def test_charging(self):
        device = (ROOT / "device.mk").read_text()
        self.assertIn("charging_control_supports_bypass,false", device)
        self.assertIn("charging_control_charging_path,/sys/class/qcom-battery/input_suspend", device)
        self.assertIn("$(TARGET_COPY_OUT_SYSTEM_EXT)/etc/init/init.redwood.charging.rc", device)
        init = "\n".join(p.read_text() for p in (ROOT / "rootdir/etc").glob("*.rc"))
        self.assertNotIn("thermal_remove", init)
        self.assertNotIn("write /sys/class/qcom-battery/input_suspend", init)
        self.assertNotIn("write /sys/class/thermal/thermal_message/sconfig 10", init)
        self.assertIn("persist.sys.smart_charging=1", (ROOT / "configs/props/system_ext.prop").read_text())
        for flag in (0, 1):
            self.assertIn(f"property:persist.sys.smart_charging={flag}\n"
                          f"    write /sys/class/qcom-battery/smart_batt {flag}", init)


if __name__ == "__main__":
    unittest.main()
