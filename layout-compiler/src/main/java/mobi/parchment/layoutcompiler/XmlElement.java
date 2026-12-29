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

    /**
     * Creates an immutable XML element node.
     *
     * @param tag XML element tag name
     * @param lineNumber 1-based source line number where the element appears, or {@code -1} if
     *     unavailable
     * @param attributes list of attributes declared on the element
     * @param children ordered list of child elements
     */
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

    /**
     * Returns the element's XML tag name.
     *
     * @return the XML tag name
     */
    public String getTag() {
        return tag;
    }

    /**
     * Returns the 1-based line number of this element in its source XML file, or {@code -1} if
     * unknown.
     *
     * @return the 1-based source line number, or {@code -1}
     */
    public int getLineNumber() {
        return lineNumber;
    }

    /**
     * Returns an unmodifiable list of attributes declared on this element.
     *
     * @return unmodifiable list of element attributes
     */
    public List<XmlAttribute> getAttributes() {
        return attributes;
    }

    /**
     * Returns an unmodifiable list of child elements in document order.
     *
     * @return unmodifiable list of child elements
     */
    public List<XmlElement> getChildren() {
        return children;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof XmlElement)) {
            return false;
        }
        final XmlElement that = (XmlElement) other;
        return lineNumber == that.lineNumber
                && tag.equals(that.tag)
                && attributes.equals(that.attributes)
                && children.equals(that.children);
    }

    @Override
    public int hashCode() {
        return Objects.hash(tag, lineNumber, attributes, children);
    }

    @Override
    public String toString() {
        return "<"
                + tag
                + " line="
                + lineNumber
                + " attrs="
                + attributes.size()
                + " children="
                + children.size()
                + ">";
    }
}
