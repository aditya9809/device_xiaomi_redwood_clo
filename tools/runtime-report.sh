#!/system/bin/sh
# SPDX-License-Identifier: Apache-2.0
# Run from a host with adb shell sh < tools/runtime-report.sh.
# Read-only snapshot. Missing or restricted nodes are normal on user builds.
show() {
    printf '\n%s\n' "$1"
    if [ -r "$1" ]; then
        cat "$1" || echo "read failed"
    else
        echo "unavailable"
    fi
}

uname -r
for prop in sys.boot_completed vendor.post_boot.parsed vendor.powerhal.init \
        init.svc.vendor.power init.svc.vendor.mi_thermald persist.sys.smart_charging mmd.zram.enabled; do
    printf '%s=%s\n' "$prop" "$(getprop "$prop")"
done
for policy in /sys/devices/system/cpu/cpufreq/policy[0-9]*; do
    [ -d "$policy" ] || continue
    for node in scaling_governor scaling_min_freq scaling_max_freq scaling_cur_freq; do
        show "$policy/$node"
    done
done
for node in /dev/cpuctl/top-app/cpu.uclamp.latency_sensitive \
        /dev/cpuctl/background/cpu.uclamp.max /dev/cpuctl/system-background/cpu.uclamp.max \
        /sys/power/mem_sleep /sys/kernel/mm/lru_gen/enabled /proc/sys/vm/swappiness \
        /proc/sys/vm/watermark_scale_factor /proc/sys/vm/watermark_boost_factor \
        /proc/swaps /sys/block/zram0/comp_algorithm /sys/block/zram0/recomp_algorithm \
        /sys/block/zram0/mm_stat /proc/pressure/cpu /proc/pressure/memory; do
    show "$node"
done

# No serial numbers or authentication data.
for supply in battery usb; do
    for attr in status health capacity temp voltage_now current_now online real_type; do
        node="/sys/class/power_supply/$supply/$attr"
        [ ! -e "$node" ] || show "$node"
    done
done
for node in /sys/class/qcom-battery/smart_batt /sys/class/qcom-battery/input_suspend \
        /sys/class/thermal/thermal_message/sconfig; do
    show "$node"
done

# Boot, storage power management, suspend and radio readiness.
for prop in ro.build.type ro.boot.slot_suffix ro.boot.verifiedbootstate \
        ro.boot.veritymode ro.adb.secure ro.vendor.ril.mbn_copy_completed \
        init.svc.qcom-sh init.svc.vendor.health-default init.svc.vendor.batterysecret; do
    printf '%s=%s\n' "$prop" "$(getprop "$prop")"
done
for node in /sys/power/suspend_stats/success /sys/power/suspend_stats/fail \
        /sys/power/suspend_stats/last_failed_dev /proc/pressure/io \
        /sys/bus/platform/devices/1d84000.ufshc/clkgate_enable \
        /sys/bus/platform/devices/1d84000.ufshc/clkscale_enable \
        /sys/bus/platform/devices/1d84000.ufshc/auto_hibern8; do
    show "$node"
done
for key in min_refresh_rate peak_refresh_rate; do
    printf '%s=%s\n' "$key" "$(settings --user current get system "$key")"
done
