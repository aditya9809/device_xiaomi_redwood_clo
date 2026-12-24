/*
 * Copyright (C) 2025 The LineageOS Project
 *           (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

#include <aidl/vendor/aospa/power/BnPowerFeature.h>
#include <android-base/unique_fd.h>
#include <android-base/logging.h>
#include <fcntl.h>
#include <sys/ioctl.h>

#include "TouchCommand.h"

namespace aidl {
namespace vendor {
namespace aospa {
namespace power {

bool setDeviceSpecificFeature(Feature feature, bool enabled) {
    switch (feature) {
        case Feature::DOUBLE_TAP: {
            ::android::base::unique_fd fd(open("/dev/xiaomi-touch", O_RDWR | O_CLOEXEC));
            if (fd.get() < 0) {
                PLOG(ERROR) << "Cannot open /dev/xiaomi-touch";
                return false;
            }
            auto command = redwood::doubleTapCommand(enabled);
            const int rc = ioctl(fd.get(), redwood::kSetCurrentValue, command.data());
            if (rc < 0) {
                PLOG(ERROR) << "Cannot set double tap to wake";
                return false;
            }
            // A partial copy returns a positive byte count. The driver reports
            // the actual setModeValue status in the first word on success.
            if (rc != 0 || command[0] < 0) {
                LOG(ERROR) << "Touch command failed, uncopied bytes=" << rc
                           << ", driver status=" << command[0];
                return false;
            }
            return true;
        }
        default:
            return false;
    }
}

}  // namespace power
}  // namespace aospa
}  // namespace vendor
}  // namespace aidl
