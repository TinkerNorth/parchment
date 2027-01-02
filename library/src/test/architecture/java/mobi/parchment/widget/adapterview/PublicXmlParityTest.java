// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Pure-JVM guard ensuring every {@code parchment_*} XML attribute in {@code attrs.xml} and every
 * intentionally public accessibility resource is declared in {@code public.xml}, while keeping
 * internal view-tag IDs such as {@code parchment_blur_effect} private.
 */
public final class PublicXmlParityTest {

    private static final Set<String> PRIVATE_INTERNAL_IDS =
            Collections.singleton("parchment_blur_effect");

    @Test
    public void everyParchmentAttrInAttrsXmlIsDeclaredPublic() throws Exception {
        final File valuesDir = resolveValuesDir();
        final File attrsFile = new File(valuesDir, "attrs.xml");
        final File publicFile = new File(valuesDir, "public.xml");
        assertTrue("Expected attrs.xml at " + attrsFile, attrsFile.isFile());
        assertTrue("Expected public.xml at " + publicFile, publicFile.isFile());

        final Set<String> declaredAttrs = parseDeclaredParchmentAttrs(attrsFile);
        final Set<String> publicAttrs = parsePublicNamesOfType(publicFile, "attr");

        assertTrue("Expected at least 32 parchment_* attributes", declaredAttrs.size() >= 32);
        assertEquals(
                "public.xml attr entries must exactly match attrs.xml parchment_* declarations",
                declaredAttrs,
                publicAttrs);
    }

    @Test
    public void publicStringsAndActionIdsStaySyncedWhileInternalTagIdsRemainPrivate()
            throws Exception {
        final File valuesDir = resolveValuesDir();
        final File publicFile = new File(valuesDir, "public.xml");
        assertTrue("Expected public.xml at " + publicFile, publicFile.isFile());

        final Set<String> declaredStrings = new TreeSet<String>();
        final Set<String> declaredIds = new TreeSet<String>();
        final File[] xmlFiles = valuesDir.listFiles();
        assertTrue("Expected XML resources under " + valuesDir, xmlFiles != null);
        for (int index = 0; index < xmlFiles.length; index++) {
            final File file = xmlFiles[index];
            final String name = file.getName();
            if (!name.endsWith(".xml") || "public.xml".equals(name) || "attrs.xml".equals(name)) {
                continue;
            }
            collectStringsAndIds(file, declaredStrings, declaredIds);
        }

        final Set<String> publicStrings = parsePublicNamesOfType(publicFile, "string");
        final Set<String> publicIds = parsePublicNamesOfType(publicFile, "id");

        assertFalse("Expected public strings", declaredStrings.isEmpty());
        assertEquals(
                "Every library string must be declared public for consumer localization",
                declaredStrings,
                publicStrings);

        final Set<String> expectedPublicIds = new TreeSet<String>(declaredIds);
        expectedPublicIds.removeAll(PRIVATE_INTERNAL_IDS);
        assertFalse("Expected public action IDs", expectedPublicIds.isEmpty());
        assertEquals(
                "Public IDs must match declared action IDs minus private internal tag IDs",
                expectedPublicIds,
                publicIds);
        for (final String privateId : PRIVATE_INTERNAL_IDS) {
            assertTrue(
                    "Expected private internal ID to exist: " + privateId,
                    declaredIds.contains(privateId));
            assertFalse(
                    "Internal tag ID must remain private in public.xml: " + privateId,
                    publicIds.contains(privateId));
        }
    }

    private static File resolveValuesDir() {
        final File direct = new File("src/main/res/values");
        if (direct.isDirectory()) {
            return direct;
        }
        return new File("library/src/main/res/values");
    }

    private static Document parseXml(final File file) throws Exception {
        final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        final DocumentBuilder builder = factory.newDocumentBuilder();
        return builder.parse(file);
    }

    private static Set<String> parseDeclaredParchmentAttrs(final File attrsFile) throws Exception {
        final Document doc = parseXml(attrsFile);
        final NodeList nodes = doc.getElementsByTagName("attr");
        final Set<String> names = new TreeSet<String>();
        for (int index = 0; index < nodes.getLength(); index++) {
            final Element element = (Element) nodes.item(index);
            final String name = element.getAttribute("name");
            if (name != null && name.startsWith("parchment_")) {
                names.add(name);
            }
        }
        return names;
    }

    private static Set<String> parsePublicNamesOfType(
            final File publicFile, final String targetType) throws Exception {
        final Document doc = parseXml(publicFile);
        final NodeList nodes = doc.getElementsByTagName("public");
        final Set<String> names = new TreeSet<String>();
        for (int index = 0; index < nodes.getLength(); index++) {
            final Element element = (Element) nodes.item(index);
            final String type = element.getAttribute("type");
            final String name = element.getAttribute("name");
            if (targetType.equals(type)) {
                assertTrue(
                        "Duplicate <public type=\"" + targetType + "\" name=\"" + name + "\"/>",
                        names.add(name));
            }
        }
        return names;
    }

    private static void collectStringsAndIds(
            final File file, final Set<String> stringsOut, final Set<String> idsOut)
            throws Exception {
        final Document doc = parseXml(file);
        final NodeList strings = doc.getElementsByTagName("string");
        for (int index = 0; index < strings.getLength(); index++) {
            final Element element = (Element) strings.item(index);
            final String name = element.getAttribute("name");
            if (name != null && !name.isEmpty()) {
                stringsOut.add(name);
            }
        }
        final NodeList items = doc.getElementsByTagName("item");
        for (int index = 0; index < items.getLength(); index++) {
            final Element element = (Element) items.item(index);
            if ("id".equals(element.getAttribute("type"))) {
                final String name = element.getAttribute("name");
                if (name != null && !name.isEmpty()) {
                    idsOut.add(name);
                }
            }
        }
    }
}
