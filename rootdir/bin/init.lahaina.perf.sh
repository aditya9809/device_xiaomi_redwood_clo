#!/vendor/bin/sh
#
# Copyright (C) 2024 Paranoid Android
# SPDX-License-Identifier: Apache-2.0
#

# Linux IRQ numbers can change between kernel builds. Resolve both names in
# one pass, including shared interrupts whose action list is comma separated.
while read -r number line; do
    number=${number%:}
    case "$number" in
        ''|*[!0-9]*) continue ;;
    esac
    case " ${line//,/ } " in
        *" msm_drm "*) cpu=2 ;;
        *" kgsl_3d0_irq "*) cpu=1 ;;
        *) continue ;;
    esac
    target="/proc/irq/$number/smp_affinity_list"
    if [ -w "$target" ]; then
        echo "$cpu" > "$target"
    fi
done < /proc/interrupts
