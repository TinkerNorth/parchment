// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * Pure-JVM cross-document, manifest, and CI workflow sync law test.
 *
 * <p>Guards module documentation completeness, internal Markdown link integrity, architecture index
 * size, Leanback/orientation manifest hygiene across `:sample` and `:showcase`, and SHA-pinned
 * GitHub Actions across `.github/workflows/*.yml`.
 */
public final class DocAndCiSyncRulesTest {

    /** Keep the architecture entry point short enough to navigate by responsibility. */
    private static final int ARCHITECTURE_INDEX_MAX_LINES = 160;

    private static final List<String> REQUIRED_MODULE_READMES =
            Collections.unmodifiableList(
                    Arrays.asList(
                            "README.md",
                            "recyclerview/README.md",
                            "adpf/README.md",
                            "layout-compiler/README.md",
                            "compose/README.md",
                            "compose-native/README.md",
                            "coroutines/README.md",
                            "bom/README.md",
                            "lint/README.md"));

    private static final List<String> REQUIRED_COMPATIBILITY_COORDINATES =
            Collections.unmodifiableList(
                    Arrays.asList(
                            "parchment",
                            "parchment-recyclerview",
                            "parchment-adpf",
                            "parchment-layout-compiler",
                            "parchment-compose",
                            "parchment-compose-native",
                            "parchment-coroutines",
                            "parchment-bom"));

    private static final Pattern FENCED_CODE_BLOCK = Pattern.compile("```.*?```", Pattern.DOTALL);
    private static final Pattern MARKDOWN_LINK = Pattern.compile("\\[[^\\]]+\\]\\(([^)]+)\\)");
    private static final Pattern ACTION_USES =
            Pattern.compile("^\\s*-?\\s*uses:\\s*([^\\s#]+)", Pattern.MULTILINE);
    private static final Pattern SHA_PINNED_ACTION = Pattern.compile("^[^@]+@[0-9a-f]{40}$");

    @Test
    public void everyModuleReadmeAndCompatibilityMatrixCoordinateExists() throws IOException {
        final File repoRoot = BaselineProfileFreshnessTest.resolveRepoRoot();
        for (int index = 0; index < REQUIRED_MODULE_READMES.size(); index++) {
            final String path = REQUIRED_MODULE_READMES.get(index);
            final File readme = new File(repoRoot, path);
            assertTrue("Missing module README: " + path, readme.isFile());
            assertTrue("Empty module README: " + path, readme.length() > 0L);
        }

        final File matrixFile = new File(repoRoot, "docs/COMPATIBILITY_MATRIX.md");
        assertTrue("Missing docs/COMPATIBILITY_MATRIX.md", matrixFile.isFile());
        final String matrix = PackageBoundaryAndCorePurityRulesTest.readUtf8(matrixFile);
        for (int index = 0; index < REQUIRED_COMPATIBILITY_COORDINATES.size(); index++) {
            final String coordinate = REQUIRED_COMPATIBILITY_COORDINATES.get(index);
            assertTrue(
                    "docs/COMPATIBILITY_MATRIX.md must document " + coordinate,
                    matrix.contains(coordinate));
        }

        final File archDoc = new File(repoRoot, "docs/ARCHITECTURE.md");
        assertTrue("Missing docs/ARCHITECTURE.md", archDoc.isFile());
        final int archLines = Files.readAllLines(archDoc.toPath(), StandardCharsets.UTF_8).size();
        assertTrue(
                "docs/ARCHITECTURE.md grew past the index limit ("
                        + archLines
                        + " > "
                        + ARCHITECTURE_INDEX_MAX_LINES
                        + ")",
                archLines <= ARCHITECTURE_INDEX_MAX_LINES);
    }

