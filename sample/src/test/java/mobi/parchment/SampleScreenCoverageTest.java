// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

public final class SampleScreenCoverageTest {
    private static final Path RES = Path.of("src/main/res");
    private static final Path JAVA = Path.of("src/main/java");

    @Test
    public void everyManifestEntryHasAScaffoldActivityAndEveryRootClassIsAnEntry()
            throws Exception {
        final NodeList entries =
                xml(Path.of("src/main/AndroidManifest.xml")).getElementsByTagName("activity");
        final List<Path> screens = new ArrayList<>();
        for (int index = 0; index < entries.getLength(); index++) {
            final Element activity = (Element) entries.item(index);
            final String name = activity.getAttribute("android:name");
            final Path screen = JAVA.resolve(name.replace('.', '/') + ".java");
            assertThat(Files.readString(screen))
                    .as(name)
                    .containsPattern("extends\\s+BaseSampleActivity\\b");
            screens.add(screen);
        }
        assertThat(screens).hasSize(18).doesNotHaveDuplicates();
        try (final var files = Files.newDirectoryStream(JAVA.resolve("mobi/parchment"), "*.java")) {
            assertThat(files).containsExactlyInAnyOrderElementsOf(screens);
        }
    }

    @Test
    public void scaffoldOwnsInsetsAndTheSharedHintBarInEveryConfiguration() throws Exception {
        final Element scaffold = xml(RES.resolve("layout/sample_screen_scaffold.xml"));
        final NodeList stubs = scaffold.getElementsByTagName("ViewStub");
        assertThat(stubs.getLength()).isOne();
        final Element bar = (Element) stubs.item(0);
        assertThat(bar.getAttribute("android:layout")).isEqualTo("@layout/tv_controller_hint_bar");
        final List<Path> collisions = new ArrayList<>();
        try (final var layouts = Files.newDirectoryStream(RES, "layout*")) {
            for (final Path dir : layouts) {
                try (final var files = Files.newDirectoryStream(dir, "*.xml")) {
                    for (final Path file : files) {
                        if (hasInsets(xml(file))) {
                            collisions.add(file);
                        }
                    }
                }
            }
        }
        assertThat(collisions).isEmpty();
    }

    @Test
    public void usbArtworkAddsNetworkConfigurationWithoutReplacingTheCaptureManifest()
            throws Exception {
        final String build = Files.readString(Path.of("build.gradle.kts"));
        assertThat(build)
                .contains(
                        "variant.sources.manifests.addStaticManifestFile(\"src/usbArtwork/AndroidManifest.xml\")")
                .doesNotContain("manifest.srcFile(");
        final Element overlay = xml(Path.of("src/usbArtwork/AndroidManifest.xml"));
        assertThat(overlay.getElementsByTagName("activity").getLength()).isZero();
        final Element application = (Element) overlay.getElementsByTagName("application").item(0);
        assertThat(application.getAttribute("android:networkSecurityConfig"))
                .isEqualTo("@xml/usb_artwork_network");
    }

    @Test
    public void leanbackLaunchersHaveAnXhdpiBannerBelowApi24() throws Exception {
        final Path png = RES.resolve("drawable-xhdpi/tv_banner.png");
        assertThat(RES.resolve("drawable/tv_banner.xml")).doesNotExist();
        final Element vector = xml(RES.resolve("drawable-anydpi-v24/tv_banner.xml"));
        assertThat(vector.getAttribute("android:width")).isEqualTo("160dp");
        assertThat(vector.getAttribute("android:height")).isEqualTo("90dp");
        assertThat(png).isRegularFile();
    }

    private static boolean hasInsets(final Element root) {
        if ("true".equals(root.getAttribute("android:fitsSystemWindows"))) return true;
        final NodeList children = root.getElementsByTagName("*");
        for (int index = 0; index < children.getLength(); index++) {
            final Element child = (Element) children.item(index);
            if ("true".equals(child.getAttribute("android:fitsSystemWindows"))) return true;
        }
        return false;
    }

    private static Element xml(final Path path) throws Exception {
        final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder().parse(path.toFile()).getDocumentElement();
    }
}
