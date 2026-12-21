// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade

import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.WorkloadHintSink

internal fun requireInstalledSink(view: AbstractAdapterView<*, *>): WorkloadHintSink =
    view.workloadHintSink

internal fun clearRangeSpec(view: AbstractAdapterView<*, *>) {
    view.setWorkingRangeSpec(null)
}
