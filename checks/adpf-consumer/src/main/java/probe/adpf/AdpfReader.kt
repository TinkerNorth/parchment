// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package probe.adpf

import mobi.parchment.adpf.AdpfWorkloadHintSink
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.WorkloadHintSink

fun attachAdpfSink(view: AbstractAdapterView<*, *>): Boolean {
    val available = AdpfWorkloadHintSink.isAvailable()
    val sink = AdpfWorkloadHintSink.create()
    view.setWorkloadHintSink(sink)
    sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN)
    val accepted =
        sink.isActive &&
            sink.dispatchedHintCount >= 0 &&
            sink.acceptedHintCount >= 0 &&
            sink.rateLimitedHintCount >= 0 &&
            (sink.lastResultCode == AdpfWorkloadHintSink.RESULT_OK ||
                sink.lastResultCode == AdpfWorkloadHintSink.RESULT_UNAVAILABLE ||
                sink.lastResultCode != 0)
    view.setWorkloadHintSink(null)
    sink.close()
    sink.close()
    return available && accepted
}
