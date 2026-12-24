// SPDX-License-Identifier: Apache-2.0
#include "../power/TouchCommand.h"

#include <cassert>

int main() {
    static_assert(redwood::kSetCurrentValue == 0x5400);
    for (const bool enabled : {false, true}) {
        auto command = redwood::doubleTapCommand(enabled);
        static_assert(command.size() == 256);
        assert(command[0] == 0 && command[1] == 14 && command[2] == int(enabled));
        for (std::size_t i = 3; i < command.size(); ++i) assert(command[i] == 0);
        command.fill(0);  // Simulate the full driver reply.
    }
}
