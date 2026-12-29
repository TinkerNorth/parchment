// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade;

import mobi.parchment.widget.adapterview.WorkloadHintSink;

public final class LegacySink implements WorkloadHintSink {
    private int mCpuCalls;
    private int mGpuCalls;

    @Override
    public void notifyWorkloadIncrease(final boolean cpu, final boolean gpu, final Reason reason) {
        if (cpu && !gpu && reason == Reason.FLING_START) {
            mCpuCalls++;
        } else if (gpu && !cpu && reason == Reason.PROGRAMMATIC_JUMP) {
            mGpuCalls++;
        } else {
            throw new AssertionError("Unexpected workload hint " + cpu + "/" + gpu + "/" + reason);
        }
    }

    public void verifyCalls(final int cpu, final int gpu) {
        JavaContractProbe.check(mCpuCalls == cpu, "Unexpected CPU workload hint count");
        JavaContractProbe.check(mGpuCalls == gpu, "Unexpected GPU workload hint count");
    }
}
