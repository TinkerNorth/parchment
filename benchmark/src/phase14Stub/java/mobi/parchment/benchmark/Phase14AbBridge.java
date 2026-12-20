// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.app.Instrumentation;
import android.os.Bundle;

final class Phase14AbBridge {
    private Phase14AbBridge() {}

    static Object onCreate(final Phase14AbActivity activity, final Bundle savedInstanceState) {
        throw new UnsupportedOperationException("Phase 14 A/B requires candidate track");
    }

    static void onDestroy(final Phase14AbActivity activity, final Object session) {}

    static void runInstrumentation(final Instrumentation instrumentation, final Bundle arguments) {
        throw new UnsupportedOperationException("Phase 14 A/B requires candidate track");
    }
}
