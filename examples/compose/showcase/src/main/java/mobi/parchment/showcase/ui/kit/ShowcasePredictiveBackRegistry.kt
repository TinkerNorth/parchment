// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

@Stable
internal interface ShowcaseBackInterceptor {
    val isActive: Boolean

    fun onBackStarted() {
        // Default no-op when stage only handles committed back press.
    }

    fun onBackProgressed(progress: Float) {
        check(progress.isFinite())
    }

    fun onBackCancelled() {
        // Default no-op when stage has no scrub state to restore.
    }

    fun onBackPressed(): Boolean
}

@Stable
internal class ShowcasePredictiveBackRegistry {
    private enum class Target {
        IDLE,
        PARENT,
        DETAIL,
        RETIRED,
    }

    private var activeInterceptor: ShowcaseBackInterceptor? by mutableStateOf(null)
    private var startedInterceptor: ShowcaseBackInterceptor? = null
    private var target by mutableStateOf(Target.IDLE)

    fun register(interceptor: ShowcaseBackInterceptor) {
        if (activeInterceptor !== interceptor) {
            activeInterceptor = interceptor
            retireDetail()
        }
    }

    fun unregister(interceptor: ShowcaseBackInterceptor) {
        if (activeInterceptor === interceptor) {
            activeInterceptor = null
            retireDetail()
        }
    }

    // A disappearing detail still owns the terminal event. Release the actual
    // composable immediately so a replacement cannot receive progress or commit.
    private fun retireDetail() {
        val previous = startedInterceptor ?: return
        startedInterceptor = null
        target = Target.RETIRED
        previous.onBackCancelled()
    }

    fun hasActiveInterceptor(): Boolean =
        when (target) {
            Target.RETIRED, Target.DETAIL -> true
            else -> activeInterceptor?.isActive == true
        }

    fun dispatchStarted(): Boolean {
        if (target != Target.IDLE) dispatchCancelled()
        val detail = activeInterceptor?.takeIf { it.isActive }
        target = if (detail == null) Target.PARENT else Target.DETAIL
        startedInterceptor = detail
        detail?.onBackStarted()
        return detail != null
    }

    fun dispatchProgressed(progress: Float): Boolean {
        val detail = startedInterceptor ?: return target == Target.RETIRED
        if (detail.isActive) {
            if (progress.isFinite()) detail.onBackProgressed(progress.coerceIn(0f, 1f))
        } else {
            retireDetail()
        }
        return true
    }

    fun dispatchCancelled(): Boolean = finish(commit = false)

    fun dispatchPressed(): Boolean {
        if (target != Target.IDLE) return finish(commit = true)
        val detail = activeInterceptor
        return detail != null && detail.isActive && detail.onBackPressed()
    }

    private fun finish(commit: Boolean): Boolean {
        val previous = target
        val detail = startedInterceptor
        startedInterceptor = null
        target = Target.IDLE
        if (detail == null) return previous == Target.RETIRED
        if (!commit || !detail.isActive || !detail.onBackPressed()) detail.onBackCancelled()
        return true
    }
}
