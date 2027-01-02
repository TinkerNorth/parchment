// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.testing

import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.ParchmentPlaybackEligibility
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusConfig
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.observers.playbackFrame
import mobi.parchment.compose.lazy.rememberParchmentPlaybackFocusState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.TimeUnit

internal abstract class DwellLifecycleHarness : LifecycleOwner {
    override val lifecycle = LifecycleRegistry(this)
    private val clock = BroadcastFrameClock()
    protected val scope = CoroutineScope(Dispatchers.Main + clock)
    protected val recomposer = Recomposer(scope.coroutineContext)
    protected val composition = Composition(EmptyApplier(), recomposer)
    protected val state = ParchmentState()
    protected val all = ParchmentPlaybackEligibility { _, _ -> true }
    protected val none = ParchmentPlaybackEligibility { _, _ -> false }
    protected val eligibility = mutableStateOf(all)
    protected lateinit var focus: ParchmentPlaybackFocusState

    @Before
    fun start() {
        lifecycle.currentState = Lifecycle.State.STARTED
        state.applyMeasureResult(playbackFrame(), 500, 0, null)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
    }

    @After
    fun close() {
        composition.dispose()
        recomposer.cancel()
        scope.cancel()
        advance()
    }

    protected fun playback(dwell: Long = 0L) {
        val config = ParchmentPlaybackFocusConfig(dwellMillis = dwell)
        bind { focus = rememberParchmentPlaybackFocusState(state, config, eligibility.value) }
    }

    protected fun assertIdle() {
        assertNull(focus.activePlaybackKey)
        assertNull(focus.upcomingPlaybackKey)
        assertEquals(-1, focus.activePlaybackIndex)
        assertEquals(-1, focus.upcomingPlaybackIndex)
        assertFalse(focus.isScrollingTooFast)
    }

    protected fun stop() {
        lifecycle.currentState = Lifecycle.State.CREATED
    }

    protected fun restart() {
        lifecycle.currentState = Lifecycle.State.STARTED
    }

    protected fun replaceLayout() {
        state.applyMeasureResult(playbackFrame(leadingKey = 20_000L), 500, 0, null)
    }

    protected fun stopAndRestart() {
        stop()
        replaceLayout()
        restart()
    }

    protected fun bind(content: @Composable () -> Unit) {
        setContent(composition, content)
        advance()
    }

    protected fun startInline(content: @Composable () -> Unit) {
        stop()
        val inlineRecomposer = Recomposer(Dispatchers.Main.immediate + clock)
        val inlineComposition = Composition(EmptyApplier(), inlineRecomposer)
        try {
            setContent(inlineComposition, content)
            restart()
        } finally {
            inlineComposition.dispose()
            inlineRecomposer.cancel()
        }
    }

    private fun setContent(
        host: Composition,
        content: @Composable () -> Unit,
    ) {
        host.setContent {
            CompositionLocalProvider(
                LocalLifecycleOwner provides this,
                LocalLayoutDirection provides LayoutDirection.Ltr,
                content = content,
            )
        }
    }

    protected fun advance(millis: Long = 0L) {
        Snapshot.sendApplyNotifications()
        val main = shadowOf(Looper.getMainLooper())
        main.idleFor(millis, TimeUnit.MILLISECONDS)
        clock.sendFrame(SystemClock.uptimeMillis() * 1_000_000L)
        Snapshot.sendApplyNotifications()
        main.idle()
    }

    private class EmptyApplier : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(
            index: Int,
            instance: Unit,
        ) = Unit

        override fun insertBottomUp(
            index: Int,
            instance: Unit,
        ) = Unit

        override fun remove(
            index: Int,
            count: Int,
        ) = Unit

        override fun move(
            from: Int,
            to: Int,
            count: Int,
        ) = Unit

        override fun onClear() = Unit
    }
}
