// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36})
public final class BaselineProfileRulesTest {

    @Test
    public void libraryBaselineProfileRulesReferenceLiveParchmentClasses() throws Exception {
        final File profile = resolveProfileFile("src/main/baseline-prof.txt");
        assertTrue("Expected library baseline-prof.txt at " + profile, profile.isFile());
        final List<String> lines = Files.readAllLines(profile.toPath(), StandardCharsets.UTF_8);
        int ruleCount = 0;
        final ClassLoader loader = AbstractAdapterView.class.getClassLoader();
        assertNotNull(loader);
        for (int index = 0; index < lines.size(); index++) {
            final String line = lines.get(index).trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            ruleCount++;
            final String classDescriptor = extractClassDescriptor(line);
            assertTrue(
                    "Profile rule must stay inside mobi.parchment: " + line,
                    classDescriptor.startsWith("Lmobi/parchment/"));
            assertTrue(
                    "Class descriptor must end with ';': " + line, classDescriptor.endsWith(";"));
            final String internal = classDescriptor.substring(1, classDescriptor.length() - 1);
            if (!internal.contains("*")) {
                final String binaryName = internal.replace('/', '.');
                final Class<?> loaded = Class.forName(binaryName, false, loader);
                assertNotNull("Expected runtime class for " + binaryName, loaded);
            }
        }
        assertTrue("Library baseline-prof.txt must declare hot-path rules", ruleCount >= 20);
    }

    @Test
    public void siblingModuleBaselineProfilesUseValidParchmentDescriptors() throws IOException {
        final String[] siblingPaths =
                new String[] {
                    "../recyclerview/src/main/baseline-prof.txt",
                    "../compose/src/main/baseline-prof.txt",
                    "../compose-native/src/main/baseline-prof.txt"
                };
        for (int fileIndex = 0; fileIndex < siblingPaths.length; fileIndex++) {
            final File profile = resolveProfileFile(siblingPaths[fileIndex]);
            assertTrue("Expected sibling profile at " + profile, profile.isFile());
            final List<String> lines = Files.readAllLines(profile.toPath(), StandardCharsets.UTF_8);
            int ruleCount = 0;
            for (int index = 0; index < lines.size(); index++) {
                final String line = lines.get(index).trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                ruleCount++;
                final String classDescriptor = extractClassDescriptor(line);
                assertTrue(
                        "Sibling rule must stay inside mobi.parchment: " + line,
                        classDescriptor.startsWith("Lmobi/parchment/"));
                assertTrue(
                        "Class descriptor must end with ';': " + line,
                        classDescriptor.endsWith(";"));
                assertFalse(
                        "Descriptor must use '/' not '.': " + line, classDescriptor.contains("."));
            }
            assertTrue("Sibling profile must not be empty: " + profile, ruleCount >= 10);
        }
    }

    private static File resolveProfileFile(final String relativeToLibrary) {
        final File direct = new File(relativeToLibrary);
        if (direct.isFile()) {
            return direct;
        }
        return new File("library", relativeToLibrary);
    }

    private static String extractClassDescriptor(final String rule) {
        final int arrowIndex = rule.indexOf("->");
        final String head = arrowIndex >= 0 ? rule.substring(0, arrowIndex) : rule;
        final int descriptorStart = head.indexOf('L');
        assertTrue("Rule missing 'L' class descriptor: " + rule, descriptorStart >= 0);
        final String flags = head.substring(0, descriptorStart);
        if (arrowIndex < 0) {
            assertTrue("Class rule must not carry flags: " + rule, flags.isEmpty());
        } else {
            assertFalse("Method rule must carry [HSP] flags: " + rule, flags.isEmpty());
            for (int index = 0; index < flags.length(); index++) {
                final char flag = flags.charAt(index);
                assertTrue(
                        "Invalid HRF flag '" + flag + "' in " + rule,
                        flag == 'H' || flag == 'S' || flag == 'P');
            }
        }
        return head.substring(descriptorStart);
    }
}
