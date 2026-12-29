// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

public final class CoastalTokenParityTest {
    private static final Path TOKENS = Path.of("src/coastalTokens/res/values/coastal_tokens.xml");
    private static final Path VALUES = Path.of("src/main/res/values");
    private static final Path SHOWCASE = Path.of("../examples/compose/showcase/src/main/java");
    private static final Pattern FALLBACK =
            Pattern.compile(
                    "const val"
                        + " (?:COASTAL_|(?=SCRIM_))([A-Z_]+)_HEX\\s*:\\s*Long\\s*=\\s*0x([0-9A-Fa-f]{8})");
    private static final Pattern PLATE =
            Pattern.compile("title\\s*=\\s*\"([^\"]+)\",\\s*caption\\s*=\\s*\"([^\"]+)\"");

    @Test
    public void sharedPaletteMatchesShowcaseFallbacksIncludingScrimsAndBadgeColors()
            throws Exception {
        final Map<String, String> colors = resources(TOKENS, "color");
        final Matcher fallback = FALLBACK.matcher(showcaseSources());
        final Map<String, String> palette = new HashMap<>();
        while (fallback.find()) {
            final String key = "coastal_" + fallback.group(1).toLowerCase(Locale.ROOT);
            palette.put(key, "#" + fallback.group(2).toUpperCase(Locale.ROOT));
        }
        assertThat(palette).hasSize(24);
        for (final Map.Entry<String, String> entry : palette.entrySet()) {
            final String name = entry.getKey();
            assertThat(colors).containsKey(name);
            final String color = colors.get(name);
            final String argb = color.length() == 7 ? "#FF" + color.substring(1) : color;
            assertThat(argb).as(name).isEqualTo(entry.getValue());
        }
        assertThat(colors).containsEntry("coastal_on_accent", "@color/coastal_canvas");
        final Map<String, String> badges =
                resources(VALUES.resolve("spatial_gallery.xml"), "color");
        for (final String key : List.of("nope", "like", "super")) {
            assertThat(badges)
                    .containsEntry(
                            "spatial_badge_" + key + "_ink", "@color/coastal_" + key + "_ink");
        }
    }

    @Test
    public void televisionOverscanAndFocusUseSharedDimensions() throws Exception {
        final Map<String, String> dimensions = resources(TOKENS, "dimen");
        assertThat(dimensions)
                .containsEntry("coastal_tv_overscan_h", "48dp")
                .containsEntry("coastal_tv_overscan_v", "27dp")
                .containsEntry("coastal_tv_focus_stroke", "3dp");
        final Path television = Path.of("src/main/res/values-television/dimens.xml");
        assertThat(resources(television, "dimen"))
                .containsEntry("tv_overscan_horizontal", "@dimen/coastal_tv_overscan_h")
                .containsEntry("tv_overscan_vertical", "@dimen/coastal_tv_overscan_v");
        assertThat(Files.readString(Path.of("src/main/res/drawable/view_selector.xml")))
                .contains("@dimen/coastal_tv_focus_stroke");
    }

    @Test
    public void showcasePlateMetadataMatchesAllSixSampleScenesInOrder() throws Exception {
        final Element atlas = read(VALUES.resolve("atlas.xml"));
        final List<String> titles = array(atlas, "atlas_places");
        final List<String> captions = array(atlas, "atlas_notes");
        final Map<String, String> demo = resources(VALUES.resolve("demo.xml"), "string");
        titles.add(demo.get("demo_pool"));
        captions.add(demo.get("demo_pool_note"));
        final Matcher plate = PLATE.matcher(showcaseSources());
        final List<String> showcaseTitles = new ArrayList<>();
        final List<String> showcaseCaptions = new ArrayList<>();
        while (plate.find()) {
            showcaseTitles.add(plate.group(1));
            showcaseCaptions.add(plate.group(2));
        }
        assertThat(showcaseTitles).hasSize(6).containsExactlyElementsOf(titles);
        assertThat(showcaseCaptions).containsExactlyElementsOf(captions);
    }

    private static String showcaseSources() throws IOException {
        final StringBuilder source = new StringBuilder();
        try (final var files = Files.walk(SHOWCASE)) {
            for (final Path file : files.toList()) {
                if (file.toString().endsWith(".kt")) {
                    source.append(Files.readString(file)).append('\n');
                }
            }
        }
        return source.toString();
    }

    private static Map<String, String> resources(final Path file, final String kind)
            throws Exception {
        final NodeList entries = read(file).getElementsByTagName(kind);
        final Map<String, String> resources = new HashMap<>();
        for (int index = 0; index < entries.getLength(); index++) {
            final Element element = (Element) entries.item(index);
            resources.put(element.getAttribute("name"), element.getTextContent());
        }
        return resources;
    }

    private static List<String> array(final Element xml, final String name) {
        final NodeList arrays = xml.getElementsByTagName("string-array");
        for (int index = 0; index < arrays.getLength(); index++) {
            final Element array = (Element) arrays.item(index);
            if (name.equals(array.getAttribute("name"))) {
                return values(array.getElementsByTagName("item"));
            }
        }
        throw new AssertionError(name);
    }

    private static List<String> values(final NodeList items) {
        final List<String> values = new ArrayList<>();
        for (int index = 0; index < items.getLength(); index++) {
            values.add(items.item(index).getTextContent());
        }
        return values;
    }

    private static Element read(final Path file) throws Exception {
        final DocumentBuilderFactory xml = DocumentBuilderFactory.newInstance();
        xml.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return xml.newDocumentBuilder().parse(file.toFile()).getDocumentElement();
    }
}
