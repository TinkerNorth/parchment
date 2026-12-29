// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.List;

/** Immutable layout node after static {@code <include>} and {@code <merge>} expansion. */
final class ExpandedElement {
    final String tag;
    final int lineNumber;
    final String sourceName;
    final List<XmlAttribute> attributes;
    final boolean suppressStyleLayoutParams;
    final List<ExpandedElement> children;

    ExpandedElement(
            final String tag,
            final int lineNumber,
            final String sourceName,
            final List<XmlAttribute> attributes,
            final boolean suppressStyleLayoutParams,
            final List<ExpandedElement> children) {
        this.tag = tag;
        this.lineNumber = lineNumber;
        this.sourceName = sourceName;
        this.attributes = attributes;
        this.suppressStyleLayoutParams = suppressStyleLayoutParams;
        this.children = children;
    }
}
