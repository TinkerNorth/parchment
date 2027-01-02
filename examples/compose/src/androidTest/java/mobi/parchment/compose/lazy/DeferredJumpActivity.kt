// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import java.io.FileDescriptor
import java.io.PrintWriter

/** Exercise an actual task restart while a measured list has a pending jump and a subsequent drag. */
class DeferredJumpActivity : ComponentActivity() {
    private val rows = (100L..107L).toList()
    private val estimates = ParchmentItemExtentProvider { _, _ -> 64 }
    private var measuring by mutableStateOf(true)
    private var result = "waiting"
    private var viewportTop = Float.NaN

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val restored = savedInstanceState != null
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                val frame = Modifier.requiredSize(160.dp, 128.dp)
                Box(frame.onGloballyPositioned { viewportTop = it.positionInRoot().y }) {
                    val state = rememberParchmentState(2)
                    val viewport =
                        Modifier.layout { measurable, constraints ->
                            if (!measuring) return@layout layout(0, 0) {}
                            val child = measurable.measure(constraints)
                            layout(child.width, child.height) { child.place(0, 0) }
                        }
                    LazyParchmentList(viewport, state, extentProvider = estimates, overscrollEffect = null) {
                        items(rows, key = { it }) { key ->
                            Box(
                                Modifier.height(64.dp).fillMaxSize().onGloballyPositioned {
                                    val y = it.positionInRoot().y - viewportTop
                                    val startingRow = key == 102L && y == 0f
                                    if (restored && key == 103L) {
                                        result = "restored key=$key y=$y index=${state.firstVisibleItemIndex}"
                                    } else if (!restored && startingRow && result == "waiting") {
                                        result = "placed"
                                        window.decorView.post { deferJump(state) }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    private fun deferJump(state: ParchmentState) {
        measuring = false
        runBlocking { state.scrollToItem(3, 7) }
        val requested = state.scrollOffsetPixels
        val consumed = state.dispatchRawDelta(5f)
        val delta = state.scrollOffsetPixels - requested
        result = "pending key=102 consumed=$consumed delta=$delta index=${state.firstVisibleItemIndex}"
    }

    override fun dump(
        prefix: String,
        fd: FileDescriptor?,
        writer: PrintWriter,
        args: Array<out String>?,
    ) {
        super.dump(prefix, fd, writer, args)
        writer.println("${prefix}DeferredJump $result")
    }
}
