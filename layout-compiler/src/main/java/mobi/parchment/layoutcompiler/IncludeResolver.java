// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

/** Resolves a validated {@code <include layout="@layout/..." />} reference at compile time. */
@FunctionalInterface
interface IncludeResolver {
    ResolvedInclude resolve(String layoutName, String referrerSource, int referrerLine);
}
