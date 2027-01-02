# SPDX-License-Identifier: Apache-2.0
"""Check the mixer against the pinned redwood amplifier interface."""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]


class AudioRoutes(unittest.TestCase):
    def setUp(self):
        self.mixer = ET.parse(ROOT / "audio/mixer_paths_yupikidp.xml").getroot()
        self.paths = {p.attrib["name"]: p for p in self.mixer.findall("path")}

    def controls(self, name, stack=()):
        self.assertNotIn(name, stack)
        result = {}
        for child in self.paths[name]:
            key = child.attrib["name"]
            if child.tag == "path":
                result.update(self.controls(key, stack + (name,)))
            else:
                result[key] = child.attrib["value"]
        return result

    def test_routes(self):
        self.assertEqual(len(self.paths), len(self.mixer.findall("path")))
        for name in self.paths:
            self.controls(name)

    def test_amplifiers(self):
        manifest = ET.parse(ROOT / "manifests/redwood.xml")
        kernels = [p.get("path") for p in manifest.findall("project")
                   if p.get("path", "").startswith("device/xiaomi/redwood-kernel-")]
        self.assertEqual(len(kernels), 1)
        normal, muted = {"7.3": ("360", "0"), "6.18": ("0", "720")}[kernels[0].split("-")[-1]]
        defaults = {p.attrib["name"]: p.attrib["value"] for p in self.mixer.findall("ctl")}
        volume = "AW_L PCM Playback Volume"
        for route in ("speaker", "speaker-safe", "voice-speaker", "voice-speaker-stereo"):
            active = defaults | self.controls(route)
            self.assertEqual(active[volume], normal, route)
            self.assertEqual(active["PRI_TDM_RX_0 Channels"], "Two", route)
            for amp in ("aw_dev_0", "aw_dev_1"):
                self.assertEqual(active[amp + "_switch"], "Enable", route)
                self.assertEqual(active[amp + "_prof"], "Music", route)
        for route in ("handset", "voice-handset"):
            active = defaults | self.controls(route)
            self.assertEqual(active[volume], muted, route)
            self.assertEqual(active["aw_dev_1_switch"], "Disable", route)
            self.assertEqual(active["aw_dev_0_prof"], "Receiver", route)
