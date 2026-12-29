// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade

import android.app.Activity
import android.os.Build
import mobi.parchment.adpf.AdpfWorkloadHintSink
import mobi.parchment.widget.adapterview.WorkloadHintSink
import mobi.parchment.widget.adapterview.listview.ListView

internal fun verifySurface(activity: Activity) {
    val available = AdpfWorkloadHintSink.isAvailable()
    val sink = AdpfWorkloadHintSink.create()
    val list = ListView<Rows>(activity)
    try {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) check(!available)
        if (!available) check(!sink.isActive)
        list.workloadHintSink = sink
        check(list.workloadHintSink === sink)
        val active = sink.isActive
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.FLING_START)
        check(sink.dispatchedHintCount == if (active) 1 else 0)
    } finally {
        list.workloadHintSink = null
        sink.close()
    }
    check(list.workloadHintSink == null)
    val count = sink.dispatchedHintCount
    sink.close()
    sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN)
    check(!sink.isActive && sink.dispatchedHintCount == count)
}

internal fun Activity.verify310Surface() = Unit
