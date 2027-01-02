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

    def test_backend_routes(self):
        # The pinned Yupik platform uses backend names "speaker" and "handset".
        # Resolve paths in declaration order, as the mixer parser does.
        seen = set()
        for name, element in self.paths.items():
            for ref in element.findall("path"):
                self.assertIn(ref.get("name"), seen, name)
            seen.add(name)
        modes = {"deep-buffer-playback": 1, "low-latency-playback": 5,
                 "audio-ull-playback": 8, "audio-playback-voip": 10,
                 "mmap-playback": 16, "compress-offload-playback": 4}
        for i, port in enumerate((7, 10, 11, 12, 13, 14, 15, 16), 2):
            modes[f"compress-offload-playback{i}"] = port
        for mode, port in modes.items():
            for device in ("speaker", "handset"):
                route = f"{mode} {device}"
                self.assertEqual(self.controls(route),
                                 {f"PRI_TDM_RX_0 Audio Mixer MultiMedia{port}": "1"}, route)
        for mode, stream in (("compress-voip-call", "Voip"),
                             ("voicemmode1-call", "VoiceMMode1"),
                             ("voicemmode2-call", "VoiceMMode2")):
            for suffix in ("", " speaker", " handset"):
                route = mode + suffix
                values = self.controls(route)
                self.assertEqual(values.get("PRI_TDM_RX_0_Voice Mixer " + stream), "1", route)
                self.assertFalse(any(key.startswith("WSA_CDC_DMA") for key in values), route)
        self.assertEqual(self.controls("compress-voip-call speaker")["VOIP_EXT_EC MUX"],
                         "PRI_TDM_RX_0")

    def test_balance_and_policy(self):
        defaults = {p.get("name"): p.get("value") for p in self.mixer.findall("ctl")}
        for pair in (("WSA_RX0 Digital Volume", "WSA_RX1 Digital Volume"),
                     ("RX_RX0 Digital Volume", "RX_RX1 Digital Volume"),
                     ("HPHL Volume", "HPHR Volume")):
            for route in ("speaker", "speaker-safe", "headphones", "speaker-and-headphones"):
                state = defaults | self.controls(route)
                self.assertEqual(state[pair[0]], state[pair[1]], route)
        policy = ET.parse(ROOT / "audio/audio_policy_configuration.xml")
        primary = policy.find("modules/module[@name='primary']")
        self.assertEqual(primary.findtext("defaultOutputDevice"), "Speaker")
        routes = {p.get("sink"): set(p.get("sources").split(","))
                  for p in primary.findall("routes/route")}
        self.assertEqual(routes["Speaker"], routes["Speaker Safe"])
        for output in ("primary output", "raw", "deep_buffer", "mmap_no_irq_out"):
            self.assertIn(output, routes["Speaker"])
            profiles = primary.findall(f"mixPorts/mixPort[@name='{output}']/profile")
            self.assertTrue(any("AUDIO_CHANNEL_OUT_STEREO" in p.get("channelMasks", "")
                                for p in profiles), output)
