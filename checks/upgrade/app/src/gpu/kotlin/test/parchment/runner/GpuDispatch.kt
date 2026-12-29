// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.runner

import mobi.parchment.widget.adapterview.WorkloadHintSink
import test.parchment.upgrade.LegacySink

internal fun verifyGpuDispatch() {
    val legacy = LegacySink()
    val sink: WorkloadHintSink = legacy
    sink.notifyGpuWorkloadIncrease(false, 0L)
    legacy.verifyCalls(0, 0)
    sink.notifyGpuWorkloadIncrease(true, 0L)
    legacy.verifyCalls(0, 1)
    sink.notifyGpuWorkloadIncrease()
    legacy.verifyCalls(0, 2)
}
