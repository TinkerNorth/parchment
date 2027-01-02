// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.haptics;

import androidx.annotation.NonNull;

/** Instrumented-test helper providing deterministic clock access without widening prod APIs. */
public final class HapticDetentTestSupport {

    public interface TestClock {
        long nowMs();
    }

    private HapticDetentTestSupport() {}

    @NonNull
    public static HapticDetentController createWithClock(
            @NonNull final HapticDetentConfig config, @NonNull final TestClock clock) {
        return new HapticDetentController(config, clock::nowMs);
    }
}
