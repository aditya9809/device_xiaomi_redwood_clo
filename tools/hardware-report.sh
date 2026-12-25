#!/system/bin/sh
# SPDX-License-Identifier: Apache-2.0
# Read-only. Exclude scan results, identifiers, paired devices and raw logs.
printf 'device=%s sku=%s kernel=%s\n' "$(getprop ro.product.device)" \
    "$(getprop ro.boot.product.hardware.sku)" "$(uname -r)"
printf 'Wi-Fi setting=%s Bluetooth setting=%s\n' \
    "$(settings get global wifi_on)" "$(settings get global bluetooth_on)"

echo "Framework services"
for name in netd wifi wifip2p wifiaware wifirtt bluetooth_manager connectivity \
        phone location sensorservice media.camera media.audio_flinger audio \
        fingerprint display SurfaceFlinger vibrator_manager usb nfc consumer_ir \
        battery thermalservice; do
    service check "$name"
done

echo "Declared features"
features=$(pm list features)
for item in wifi wifi.direct wifi.aware wifi.rtt wifi.passpoint bluetooth bluetooth_le \
        location.gps telephony camera.any camera.front microphone fingerprint \
        sensor.accelerometer sensor.gyroscope sensor.proximity sensor.light \
        sensor.barometer usb.host nfc consumerir; do
    if [ -z "$features" ]; then state=unknown
    elif printf '%s\n' "$features" | grep -Fxq "feature:android.hardware.$item"; then
        state=declared
    else state=unlisted
    fi
    printf '%s %s\n' "$item" "$state"
done

echo "Visible kernel modules"
for name in cfg80211 icnss2 wlan_firmware_service wlan btpower bluetooth btqca \
        qrtr rmnet_core msm_drm msm_kgsl camera q6_dlkm goodix_fp xiaomi_touch \
        nxp_nci ir_spi usbrole qti_battery_charger mi_thermal; do
    if [ -d "/sys/module/$name" ]; then state=visible; else state=unavailable; fi
    printf '%s %s\n' "$name" "$state"
done
for path in /sys/class/net/wlan0 /vendor/firmware/wlan/qca_cld/WCNSS_qcom_cfg.ini \
        /vendor/firmware/regulatory.db /vendor/firmware/regulatory.db.p7s \
        /vendor/firmware_mnt /vendor/bt_firmware; do
    if [ -e "$path" ]; then state=visible; else state=unavailable; fi
    printf '%s %s\n' "$path" "$state"
done

# Distinguish kernel support from Android actually bringing up networking.
printf 'SELinux=%s\n' "$(getenforce)"
for prop in init.svc.netd init.svc.bpfloader bpf.progs_loaded sys.boot_completed \
        ro.boot.slot_suffix ro.virtual_ab.enabled init.svc.update_engine; do
    value=$(getprop "$prop")
    printf '%s=%s\n' "$prop" "${value:-unknown}"
done
if grep -q ' /sys/fs/bpf bpf ' /proc/mounts; then
    echo "BPF filesystem mounted"
else
    echo "BPF mount unavailable"
fi
