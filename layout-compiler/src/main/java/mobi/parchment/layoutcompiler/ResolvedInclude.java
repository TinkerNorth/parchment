// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

/** Resolved static {@code <include>} target layout tree and source metadata. */
final class ResolvedInclude {
    final String layoutName;
    final String sourceName;
    final XmlElement root;

    ResolvedInclude(final String layoutName, final String sourceName, final XmlElement root) {
        this.layoutName = layoutName;
        this.sourceName = sourceName;
        this.root = root;
    }
}
