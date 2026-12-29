// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * Progress-driven predictive-back return transition state (`0f..1f` scrub -> [cancel] or [commit])
 * decoupled from AndroidX Activity so app hosts can wire Android 14+ `PredictiveBackHandler`
 * directly without adding an Activity dependency to `:parchment-compose-native`.
 */
@Stable
public class ParchmentBackReturnState {
    /** Clamped predictive-back scrub progress in `[0f, 1f]`. */
    public var progress: Float by mutableFloatStateOf(0f)
        private set

    /** Whether a predictive-back scrub gesture is currently active. */
    public var isActive: Boolean by mutableStateOf(false)
        private set

    /** Whether the most recent gesture committed the return transition. */
    public var isCommitted: Boolean by mutableStateOf(false)
        private set

    /** Starts a new predictive-back gesture from `0f` progress. */
    public fun start() {
        isActive = true
        isCommitted = false
        progress = 0f
    }

    /**
     * Updates the active scrub.
     *
     * @param progress finite gesture fraction, clamped to the interval from zero to one
     */
    public fun updateProgress(progress: Float) {
        require(progress.isFinite()) { "Predictive back progress must be finite." }
        isActive = true
        isCommitted = false
        this.progress = progress.coerceIn(0f, 1f)
    }

    /** Cancels the active gesture and restores progress to `0f`. */
    public fun cancel() {
        isActive = false
        isCommitted = false
        progress = 0f
    }

    /** Commits the return transition at `1f` progress. */
    public fun commit() {
        isActive = false
        isCommitted = true
        progress = 1f
    }

    /** Resets active, committed, and progress state back to idle. */
    public fun reset() {
        isActive = false
        isCommitted = false
        progress = 0f
    }
}

/**
 * Remembers a [ParchmentBackReturnState] across recompositions.
 *
 * @return the state that receives gesture progress and completion events
 */
@Composable
public fun rememberParchmentBackReturnState(): ParchmentBackReturnState = remember { ParchmentBackReturnState() }
