// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import javax.xml.XMLConstants;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.Locator;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * XXE-hardened SAX XML parser for Android layout files preserving exact source line numbers on
 * every {@link XmlElement}.
 */
public final class LayoutXmlParser {
    private static final String FEATURE_DISALLOW_DOCTYPE =
            "http://apache.org/xml/features/disallow-doctype-decl";
    private static final String FEATURE_EXTERNAL_GENERAL_ENTITIES =
            "http://xml.org/sax/features/external-general-entities";
    private static final String FEATURE_EXTERNAL_PARAMETER_ENTITIES =
            "http://xml.org/sax/features/external-parameter-entities";
    private static final String FEATURE_LOAD_EXTERNAL_DTD =
            "http://apache.org/xml/features/nonvalidating/load-external-dtd";

    private LayoutXmlParser() {}

    /**
     * Parses an Android layout XML file from disk using an XXE-hardened SAX parser.
     *
     * @param xmlFile path to the XML layout file
     * @return the parsed root {@link XmlElement}
     */
    public static XmlElement parse(final Path xmlFile) {
        Objects.requireNonNull(xmlFile, "xmlFile");
        final Path fileName = xmlFile.getFileName();
        final String sourceName = fileName != null ? fileName.toString() : xmlFile.toString();
        try (InputStream inputStream = Files.newInputStream(xmlFile)) {
            return parse(sourceName, inputStream);
        } catch (final IOException ex) {
            throw LayoutCompilationException.xmlError(
                    sourceName, -1, "Failed to read layout file: " + ex.getMessage(), ex);
        }
    }

    /**
     * Parses Android layout XML content from a UTF-8 string using an XXE-hardened SAX parser.
     *
     * @param sourceName logical source name used in diagnostics (for example {@code "row.xml"})
     * @param xmlContent raw XML layout content
     * @return the parsed root {@link XmlElement}
     */
    public static XmlElement parse(final String sourceName, final String xmlContent) {
        Objects.requireNonNull(xmlContent, "xmlContent");
        final byte[] bytes = xmlContent.getBytes(StandardCharsets.UTF_8);
        return parse(sourceName, new ByteArrayInputStream(bytes));
    }

    /**
     * Parses Android layout XML content from an input stream using an XXE-hardened SAX parser.
     *
     * @param sourceName logical source name used in diagnostics (for example {@code "row.xml"})
     * @param inputStream stream containing UTF-8 XML layout content
     * @return the parsed root {@link XmlElement}
     */
    public static XmlElement parse(final String sourceName, final InputStream inputStream) {
        Objects.requireNonNull(inputStream, "inputStream");
        final String safeSourceName =
                sourceName == null || sourceName.isEmpty() ? "<layout>" : sourceName;
        try {
            final SAXParser parser = createHardenedParser();
            final LayoutHandler handler = new LayoutHandler();
            final InputSource inputSource = new InputSource(inputStream);
            inputSource.setEncoding(StandardCharsets.UTF_8.name());
            parser.parse(inputSource, handler);
            if (handler.root == null) {
                throw LayoutCompilationException.xmlError(
                        safeSourceName, -1, "Layout XML contains no root element.", null);
            }
            return handler.root;
        } catch (final LayoutCompilationException ex) {
            throw ex;
        } catch (final SAXParseException ex) {
            throw LayoutCompilationException.xmlError(
                    safeSourceName, ex.getLineNumber(), ex.getMessage(), ex);
        } catch (final SAXException | ParserConfigurationException | IOException ex) {
            throw LayoutCompilationException.xmlError(safeSourceName, -1, ex.getMessage(), ex);
        }
    }

    private static SAXParser createHardenedParser()
            throws ParserConfigurationException, SAXException {
        final SAXParserFactory factory = SAXParserFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setXIncludeAware(false);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature(FEATURE_DISALLOW_DOCTYPE, true);
        factory.setFeature(FEATURE_EXTERNAL_GENERAL_ENTITIES, false);
        factory.setFeature(FEATURE_EXTERNAL_PARAMETER_ENTITIES, false);
        factory.setFeature(FEATURE_LOAD_EXTERNAL_DTD, false);
        final SAXParser parser = factory.newSAXParser();
        parser.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        parser.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        return parser;
    }

    private static final class LayoutHandler extends DefaultHandler {
        private final Deque<ElementBuilder> stack = new ArrayDeque<>();
        private Locator locator;
        private XmlElement root;

        @Override
        public void setDocumentLocator(final Locator locator) {
            this.locator = locator;
        }

        @Override
        public void startElement(
                final String uri,
                final String localName,
                final String qName,
                final Attributes attributes)
                throws SAXException {
            if (uri != null && !uri.isEmpty()) {
                throw new SAXParseException(
                        "Unsupported namespaced XML element '" + qName + "'.", locator);
            }
            final int line = locator != null ? locator.getLineNumber() : -1;
            final String tag = qName != null && !qName.isEmpty() ? qName : localName;
            final List<XmlAttribute> attrList = new ArrayList<>(attributes.getLength());
            for (int i = 0; i < attributes.getLength(); i++) {
                final String attrUri = attributes.getURI(i);
                final String attrQName = attributes.getQName(i);
                final String attrLocal = attributes.getLocalName(i);
                if (XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals(attrUri)
                        || XMLConstants.XMLNS_ATTRIBUTE.equals(attrQName)
                        || (attrQName != null && attrQName.startsWith("xmlns:"))) {
                    continue;
                }
                final String effectiveLocal =
                        attrLocal != null && !attrLocal.isEmpty() ? attrLocal : attrQName;
                attrList.add(
                        new XmlAttribute(
                                attrUri, effectiveLocal, attrQName, attributes.getValue(i)));
            }
            stack.push(new ElementBuilder(tag, line, attrList));
        }

        @Override
        public void characters(final char[] ch, final int start, final int length)
                throws SAXException {
            for (int i = start; i < start + length; i++) {
                if (!Character.isWhitespace(ch[i])) {
                    throw new SAXParseException(
                            "Unexpected character data inside layout XML element.", locator);
                }
            }
        }

        @Override
        public void endElement(final String uri, final String localName, final String qName) {
            final ElementBuilder finished = stack.pop();
            final XmlElement element = finished.build();
            if (stack.isEmpty()) {
                root = element;
            } else {
                stack.peek().children.add(element);
            }
        }

        @Override
        public void error(final SAXParseException exception) throws SAXException {
            throw exception;
        }

        @Override
        public void fatalError(final SAXParseException exception) throws SAXException {
            throw exception;
        }
    }

    private static final class ElementBuilder {
        private final String tag;
        private final int lineNumber;
        private final List<XmlAttribute> attributes;
        private final List<XmlElement> children = new ArrayList<>();

        private ElementBuilder(
                final String tag, final int lineNumber, final List<XmlAttribute> attributes) {
            this.tag = tag;
            this.lineNumber = lineNumber;
            this.attributes = attributes;
        }

        private XmlElement build() {
            return new XmlElement(tag, lineNumber, attributes, children);
        }
    }
}
