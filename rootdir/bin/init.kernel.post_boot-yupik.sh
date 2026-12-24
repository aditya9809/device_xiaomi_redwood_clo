#=============================================================================
# Copyright (c) 2020-2021 Qualcomm Technologies, Inc.
# All Rights Reserved.
# Confidential and Proprietary - Qualcomm Technologies, Inc.
#
# Copyright (c) 2009-2012, 2014-2019, The Linux Foundation. All rights reserved.
#
# Redistribution and use in source and binary forms, with or without
# modification, are permitted provided that the following conditions are met:
#     * Redistributions of source code must retain the above copyright
#       notice, this list of conditions and the following disclaimer.
#     * Redistributions in binary form must reproduce the above copyright
#       notice, this list of conditions and the following disclaimer in the
#       documentation and/or other materials provided with the distribution.
#     * Neither the name of The Linux Foundation nor
#       the names of its contributors may be used to endorse or promote
#       products derived from this software without specific prior written
#       permission.
#
# THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
# AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
# IMPLIED WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
# NON-INFRINGEMENT ARE DISCLAIMED.  IN NO EVENT SHALL THE COPYRIGHT OWNER OR
# CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL,
# EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO,
# PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS;
# OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY,
# WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR
# OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF
# ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
#=============================================================================

function configure_zram_parameters() {
	MemTotalStr=`cat /proc/meminfo | grep MemTotal`
	MemTotal=${MemTotalStr:16:8}

	# Zram disk - 75% of RAM, limited to 4GB. At 50% the 3GB disk of a 6GB
	# phone ran three quarters full and lmkd killed apps to make room; zstd
	# packs about 4:1 here, so the extra GB costs a quarter of that in RAM.

	let RamSizeGB="( $MemTotal / 1048576 ) + 1"
	diskSizeUnit=M
	let zRamSizeMB="( $RamSizeGB * 1024 ) * 3 / 4"

	# use MB avoid 32 bit overflow
	if [ $zRamSizeMB -gt 4096 ]; then
		let zRamSizeMB=4096
	fi

	# lz4kd isn't in this kernel, so this used to leave lz4. zstd packs
	# about a fifth more into the same RAM.
	echo zstd > /sys/block/zram0/comp_algorithm

	if [ -f /sys/block/zram0/disksize ]; then
		if [ -f /sys/block/zram0/use_dedup ]; then
			echo 1 > /sys/block/zram0/use_dedup
		fi
		echo "$zRamSizeMB""$diskSizeUnit" > /sys/block/zram0/disksize

		# ZRAM may use more memory than it saves if SLAB_STORE_USER
		# debug option is enabled.
		if [ -e /sys/kernel/slab/zs_handle ]; then
			echo 0 > /sys/kernel/slab/zs_handle/store_user
		fi
		if [ -e /sys/kernel/slab/zspage ]; then
			echo 0 > /sys/kernel/slab/zspage/store_user
		fi

		mkswap /dev/block/zram0
		swapon /dev/block/zram0 -p 32758
	fi
}

