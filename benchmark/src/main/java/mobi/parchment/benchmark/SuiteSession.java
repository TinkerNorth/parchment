// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

interface SuiteSession {
    void prepare();

    boolean isMeasuring();

    boolean step(long frameTimeNanos);

    SuiteFixtures.WorkloadOutcome finish();
}
