// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.core

import androidx.compose.runtime.DisposableEffectResult

/**
 * Compose calls dispose when the effect leaves composition or a key changes. A shared SAM
 * captures the cleanup directly, avoiding a separate inlined adapter class for every effect.
 */
internal fun interface Disposal : DisposableEffectResult
