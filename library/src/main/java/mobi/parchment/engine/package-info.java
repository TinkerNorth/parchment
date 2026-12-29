// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

/**
 * Pure-JVM geometry, indexing, projection, and scroll-physics engine SPI shared across Parchment
 * modules.
 *
 * <p>Types in this package carry {@link androidx.annotation.RestrictTo} with {@link
 * androidx.annotation.RestrictTo.Scope#LIBRARY_GROUP} and have zero Android framework dependencies
 * so they can be shared directly by Views, Jetpack Compose, and RecyclerView hosts and verified on
 * the host JVM with strict zero-allocation contracts.
 */
package mobi.parchment.engine;
