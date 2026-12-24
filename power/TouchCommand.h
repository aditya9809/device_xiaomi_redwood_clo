// SPDX-License-Identifier: Apache-2.0
#pragma once

#include <array>
#include <cstdint>

namespace redwood {

// Suvkernel redwood-6.18-modules at 75b07a8, redwood/xiaomitouch/xiaomi_touch.{c,h}.
// SET_CUR_VALUE transfers all MAX_BUF_SIZE words in both directions.
constexpr unsigned long kSetCurrentValue = 0x5400;
using TouchCommand = std::array<int32_t, 256>;

inline TouchCommand doubleTapCommand(bool enabled) {
    constexpr int32_t kPrimaryTouch = 0;
    constexpr int32_t kDoubleTap = 14;
    return {kPrimaryTouch, kDoubleTap, enabled ? 1 : 0};
}

}  // namespace redwood