    @Test
    public void rootAndDocsRelativeMarkdownLinksResolveToExistingFiles() throws IOException {
        final File repoRoot = BaselineProfileFreshnessTest.resolveRepoRoot();
        final List<File> markdownFiles = new ArrayList<File>();
        for (int index = 0; index < REQUIRED_MODULE_READMES.size(); index++) {
            markdownFiles.add(new File(repoRoot, REQUIRED_MODULE_READMES.get(index)));
        }
        markdownFiles.add(new File(repoRoot, "CONTRIBUTING.md"));
        markdownFiles.add(new File(repoRoot, "THIRD_PARTY.md"));
        final File docs = new File(repoRoot, "docs");
        collectMarkdown(docs, markdownFiles, false);
        collectMarkdown(new File(docs, "architecture"), markdownFiles, true);
        collectMarkdown(new File(docs, "guides"), markdownFiles, true);
        final File paging = new File(docs, "guides/paging3.md");
        assertTrue("Missing Paging 3 guide", paging.isFile() && paging.length() > 0L);

        final List<String> brokenLinks = new ArrayList<String>();
        for (int fileIndex = 0; fileIndex < markdownFiles.size(); fileIndex++) {
            final File mdFile = markdownFiles.get(fileIndex);
            final String relSource =
                    PackageBoundaryAndCorePurityRulesTest.relativize(repoRoot, mdFile);
            final String withoutCode =
                    FENCED_CODE_BLOCK
                            .matcher(PackageBoundaryAndCorePurityRulesTest.readUtf8(mdFile))
                            .replaceAll("");
            final Matcher links = MARKDOWN_LINK.matcher(withoutCode);
            while (links.find()) {
                final String href = links.group(1).trim();
                if (href.startsWith("http://")
                        || href.startsWith("https://")
                        || href.startsWith("mailto:")
                        || href.startsWith("#")) {
                    continue;
                }
                final int hashIndex = href.indexOf('#');
                final String withoutFragment = hashIndex >= 0 ? href.substring(0, hashIndex) : href;
                final int queryIndex = withoutFragment.indexOf('?');
                final String relTarget =
                        queryIndex >= 0
                                ? withoutFragment.substring(0, queryIndex)
                                : withoutFragment;
                if (relTarget.isEmpty()) {
                    continue;
                }
                final File resolved =
                        new File(mdFile.getParentFile(), relTarget).getCanonicalFile();
                if (!resolved.exists()) {
                    brokenLinks.add(relSource + " -> " + href);
                }
            }
        }
        assertTrue(
                "Broken relative Markdown links:\n" + String.join("\n", brokenLinks),
                brokenLinks.isEmpty());
    }

    private static void collectMarkdown(
            final File directory, final List<File> files, final boolean recursive) {
        final File[] entries = directory.listFiles();
        assertTrue("Expected documentation in " + directory, entries != null);
        Arrays.sort(entries);
        final int before = files.size();
        for (int index = 0; index < entries.length; index++) {
            final File entry = entries[index];
            if (entry.isFile() && entry.getName().endsWith(".md")) {
                files.add(entry);
            } else if (recursive && entry.isDirectory() && !Files.isSymbolicLink(entry.toPath())) {
                collectMarkdown(entry, files, true);
            }
        }
        assertTrue("No Markdown files in " + directory, files.size() > before);
    }

    @Test
    public void sampleAndShowcaseManifestsPreserveTvLeanbackAndZeroOrientationLocks()
            throws IOException {
        final File repoRoot = BaselineProfileFreshnessTest.resolveRepoRoot();
        final String[] manifests =
                new String[] {
                    "sample/src/main/AndroidManifest.xml",
                    "examples/compose/showcase/src/main/AndroidManifest.xml"
                };
        for (int index = 0; index < manifests.length; index++) {
            final String path = manifests[index];
            final File manifestFile = new File(repoRoot, path);
            assertTrue("Missing manifest " + path, manifestFile.isFile());
            final String xml = PackageBoundaryAndCorePurityRulesTest.readUtf8(manifestFile);
            assertTrue(
                    path + " must declare optional Leanback feature",
                    xml.contains("android.software.leanback"));
            assertTrue(
                    path + " must declare LEANBACK_LAUNCHER category",
                    xml.contains("android.intent.category.LEANBACK_LAUNCHER"));
            assertFalse(
                    path + " must not lock android:screenOrientation",
                    xml.contains("android:screenOrientation"));
        }
    }

    @Test
    public void githubWorkflowsPinExternalActionsToFullCommitShas() throws IOException {
        final File repoRoot = BaselineProfileFreshnessTest.resolveRepoRoot();
        final File workflowsDir = new File(repoRoot, ".github/workflows");
        final File[] workflows = workflowsDir.listFiles();
        assertTrue("Expected .github/workflows directory", workflows != null);
        Arrays.sort(workflows);

        final List<String> unpinned = new ArrayList<String>();
        for (int index = 0; index < workflows.length; index++) {
            final File workflow = workflows[index];
            if (!workflow.isFile() || !workflow.getName().endsWith(".yml")) {
                continue;
            }
            final String content = PackageBoundaryAndCorePurityRulesTest.readUtf8(workflow);
            final Matcher matcher = ACTION_USES.matcher(content);
            while (matcher.find()) {
                final String rawRef = matcher.group(1).replace("'", "").replace("\"", "");
                if (rawRef.startsWith("./")) {
                    continue;
                }
                if (!SHA_PINNED_ACTION.matcher(rawRef).matches()) {
                    unpinned.add(workflow.getName() + ": " + rawRef);
                }
            }
        }
        assertTrue(
                "Unpinned GitHub Action references:\n" + String.join("\n", unpinned),
                unpinned.isEmpty());
    }
}
