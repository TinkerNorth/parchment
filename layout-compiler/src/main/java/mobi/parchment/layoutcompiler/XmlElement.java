// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Immutable representation of an XML element with source line metadata. */
public final class XmlElement {
    private final String tag;
    private final int lineNumber;
    private final List<XmlAttribute> attributes;
    private final List<XmlElement> children;

    public XmlElement(
            final String tag,
            final int lineNumber,
            final List<XmlAttribute> attributes,
            final List<XmlElement> children) {
        this.tag = Objects.requireNonNull(tag, "tag");
        this.lineNumber = lineNumber;
        this.attributes =
                Collections.unmodifiableList(
                        new ArrayList<>(Objects.requireNonNull(attributes, "attributes")));
        this.children =
                Collections.unmodifiableList(
                        new ArrayList<>(Objects.requireNonNull(children, "children")));
    }

    public String getTag() {
        return tag;
    }

    public int getLineNumber() {
        return lineNumber;
    }

    public List<XmlAttribute> getAttributes() {
        return attributes;
    }

    public List<XmlElement> getChildren() {
        return children;
    }
}
