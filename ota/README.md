# Local OTA metadata

The old 6.12 updater overlay and its release metadata are disabled for this fork.
After testing a signed build, run the following from the ROM root with your own URL.

```sh
device/xiaomi/redwood/ota/make-feed.sh path/to/rom.zip https://example.org/rom.zip
```

The script writes local metadata only. Review the signing identity, device,
firmware requirements and update path before configuring a dedicated feed.
