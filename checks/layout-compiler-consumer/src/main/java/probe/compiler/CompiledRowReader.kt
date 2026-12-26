// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package probe.compiler

import android.content.Context
import android.view.View
import android.view.ViewGroup
import mobi.parchment.widget.adapterview.TypedViewFactory
import probe.compiler.generated.CompiledCardRowFactory

fun compiledFactory(): TypedViewFactory = CompiledCardRowFactory.INSTANCE

fun createCompiledRow(
    context: Context,
    parent: ViewGroup?,
): View = CompiledRowHolder.createFactory().createView(context, parent, 0)
