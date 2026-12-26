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
    public var progress: Float by mutableFloatStateOf(0f)
        private set

    public var isActive: Boolean by mutableStateOf(false)
        private set

    public var isCommitted: Boolean by mutableStateOf(false)
        private set

    public fun start() {
        isActive = true
        isCommitted = false
        progress = 0f
    }

    public fun updateProgress(progress: Float) {
        require(progress.isFinite()) { "Predictive back progress must be finite." }
        isActive = true
        isCommitted = false
        this.progress = progress.coerceIn(0f, 1f)
    }

    public fun cancel() {
        isActive = false
        isCommitted = false
        progress = 0f
    }

    public fun commit() {
        isActive = false
        isCommitted = true
        progress = 1f
    }

    public fun reset() {
        isActive = false
        isCommitted = false
        progress = 0f
    }
}

@Composable
public fun rememberParchmentBackReturnState(): ParchmentBackReturnState = remember { ParchmentBackReturnState() }