function configure_read_ahead_kb_values() {
	dmpts=$(ls /sys/block/*/queue/read_ahead_kb | grep -e dm -e mmc)
	ra_kb=128

	if [ -f /sys/block/mmcblk0/bdi/read_ahead_kb ]; then
		echo $ra_kb > /sys/block/mmcblk0/bdi/read_ahead_kb
	fi
	if [ -f /sys/block/mmcblk0rpmb/bdi/read_ahead_kb ]; then
		echo $ra_kb > /sys/block/mmcblk0rpmb/bdi/read_ahead_kb
	fi
	for dm in $dmpts; do
		echo $ra_kb > $dm
	done
}

function configure_memory_parameters() {
	# mmd sets zram up on boot_completed (mmd.zram.* in system.prop): lz4
	# for the swap path and zstd recompression of idle pages. Only set it
	# up here before Android 16, which has no mmd. Don't go by
	# mmd.zram.enabled: on PenguinOS mmd --set-property sets it after this
	# runs, zram ended up zstd-only from here and mmd_setup aborted on the
	# busy device.
	if [ "`getprop ro.build.version.sdk`" -lt 36 ]; then
		configure_zram_parameters
	fi
	configure_read_ahead_kb_values
	# Swap is zram, so swapping anon out is cheaper than refaulting
	# file pages from storage. File refaults ran about 4x anon ones at 100;
	# lean further towards zram (MGLRU takes up to 200).
	echo 160 > /proc/sys/vm/swappiness

	# Keep the dentry and inode caches longer than the page cache, so file
	# lookups and app starts don't go back to the storage as often
	echo 60 > /proc/sys/vm/vfs_cache_pressure

	# extra_free_kbytes raises the low and high watermarks, but only wsf
	# spaces them out. At 1 kswapd woke at low, freed about 2 MB and went back
	# to sleep, so bursts hit the min watermark and lmkd killed down to
	# perceptible apps. 1% of RAM between them still left bursts such as a
	# video transcode hitting min, and lmkd killed the launcher and GMS;
	# 2% wakes kswapd early enough.
	echo 200 > /proc/sys/vm/watermark_scale_factor

	MemTotalStr=`cat /proc/meminfo | grep MemTotal`
	MemTotal=${MemTotalStr:16:8}
	if [ $MemTotal -le 8388608 ]; then
		echo 0 > /proc/sys/vm/watermark_boost_factor
	fi
}

# The pinned 6.18 build loads sched-wlt with schedutil. Only apply the
# legacy WALT controls when that governor is actually present.
if [ -d /proc/sys/walt ]; then
# Core control parameters for gold
# Prefer CPU4 for isolation based on the thermal characteristics.
echo 1 0 0 > /sys/devices/system/cpu/cpu4/core_ctl/not_preferred
echo 1 > /sys/devices/system/cpu/cpu4/core_ctl/min_cpus
echo 60 > /sys/devices/system/cpu/cpu4/core_ctl/busy_up_thres
echo 30 > /sys/devices/system/cpu/cpu4/core_ctl/busy_down_thres
echo 100 > /sys/devices/system/cpu/cpu4/core_ctl/offline_delay_ms
echo 3 > /sys/devices/system/cpu/cpu4/core_ctl/task_thres

# Core control parameters for gold+
echo 0 > /sys/devices/system/cpu/cpu7/core_ctl/min_cpus
echo 60 > /sys/devices/system/cpu/cpu7/core_ctl/busy_up_thres
echo 30 > /sys/devices/system/cpu/cpu7/core_ctl/busy_down_thres
echo 100 > /sys/devices/system/cpu/cpu7/core_ctl/offline_delay_ms
echo 1 > /sys/devices/system/cpu/cpu7/core_ctl/task_thres

# Controls how many more tasks should be eligible to run on gold CPUs
# w.r.t number of gold CPUs available to trigger assist (max number of
# tasks eligible to run on previous cluster minus number of CPUs in
# the previous cluster).
#
# Setting to 1 by default which means there should be at least
# 4 tasks eligible to run on gold cluster (tasks running on gold cores
# plus misfit tasks on silver cores) to trigger assitance from gold+.

# Disable Core control on silver
echo 0 > /sys/devices/system/cpu/cpu0/core_ctl/enable

# Keep core control off on gold and gold+ too: on 6.12 it pauses big cores
# outright, which costs wake-up latency, and idle cores already sleep in
# their CPU idle states
echo 0 > /sys/devices/system/cpu/cpu4/core_ctl/enable
echo 0 > /sys/devices/system/cpu/cpu7/core_ctl/enable

# Setting b.L scheduler parameters
# WALT rejects an upmigrate below the current downmigrate, so lower
# downmigrate first; the other order left upmigrate at its 95% default
echo 65 85 > /proc/sys/walt/sched_downmigrate
echo 71 95 > /proc/sys/walt/sched_upmigrate
echo 85 > /proc/sys/walt/sched_group_downmigrate
echo 100 > /proc/sys/walt/sched_group_upmigrate
echo 1 > /proc/sys/walt/sched_walt_rotate_big_tasks
# Load is tracked in 12 ms windows instead of 20, so the clocks follow a
# burst up and come back down after it sooner
echo 3 > /proc/sys/walt/sched_ravg_window_nr_ticks


echo 0 > /proc/sys/walt/sched_coloc_busy_hysteresis_enable_cpus

# configure governor settings for silver cluster
echo "walt" > /sys/devices/system/cpu/cpufreq/policy0/scaling_governor
echo 0 > /sys/devices/system/cpu/cpufreq/policy0/walt/down_rate_limit_us
echo 0 > /sys/devices/system/cpu/cpufreq/policy0/walt/up_rate_limit_us
echo 1152000 > /sys/devices/system/cpu/cpufreq/policy0/walt/hispeed_freq
echo 1 > /sys/devices/system/cpu/cpufreq/policy0/walt/pl

# configure input boost settings
echo 1324800 0 0 0 0 0 0 0 > /proc/sys/walt/input_boost/input_boost_freq
echo 120 > /proc/sys/walt/input_boost/input_boost_ms

# configure governor settings for gold cluster
echo "walt" > /sys/devices/system/cpu/cpufreq/policy4/scaling_governor
echo 0 > /sys/devices/system/cpu/cpufreq/policy4/walt/down_rate_limit_us
echo 0 > /sys/devices/system/cpu/cpufreq/policy4/walt/up_rate_limit_us
echo 1228800 > /sys/devices/system/cpu/cpufreq/policy4/walt/hispeed_freq
echo 85 > /sys/devices/system/cpu/cpufreq/policy4/walt/hispeed_load
echo 0 > /sys/devices/system/cpu/cpufreq/policy4/walt/rtg_boost_freq
echo 1 > /sys/devices/system/cpu/cpufreq/policy4/walt/pl

# configure governor settings for gold+ cluster
echo "walt" > /sys/devices/system/cpu/cpufreq/policy7/scaling_governor
echo 0 > /sys/devices/system/cpu/cpufreq/policy7/walt/down_rate_limit_us
echo 0 > /sys/devices/system/cpu/cpufreq/policy7/walt/up_rate_limit_us
echo 1324800 > /sys/devices/system/cpu/cpufreq/policy7/walt/hispeed_freq
echo 85 > /sys/devices/system/cpu/cpufreq/policy7/walt/hispeed_load
echo 0 > /sys/devices/system/cpu/cpufreq/policy7/walt/rtg_boost_freq
echo 1 > /sys/devices/system/cpu/cpufreq/policy7/walt/pl

# colocation V3 settings
echo 691200 > /sys/devices/system/cpu/cpufreq/policy0/walt/rtg_boost_freq
echo 51 > /proc/sys/walt/sched_min_task_util_for_boost
echo 35 > /proc/sys/walt/sched_min_task_util_for_colocation
echo 20000000 > /proc/sys/walt/sched_task_unfilter_period

# Enable conservative pl
echo 1 > /proc/sys/walt/sched_conservative_pl
else
# Keep schedutil for sched-wlt. Avoid restarting an already active governor.
for policy in /sys/devices/system/cpu/cpufreq/policy*; do
	[ -f "$policy/scaling_governor" ] || continue
	read -r governor < "$policy/scaling_governor" || continue
	[ "$governor" = schedutil ] || echo schedutil > "$policy/scaling_governor"
done
fi

# Frequency floors, for either governor
echo 300000 > /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq
echo 691200 > /sys/devices/system/cpu/cpufreq/policy4/scaling_min_freq
echo 806400 > /sys/devices/system/cpu/cpufreq/policy7/scaling_min_freq

# Memory and L3 DCVS: 6.12 sets them up from the device tree (bus_dcvs);
# the 5.4 memlat and bw_hwmon devfreq nodes are gone.

# Suspend with s2idle. Deep suspend goes through PSCI SYSTEM_SUSPEND,
# which never reaches AOSS sleep, CX collapse or DDR self-refresh on 6.12
echo s2idle > /sys/power/mem_sleep

# WALT turns the full throttle boost on at init for a fast boot and leaves
# it to post_boot to turn off; left on, every task ran on the big cores
[ -d /proc/sys/walt ] && echo 0 > /proc/sys/walt/sched_boost

configure_memory_parameters

# init.lahaina.perf.rc applies runtime cpusets and IRQ affinity on this signal.
setprop vendor.post_boot.parsed 1
