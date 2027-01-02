Copyright (C) 2026 Paranoid Android

# POCO X5 Pro 5G / Redmi Note 12 Pro Speed (redwood)

## Motion and profile update · clo-7.3

This is a source candidate. Keep this branch paired with its own kernel,
DTBO, boot images, modules and firmware. The two branches now use the same
Xiaomi Parts dashboard and profile logic. No CPU, GPU, charging, SELinux
or thermal limits were raised. Use the build wrapper below for the matching
Quickstep patch. It runs the Java policy and gesture tests before changing Launcher3.

- A focus gain triggers a fresh foreground query. The delayed stack callback
  still handles changes inside a task. Refresh and thermal profiles share
  one listener, one worker and one query per update.
- A lower per-app refresh cap from the baseline waits up to 433 ms from
  focus, scaled down with the transition animation setting. This gives
  Quickstep time to finish. Zero scale skips the delay. Focus is rechecked
  before applying the cap. No fixed 120 Hz lock or persistent boost is used.
- Unsupported panel rates are disabled. Returning home, pausing profiles
  or entering Battery Saver requests restoration of the previous range.
  Test manual overrides, a quick reversal during launch, a reboot with an
  active profile and an app switch during the delay.
- For an A/B comparison, capture three matching runs per build on the same
  phone and firmware. From this directory, run
  `bash tools/trace-motion.sh run-1.perfetto-trace` with one authorized
  Redwood connected. Repeat the same launches and swipe-home gestures for
  30 seconds. Query the trace with [Perfetto](https://ui.perfetto.dev)
  using [motion.sql](tools/motion.sql). Compare launcher and display jank
  separately, at the same refresh setting and temperature. Frame span is
  neither input latency nor startup time. Empty output is inconclusive.

### Compare two builds offline

Export one CSV per trace from the Perfetto SQL results above. Put matching
runs into separate folders. From the device tree, run the following with
Python 3 and at least three runs per folder.

```sh
python3 tools/compare_motion.py --baseline before/*.csv --candidate after/*.csv
```

The default process is `com.android.launcher3`. Use the exact process name
from the CSV with `--process` if it differs. For display frames append
`--kind display --process /system/bin/surfaceflinger`. The tool compares
median jank percentages and the median of the per-run p95 frame spans.
Use the reported ranges to check run-to-run variation. A small difference
within normal variation is inconclusive. Keep the phone, refresh setting,
animation scale, workload and starting temperature consistent.

References for this update include Calcite's
[task notifications](https://github.com/AOSPA/android_frameworks_base/blob/calcite/services/core/java/com/android/server/wm/TaskChangeNotificationController.java),
[display mode policy](https://github.com/AOSPA/android_frameworks_base/blob/calcite/services/core/java/com/android/server/display/mode/DisplayModeDirector.java),
[Quickstep transitions](https://github.com/AOSPA/android_packages_apps_Launcher3/blob/8120c82554ad532937dc0fddd5cb251b8bf45f46/quickstep/src/com/android/launcher3/QuickstepTransitionManager.java)
and [Perfetto FrameTimeline](https://github.com/google/perfetto/blob/main/docs/data-sources/frametimeline.md).

## V9.0 stability candidate

V9.0 builds on V8 (74ab4a7). The launcher runs the kernel, hardware and
vendor path checks before compilation. Host checks cover module dependency
cycles, early UFS drivers, eBPF support, A/B coverage and slotted firmware.
They cannot verify live netd BPF program loading or SELinux access.

Recovery waits for the active slot modem partition. First-stage init owns
WLAN module loading, so this device no longer grants the Wi-Fi HAL
sys_module. Verify Wi-Fi restart, hotspot, mobile data, NFC where present
and firmware mounts under enforcing SELinux. Collect the read-only
hardware report after boot. Missing properties may be platform-specific.

Use a dedicated build directory for each build variant. The default is
userdebug for bring-up. Pass user as the second argument to the launcher
to require the release VINTF kernel compatibility check. If the Android 17
matrix rejects this kernel, resolve the mismatch before distribution.
A passing userdebug build cannot establish release compatibility.

## V8 experimental kernel migration

Based on V7 (b432e26). This branch pairs Android 17 userspace with Suvkernel
5.0 build 106 **noroot**. Use the complete matched prebuilt set. Never combine
boot, vendor_boot, DTBO or modules from different builds. Keep a backup and
a complete working image set for recovery. The 6.18 branch remains separate.

Rust Binder is compiled into the Image. First-stage init uses the supplied
7.3 modules.load including scmi-clk. The prebuilt retains vendor-compatible
headers. Upstream PixelOS results do not establish compatibility with Calcite.
Check early mount, Binder, netd/BPF startup, SELinux, modem registration,
suspend, charging and all hardware below before considering daily use.

Development branch for Android 17, product `aospa_redwood`, targeting the
CLO-based Paranoid Android Calcite source tree. This device configuration
depends on AOSPA product files and Qualcomm components. It is not a standalone
Qualcomm QSSI checkout. No full ROM build or phone test has been completed here.

Based on [Suvojeet Sengupta's clo-6.12 tree](https://github.com/suvojeet-sengupta/device_xiaomi_redwood/tree/3a1a5bb617413427afaa4fa3ab0680b1047c834b)
with selected [6.18 changes](https://github.com/suvojeet-sengupta/device_xiaomi_redwood_clo/tree/6.18)
retaining original authorship. The pinned [Suvkernel prebuilt](https://github.com/Suvkernel/device_xiaomi_redwood-kernel-7.3/tree/c6c36e20e81fc008828b151fa15aac85400183fb)
provides Linux 7.3.11-android18-Suvkernel, headers, DTB, DTBO and vendor ramdisk modules.
[Kernel source](https://github.com/Suvkernel/redwood-7.3-kernel) is maintained separately.
The matching [modules source](https://github.com/Suvkernel/redwood-7.3-modules/tree/a069756) is recorded in build-info.txt.
The patches project uses the shared clo-6.12 branch inherited from V7.
Vendor blobs and MIUI Camera are separate projects.

## Build server

Use a clean Linux workspace with the [Calcite prerequisites](https://github.com/AOSPA/manifest/tree/calcite).
Initialize once, then choose **one** of the two setup options below. Remove conflicting
local manifest entries before syncing. Keep local changes backed up because the patch
project applies patches to other repositories during environment setup.

```sh
repo init -u https://github.com/AOSPA/manifest -b calcite
mkdir -p .repo/local_manifests
```

With the downloaded Git bundle, keep the device checkout local and sync only its dependencies.

```sh
git clone -b clo-7.3 /path/to/redwood-clo-7.3.bundle device/xiaomi/redwood
sed '/path="device\/xiaomi\/redwood"/d' device/xiaomi/redwood/manifests/redwood.xml > .repo/local_manifests/redwood.xml
```

A fresh workspace can instead use the complete local manifest.

```sh
curl -fL https://raw.githubusercontent.com/aditya9809/device_xiaomi_redwood_clo/clo-7.3/manifests/redwood.xml -o .repo/local_manifests/redwood.xml
```

For either setup, run from the ROM root.

```sh
repo sync -c --no-tags -j4
python3 device/xiaomi/redwood/tools/check.py
bash device/xiaomi/redwood/tools/build-with-motion.sh -t userdebug
```

### Launcher motion

The wrapper applies `tools/launcher-motion.patch` to AOSPA Launcher3 for the
build and reverses its own patch on exit. Use one build at a time per checkout.
If upstream code no longer matches, review the patch before building.
For stock timing or a baseline comparison, run `./rom-build.sh redwood -t userdebug`
with unmodified Launcher3. Syncing just the device tree cannot change Quickstep.

Based on Calcite Launcher3 revision `8120c82554ad532937dc0fddd5cb251b8bf45f46`,
the patch changes icon/widget launch from 500 to 433 ms and fallback close
from 250 to 217 ms. Swipe home uses 20% higher spring stiffness with unchanged
damping ratios. Launch blur radius is reduced by 20% when enabled. Window
crop rectangles are reused per target. System animation scales stay unchanged.

Compare both builds using Perfetto FrameTimeline at 60 and 120 Hz. Test warm
and cold launches, swipe home, three-button home, rapid reversals and landscape.
Check for missed frames, clipping, navigation-bar flashes and icon alignment.
Animation duration does not measure app startup time.

Check for failed patch applications in the build log. Use your own private keys
for release signing. The original 6.12 OTA feed has been removed.

## Host validation

The check uses GNU Make to evaluate device variables without the external vendor
includes. It verifies prebuilt hashes, module dependencies and load order entries,
the ARM64 Image, headers and DTBO identity. To additionally apply the overlay,
stage modules and round-trip partial header-v3 images, install device-tree-compiler,
kmod, cpio and lz4 and run the following with AOSP mkbootimg tools.

```sh
python3 device/xiaomi/redwood/tools/smoke.py system/tools/mkbootimg
```

These temporary images omit Android init, recovery, proprietary payload and AVB
signing. Never flash them. Verify final partition sizes, SELinux enforcing mode,
encryption, display, touch, calls and mobile data, Wi-Fi, Bluetooth, cameras,
audio, charging, thermal protection and suspend on actual redwood hardware
before considering a release.

## Xiaomi Parts

Open **Settings → System → Xiaomi Parts**. The **App profiles** switch pauses
thermal, touch and refresh overrides together while retaining saved choices.
DC dimming, speaker cleaning and the manual refresh tile stay independent.
Under **Manage profiles**, choose a launcher app, select its refresh cap and
thermal profile, then save. Games and Performance open touch tuning when
all three touch nodes are writable. Reset clears that app's touch preferences
and returns it to balanced cooling and the system refresh policy.

### Daily report and battery protection

Open **Device status → Daily report**. History is off by default. Enabling
it stores up to seven local calendar days of totals and the last seven
completed plug-ins within that window. The report uses existing battery,
screen and thermal events. It adds no wake alarms or background polling.
No app names, identifiers or raw touch positions go into the report.
Turning history off deletes those records. Safe mode pauses collection.

- **Observed loss** sums drops in unplugged battery percentage. It can
  exceed 100 points across multiple charge cycles. Missing events, gauge
  rounding and restarts can affect coverage.
- **Screen off** counts uninterrupted unplugged periods of at least one
  minute with known endpoints. **Overnight** is the subset lasting three
  hours or more with at least two hours between midnight and 7 am. Completed
  sessions count on the local date they end.
- **Gaming** includes selected games only. **Plugged in** includes pauses
  and time spent full. Peak net watts are samples of positive battery current
  times voltage. Adapter output can be higher.
- Tips appear after at least moderate throttling, a battery reading of 40 °C
  on external power or overnight loss of two points per hour. These are
  display rules and never change driver limits.
- **Charging limit** is available to the primary user when the ROM exposes
  [Calcite charging control](https://github.com/AOSPA/android_frameworks_base/blob/calcite/core/java/com/android/internal/lineage/health/HealthInterface.java).
  Choosing 80, 85, 90 or 95 percent replaces any active system schedule.
  The app checks the saved setting and attempts to restore prior values on
  failure. Use **Turn off the limit** to disable it. To resume a previous
  schedule, select that schedule again in system settings. The system owns
  charge control across reboots and Xiaomi Parts safe mode. Confirm actual
  pause and resume with the device and charger before relying on it.

### Display, diagnostics and backups

- The home meters update every five seconds while visible. **AMOLED black**
  changes the dashboard and detail backgrounds in dark mode. **Use adaptive
  refresh** selects the panel's supported range after confirmation. Android
  handles touch, idle and content detection. Per-app caps can still apply.
  Xiaomi Parts releases its per-app refresh requests during thermal stress.
- **Gaming & idle → Games profile for one session** arms the vendor Games
  scene for the chosen app. It respects the profile switch, thermal state,
  battery health, external power and Battery Saver. Changing focus, locking
  or losing the foreground task ends the session. It never edits the saved
  profile. The report shows the last policy decision. A requested cap does
  not measure a game's actual FPS.
- In **Touch & Display Lab**, sweep across the pad to fill the coverage
  grid. Untouched cells alone cannot diagnose a faulty panel. Save a
  baseline after a sustained gesture and repeat under similar conditions.
  Comparison requires at least 30 reported frames, no missing reports and
  matching display rates. Only the baseline counts and rate persist.
- **Hardware checks** shows motion, light, proximity and Android network
  status. Sensors stop on pause. Test the current media output with a short
  beep. Haptic previews offer a soft tick, balanced click and firm click via
  Android's predefined touch effects, so the vibrator HAL can choose its
  supported rendering. Short key, long-press, double-click and clock ticks
  use tuned framework patterns. Vibration intensity remains user-adjustable
  in Android settings. The network check makes no outbound request. Wi-Fi
  and Bluetooth open their system settings.
- **Back up profiles** exports per-app cooling, touch and refresh settings
  as plain text including package names. Choose a trusted destination.
  **Restore profiles** validates format, size (64 KiB), ranges, duplicates
  and supported refresh modes before asking to replace existing profiles.
  It leaves master switches, reports, system settings and safe mode alone.
- If Android reports three crashes or ANRs of this app process within ten
  minutes, Xiaomi Parts starts in safe mode. Low-memory exits and unrelated
  system processes are excluded. Review the settings and tap **Resume**
  to acknowledge the failures. This depends on Android exit history.

For device testing, build with `m XiaomiParts` on each branch. Verify a
suspend/resume cycle, an interrupted gaming session, limit changes with
unplug/replug, a backup round trip, refusal of damaged files and history
deletion. Test recovery with a disposable debug build. Keep the same
firmware and environmental conditions for performance comparisons.

### Recovery, idle and gaming

**Xiaomi Parts safe mode** pauses app overrides, suspends saved DC dimming,
blocks both Parts tiles and clears session diagnostics. Saved profiles and
the original master switch survive. Manually selected system refresh rates
stay in place. Toggle off to resume. Reboot in the desired mode to skip or
restore the boot-only HDR override. Android safe mode also activates these
guards. These controls cannot repair a failed kernel boot.

**Smart idle** runs automatically. It releases the foreground-task listener
when the phone is asleep, locked or in Doze. When unlocked it registers
again only if profiles or diagnostics need it. No extra wake alarm, periodic
polling, process killing or charging limit is involved. Screen-off intervals
of at least one minute appear under **Device status → Gaming & idle**.

For **gaming diagnostics**, select a game there, play it and return to the
page. The last uninterrupted foreground session shows elapsed time, start
and end battery percentage, peak reported battery temperature and highest
Android thermal status. The selection continues until cleared or the process
exits. The game does not need a performance profile. System events may miss
short peaks. External power is flagged when observed. Session details stay in memory. Daily totals are optional.
**Stop and clear** clears the two session reports and stops game monitoring.
Automatic idle detection continues.

For game frame diagnostics use an authorized test phone and run
`bash tools/trace-motion.sh game-1.perfetto-trace game` during gameplay.
Query the trace with `tools/motion.sql` and find the game's process. The
dropped and late columns count distinct frame tokens with a matching layer.
They can overlap. No rows means no usable FrameTimeline data for that game.
Phone-side session reports cannot see other apps' frame timings.

On device, verify lock/unlock, Battery Saver, Doze, an app switch while
playing, and a reboot with safe mode enabled. Confirm both tiles and saved
profiles resume correctly when leaving safe mode.

Open **Device status → Touch & Display Lab** and move continuously on the
dot grid. Each gesture measures delivered motion samples including batched
history, peak simultaneous contacts, the reported display rate and window
frame deadlines. Long stationary gaps are excluded. The current gesture and map clear when the
page pauses. No input is recorded outside the pad. Use Perfetto for launcher
or system measurements. These numbers cannot certify panel polling frequency.

The **Battery** page shows charge cycles when reported and estimates net
battery watts from voltage and signed current. Positive means charging and
negative means discharging under Android's sign convention. Device power
consumption and conversion losses affect the result.

Tap a swatch under **Accent colour** to choose Sage (default), Terracotta,
Honey, Champagne, Lavender, Dusty rose, Orchid or Wallpaper. The last swatch follows Android's
wallpaper accent and uses Sage for blue tones. Your selection persists
across restarts and adapts to light and dark mode. Native dialogs and
linked system pages retain Android's theme.

CPU, GPU, ZRAM, battery and thermal pages are read-only. While visible they
sample every two seconds. The graph keeps up to two minutes in memory.
Missing readings can indicate a kernel, HAL or SELinux access limitation.
The display shortcut opens Android display settings. There are no forced
clocks, touch sampling rates, swap changes or factory calibration writes.

Xiaomi Parts starts profile restoration after first unlock. Its Quick Settings
tiles may be unavailable before then. One worker handles refresh and thermal profiles.
DC dimming and HDR restoration have independent error handling. Check logcat for the XiaomiParts,
ThermalService and RefreshService tags if a feature fails to restore.

For device validation, build XiaomiParts in the initialized ROM tree with
`m XiaomiParts`. Check a saved profile before and after pausing, locking,
charging and enabling Battery Saver. Compare battery and temperature values
with `adb shell dumpsys battery` and `adb shell dumpsys thermalservice`.
Verify that leaving each live page stops sampling.

Cold boot with a PIN set and wait at the lock screen before unlocking.
Verify that Android reaches the launcher and that the tiles and saved profiles
work after unlock. Repeat with profiles paused and a charger connected.
Check `adb shell getprop sys.boot_completed` for 1 and inspect
`adb logcat -b crash -d` for repeated crashes of org.lineageos.settings
or system_server. A boot property alone cannot verify stability.

## Refresh rate and animation checks

The XiaomiParts tile cycles from adaptive to the highest fixed rate, through
lower fixed rates at the active resolution, then back to adaptive. A per-app
profile sets a peak and lowers the minimum only when needed. Clearing the last
refresh profile leaves thermal tracking independent. Lock screen transitions allow up to 120 Hz while
always-on display retains its 60 Hz cap. The adaptive touch timer is 500 ms.
System power, display and thermal policies still apply.

Run the policy regression tests from this directory with JDK 17 or newer.

```sh
bash tools/check-profiles.sh
```

On hardware, compare the previous and new builds at matched brightness,
temperature, animation scales and battery saver settings. Test both adaptive
and fixed rates. Check unlock, quick settings, scrolling, app switching and
screen off/on with a 60 Hz profile. Confirm that exiting the app restores
the user's range. Check the actual display mode with `adb shell dumpsys display`.
Use Perfetto FrameTimeline to compare missed frames and frame durations across
repeated runs. Check idle power and thermals before shipping the longer touch timer.

## Boot and graphics validation

Run `python3 tests/test_runtime.py -v` from the device tree with Python 3 and
mksh installed. It exercises the boot scripts with disposable files for the
schedutil, suspend, IRQ and Android 17 zRAM paths. It cannot emulate SELinux,
the kernel scheduler or display hardware.

Compare with commit `406465c` using the same firmware and workloads.

- After boot, check that `vendor.powerhal.init` and `vendor.post_boot.parsed`
  are both 1. Check for denied writes in the boot log. Verify the GPU and
  display interrupts use CPU 1 and CPU 2 respectively in /proc/irq.
- Check /proc/swaps and /sys/block/zram0/comp_algorithm for active zRAM
  with lz4 selected. Look for mmd errors and test switching between large apps.
- Check screen-off drain and resume with s2idle. Compare background download
  and sync completion times during scrolling. Lower background uclamp limits
  can slow those tasks.
- Check blur, translucent windows, video playback and screen recording for
  visual artifacts. Compare SurfaceFlinger's ClientCompositionCacheHit and
  ClientCompositionCacheMiss traces with GPU frame time and memory usage.
  The device now allows Calcite's default composition cache.

## V3 power, scheduler and memory checks

This branch targets the pinned android18-7.3 kernel and its sched-wlt module.
The boot script leaves swap to Android's mmd, preserves higher CPU frequency
requests and skips floors above the current maximum. The Qualcomm perf
profiles in the pinned patches project still handle launch and scroll boosts.

From the device tree, run these host checks with a C++17 compiler, Python 3
and mksh. The kernel prebuilt must be in its manifest location.

```sh
python3 tools/check.py
python3 tests/test_runtime.py -v
tmp=$(mktemp -d)
c++ -std=c++17 -Wall -Wextra -Werror tests/TouchCommandTest.cpp -o "$tmp/touch-test" && "$tmp/touch-test"
```

On a booted, authorized test phone, capture the following after boot settles
and again after a repeatable workload such as switching between camera,
browser and launcher. Compare against the same workload on commit dd4a12d.

```sh
adb shell sh < tools/runtime-report.sh
```

Check the three CPU policies, memory pressure, swap and zRAM compression.
A snapshot alone cannot establish sustained performance. Compare frame times,
thermal throttling, app reloads and power use across repeated runs. Toggle
double tap to wake both ways, then check screen-off wake and reboot persistence.
The host test checks the command layout only. A full build and phone test are
needed to verify the HAL, SELinux access and touch controller response.

## V4 battery, cooling and charging

Fresh installations use an adaptive 60–120 Hz range on the GL, IN and CN
variants. Upgrades keep the user's saved display settings. Select adaptive
refresh manually on a device previously set to fixed 120 Hz.

Normal Xiaomi thermal scene 0 is the baseline for boot, offline charging,
screen off, external power, Battery Saver, reported thermal stress and unknown
battery health. Per-app profiles resume only with the screen active, healthy
battery, no external power, Battery Saver off and a clear Android thermal
status. Performance is an explicit per-app choice that can draw more power
and generate more heat. Leave it on Balanced for battery comparisons.

The firmware smart charging request defaults to enabled. System init restores
the preference at boot using smart_batt. The health service retains charge
pause and resume via input_suspend. The HAL no longer advertises unverified
battery bypass. No forced charge current or thermal override is applied.
Normal cooling may reduce charging power while the device is warm.

Run these checks from the tree with mksh and a JDK installed.

```sh
python3 -B -m unittest discover -s tests -v
python3 tools/check.py
classes=$(mktemp -d)
javac -d "$classes" parts/src/org/lineageos/settings/thermal/ThermalPolicy.java tests/ThermalPolicyTest.java
java -cp "$classes" org.lineageos.settings.thermal.ThermalPolicyTest
```

Before release, compare against 8262772 with matched firmware, brightness,
ambient temperature, starting battery level, charger and cable.

1. Check startup, USB detection, charging while powered off and the configured
   charge limit. Confirm pause and resume, including after unplug and reboot.
2. Use `adb shell sh < tools/runtime-report.sh` and `adb shell dumpsys thermalservice`
   to check firmware smart charging, normal scene selection and thermal status.
   Check init and SELinux logs for failed writes. Test a per-app profile across
   plug, unplug, lock, wake and Battery Saver transitions.
3. Compare repeated 20–80% charging times, peak battery temperature, overnight
   drain and sustained frame times. Disconnect USB during idle drain measurements.
   Host tests cannot validate charging behavior or actual thermal limits.

## V5 hardware verification

From the device tree in a synced ROM checkout with device-tree-compiler
installed, run `python3 -B tools/check_hardware.py`. This checks the kernel,
merged DTB, driver dependencies, Wi-Fi configuration, XML syntax and vendor
file paths. To check the pinned vendor revision without downloading binaries,
use the recursive Git tree from GitHub instead of a local vendor checkout.

```sh
gh api 'repos/suvojeet-sengupta/vendor_xiaomi_redwood/git/trees/2f28b9e70d7423e9e9d0625397b44e2bfb779679?recursive=1' > /tmp/redwood-vendor.json
python3 -B tools/check_hardware.py --vendor-index /tmp/redwood-vendor.json
```

Existing local manifests need the updated vendor revision from
`manifests/redwood.xml` to reproduce this audit. The index checks paths only.
Radio firmware comes from device partitions. The common Qualcomm projects,
MIUI Camera, GPU binaries and HAL compatibility still need a full build.

After booting on redwood, run `adb shell sh < tools/hardware-report.sh`
from this directory. The report reads service, feature and module visibility.
A disabled radio, an optional SKU feature or SELinux restrictions can affect
the results. Presence alone cannot establish hardware operation.

| Area | Phone checks |
| --- | --- |
| Wi-Fi | Connect to 2.4 and 5 GHz networks, test WPA2 and WPA3, Wi-Fi 6 negotiation, roaming, sleep and reconnection, hotspot and Wi-Fi Direct |
| Bluetooth | Pair, reconnect, test headset calls and audio playback during sustained Wi-Fi transfer |
| Radio and location | Test both SIM slots, data, calls, SMS, carrier-supported IMS and outdoor GNSS fix |
| Camera and audio | Test front and rear cameras, video, flash, microphones, speaker, wired audio and media playback after voice enrollment |
| Display and input | Check brightness, 60/120 Hz, touch edges, double tap, fingerprint enrollment and unlock |
| Sensors and peripherals | Verify rotation, compass, proximity during calls, light sensor, haptics, IR, USB data and OTG. Test NFC only on equipped SKUs |
| Power and stability | Check power-off charging, repeated wake, thermal status, reboot, encrypted storage and SELinux enforcing mode |

## Daily use validation (clo-7.3)

Use a debug build for bring-up only. The device tree now leaves ADB authorization,
root and USB defaults to the platform. Persistent logcat is opt-in with
`REDWOOD_BOOT_DEBUG=true` on userdebug/eng. Upgrades can retain old persistent
properties, so check USB authorization and log storage after an OTA as well.

User images no longer request disabled AVB verification and hashtrees.
Debug variants retain the original vbmeta flags. Release signing must replace
the development keys. Verify the signed image chain, first boot, encrypted
data unlock, recovery and an A/B update on an unlocked test phone before
daily use. A successful debug boot does not establish that a user image boots.
Keep the bootloader unlocked.

In addition to the hardware checks above, compare these behaviors on the
same firmware and build variant before release.

- Start from adaptive refresh, apply a per-app rate, then switch apps,
  toggle Battery Saver, turn the display off and reboot. Check that the
  previous range returns and a manual rate change is preserved.
- Check thermal and refresh lists with many apps installed. Touch sliders
  require writable driver controls. Turning game mode off must restore defaults.
- Stop speaker cleaning early, leave its screen and check the timeout.
  Check DC dimming from Settings and Quick Settings after a reboot.
- Check Wi-Fi reconnection after suspend. The WLAN configuration no longer
  requests a host crash on firmware timeout. Actual recovery depends on the driver.
- Compare app installs and camera saves with the default F2FS fsync behavior.
  The previous no-barrier optimization is removed for write durability.

## V9.0 build candidate

The downloadable V9.0 source kit contains the device files and a REVISION file. Extract
it outside a fresh build directory on a Linux Android build host with repo,
Git, Python 3.9+, Make, binutils and device-tree-compiler. Budget roughly 500 GB
free and 64 GB RAM. From the extracted kit run

    bash tools/build-redwood.sh "$HOME/android/redwood-v9"

The launcher uses the exact device commit from the kit, pulls the remaining
projects over the network and runs the Calcite builder. It records
a dated log and a resolved manifest before the builder runs. Upstream branches
can move and the patch project can modify synced files. Use the same directory
to resume a failed sync. Keep personal edits outside this build directory.

V7 leaves Android in charge of package cache invalidation. Check Settings
labels after an upgrade. The modem script stages firmware profiles under
/data/vendor/modem_config and recovers interrupted swaps on the next run.
The radio completion property indicates that the attempt ended, not that
registration succeeded. Confirm SELinux access to rename files and directories,
check both SIM slots, IMS calls and mobile data after clean boot and OTA.
Compare runtime reports before and after screen-off idle and Battery Saver.
A build and on-device validation remain required.

## Soft activation taps on AOSPA Calcite

From the synced ROM root, run `bash device/xiaomi/redwood/tools/build-with-motion.sh -t userdebug`.
The wrapper temporarily patches Launcher3 and frameworks/base. It recognizes
clean Calcite sources and the earlier 1.2-second gesture patches. It restores
the previous source on exit, so use the wrapper for each build.

Circle to Search and the power Assistant request a 35 ms pulse on activation,
with no silent lead-in and a peak amplitude of 32/255. Devices without amplitude
control use a tick. Xiaomi Parts → Hardware checks previews the search pulse.
The wrapper also accepts the previous tick-only version.

Xiaomi Parts → Media tone uses Android Equalizer for active media sessions
belonging to the current user. Warm, Clear speech and Soft treble use cuts only.
Off is the default. Disable Xiaomi Parts or enter safe mode to release effects.
Players with their own equalizer, unavailable session IDs or unsupported audio
outputs may bypass presets. This does not install Xiaomi's Mi Sound engine.
