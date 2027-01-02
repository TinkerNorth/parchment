// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.core

// Primitive Float equality treats both signs of zero as equal.
internal fun Float.numericHash(): Int = if (this == 0f) 0 else hashCode()
