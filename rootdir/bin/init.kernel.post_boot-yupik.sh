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

function configure_memory_parameters() {
	# Android 17 mmd owns zram sizing, compression and activation.
	# Only tune mapped block devices. Redwood uses UFS, not eMMC.
	for node in /sys/block/dm-*/queue/read_ahead_kb; do
		[ -w "$node" ] && echo 128 > "$node"
	done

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

	# Parse the value by field. Spacing varies with the amount of usable RAM.
	if read -r label kb unit < /proc/meminfo && [ "$label" = "MemTotal:" ] &&
			[ "$unit" = kB ]; then
		case "$kb" in
			''|*[!0-9]*) return ;;
		esac
		if [ "$kb" -gt 0 ] && [ "$kb" -le 8388608 ]; then
			echo 0 > /proc/sys/vm/watermark_boost_factor
		fi
	fi
}

# This kernel loads sched-wlt alongside schedutil. Apply each cluster's
# baseline only when it is below the requested floor, leaving active
# performance requests and thermal ceilings intact.
function configure_policy() {
	typeset policy=/sys/devices/system/cpu/cpufreq/policy$1
	typeset floor=$2 governor current maximum available
	[ -d "$policy" ] || return 0
	read -r governor < "$policy/scaling_governor" || return 0
	if [ "$governor" != schedutil ]; then
		read -r available < "$policy/scaling_available_governors" || return 0
		case " $available " in
			*" schedutil "*) echo schedutil > "$policy/scaling_governor" || return 0 ;;
			*) return 0 ;;
		esac
	fi
	read -r current < "$policy/scaling_min_freq" || return 0
	read -r maximum < "$policy/scaling_max_freq" || return 0
	if [ "$current" -lt "$floor" ] && [ "$maximum" -ge "$floor" ]; then
		echo "$floor" > "$policy/scaling_min_freq"
	fi
}

configure_policy 0 300000
configure_policy 4 691200
configure_policy 7 806400

# Keep the platform suspend path selected by the redwood 6.18 tree.
echo s2idle > /sys/power/mem_sleep

configure_memory_parameters

# init.lahaina.perf.rc applies runtime cpusets and IRQ affinity on this signal.
setprop vendor.post_boot.parsed 1
