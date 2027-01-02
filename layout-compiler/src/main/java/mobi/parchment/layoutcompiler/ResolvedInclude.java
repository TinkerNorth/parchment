// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

/** Resolved static {@code <include>} target layout tree and source metadata. */
final class ResolvedInclude {
    final String sourceName;
    final XmlElement root;

    ResolvedInclude(final String sourceName, final XmlElement root) {
        this.sourceName = sourceName;
        this.root = root;
    }
}
