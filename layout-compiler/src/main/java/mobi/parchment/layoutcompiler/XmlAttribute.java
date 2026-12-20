// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.Objects;

/** Immutable representation of an XML attribute parsed from an Android layout file. */
public final class XmlAttribute {
    private final String namespaceUri;
    private final String localName;
    private final String qualifiedName;
    private final String value;

    /**
     * Creates an immutable XML attribute.
     *
     * @param namespaceUri XML namespace URI, or {@code null} / empty for un-namespaced attributes
     * @param localName local attribute name without namespace prefix
     * @param qualifiedName raw XML qualified attribute name (for example {@code android:text})
     * @param value raw XML attribute value
     */
    public XmlAttribute(
            final String namespaceUri,
            final String localName,
            final String qualifiedName,
            final String value) {
        this.namespaceUri = namespaceUri == null ? "" : namespaceUri;
        this.localName = Objects.requireNonNull(localName, "localName");
        this.qualifiedName = Objects.requireNonNull(qualifiedName, "qualifiedName");
        this.value = Objects.requireNonNull(value, "value");
    }

    /**
     * Returns the attribute's XML namespace URI, or an empty string when un-namespaced.
     *
     * @return the XML namespace URI (never {@code null})
     */
    public String getNamespaceUri() {
        return namespaceUri;
    }

    /**
     * Returns the attribute's local name without its namespace prefix.
     *
     * @return the local attribute name
     */
    public String getLocalName() {
        return localName;
    }

    /**
     * Returns the attribute's qualified XML name.
     *
     * @return the qualified XML attribute name
     */
    public String getQualifiedName() {
        return qualifiedName;
    }

    /**
     * Returns the raw XML attribute value.
     *
     * @return the attribute value
     */
    public String getValue() {
        return value;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof XmlAttribute)) {
            return false;
        }
        final XmlAttribute that = (XmlAttribute) other;
        return namespaceUri.equals(that.namespaceUri)
                && localName.equals(that.localName)
                && qualifiedName.equals(that.qualifiedName)
                && value.equals(that.value);
    }

    @Override
    public int hashCode() {
        return Objects.hash(namespaceUri, localName, qualifiedName, value);
    }

    @Override
    public String toString() {
        return qualifiedName + "=\"" + value + "\"";
    }
}
