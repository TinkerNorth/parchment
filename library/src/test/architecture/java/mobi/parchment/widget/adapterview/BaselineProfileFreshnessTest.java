// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * Pure-JVM verification of all 9 baseline and startup profiles across {@code :library}, {@code
 * :recyclerview}, {@code :compose}, {@code :compose-native}, {@code :coroutines}, {@code :sample},
 * and {@code :showcase}.
 *
 * <p>Validates HRF syntax, concrete class descriptor resolution against repository sources (and
 * compiled {@code :library} bytecode via {@link Class#forName}), concrete {@code :library} method
 * signatures, and ensures no stale profile rules or untracked {@code *-prof.txt} files slip in.
 */
public final class BaselineProfileFreshnessTest {

    private static final String LIBRARY_PROFILE = "library/src/main/baseline-prof.txt";
    private static final int MAX_WILDCARD_CLASS_MEMBERS = 30;
    private static final int MAX_LIBRARY_MATCHED_METHODS = 1_000;

    private static final Set<String> FORBIDDEN_COLD_CONTROLLER_CLASSES =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "mobi/parchment/widget/adapterview/ActivePlaybackFocusController",
                                    "mobi/parchment/widget/adapterview/ActivePlaybackFocusController$Watch",
                                    "mobi/parchment/widget/adapterview/Api34HardwareParallaxBackend",
                                    "mobi/parchment/widget/adapterview/BlurEffects",
                                    "mobi/parchment/widget/adapterview/CardDeckTouchController",
                                    "mobi/parchment/widget/adapterview/CarouselAutoPlayController",
                                    "mobi/parchment/widget/adapterview/CollapsingChromeTracker",
                                    "mobi/parchment/widget/adapterview/CollectionScrollCapture",
                                    "mobi/parchment/widget/adapterview/DragRangeSelectController",
                                    "mobi/parchment/widget/adapterview/GridPinchZoomController",
                                    "mobi/parchment/widget/adapterview/HardwareParallaxPlane",
                                    "mobi/parchment/widget/adapterview/backdrop/DepthBackdropRenderer",
                                    "mobi/parchment/widget/foldable/FoldHingeBounds",
                                    "mobi/parchment/widget/haptics/HapticDetentController")));

    private static final Set<String> REQUIRED_EXTRACTED_HOT_DELEGATES =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "mobi/parchment/widget/adapterview/CollectionFramePipeline",
                                    "mobi/parchment/widget/adapterview/CollectionMotionAndDrawHost",
                                    "mobi/parchment/widget/adapterview/CollectionTouchCoordinator",
                                    "mobi/parchment/widget/adapterview/CollectionViewportTelemetry",
                                    "mobi/parchment/widget/adapterview/WindowLayoutDriver",
                                    "mobi/parchment/widget/adapterview/WindowCellFiller",
                                    "mobi/parchment/widget/adapterview/ThermalGovernor$ThermalSignalHub",
                                    "mobi/parchment/widget/adapterview/FrameRateController$DisplayCapabilityCache")));

    private static final List<String> ALL_PROFILES =
            Collections.unmodifiableList(
                    Arrays.asList(
                            LIBRARY_PROFILE,
                            "recyclerview/src/main/baseline-prof.txt",
                            "compose/src/main/baseline-prof.txt",
                            "compose-native/src/main/baseline-prof.txt",
                            "coroutines/src/main/baseline-prof.txt",
                            "sample/src/main/baselineProfiles/baseline-prof.txt",
                            "sample/src/main/baselineProfiles/startup-prof.txt",
                            "examples/compose/showcase/src/main/baselineProfiles/baseline-prof.txt",
                            "examples/compose/showcase/src/main/baselineProfiles/startup-prof.txt"));

    private static final List<String> SOURCE_ROOTS =
            Collections.unmodifiableList(
                    Arrays.asList(
                            "library/src/main/java",
                            "recyclerview/src/main/java",
                            "adpf/src/main/java",
                            "compose/src/main/java",
                            "compose-native/src/main/java",
                            "coroutines/src/main/java",
                            "sample/src/main/java",
                            "examples/compose/showcase/src/main/java"));

    private static final Pattern PACKAGE_PATTERN =
            Pattern.compile("^\\s*package\\s+([\\w.]+)", Pattern.MULTILINE);
    private static final Pattern JVM_NAME_PATTERN =
            Pattern.compile("@file:JvmName\\(\\s*\"([^\"]+)\"\\s*\\)");
    private static final Pattern TYPE_DECL_PATTERN =
            Pattern.compile(
                    "\\b(?:enum\\s+class|annotation\\s+class|data\\s+class|value\\s+class|"
                            + "sealed\\s+class|sealed\\s+interface|fun\\s+interface|"
                            + "class|interface|enum|object)\\s+([A-Za-z_]\\w*)");
    private static final Pattern GENERATED_FACTORY_PATTERN =
            Pattern.compile("layout\\(\\s*\"[^\"]+\"\\s*,\\s*\"([A-Za-z_]\\w*)\"\\s*\\)");

    @Test
    public void repositoryDeclaresExactNineBaselineProfiles() throws IOException {
        final File repoRoot = resolveRepoRoot();
        final Set<String> discovered = new TreeSet<String>();
        collectProfileFiles(repoRoot, repoRoot, discovered);
        final Set<String> expected = new TreeSet<String>(ALL_PROFILES);
        assertEquals(
                "Update BaselineProfileFreshnessTest.ALL_PROFILES whenever adding or removing a"
                        + " *-prof.txt profile",
                expected,
                discovered);
    }

    @Test
    public void libraryBaselineProfileClassesAndConcreteMethodsMatchCompiledBytecode()
            throws Exception {
        final File repoRoot = resolveRepoRoot();
        final File profile = new File(repoRoot, LIBRARY_PROFILE);
        assertTrue("Expected library baseline-prof.txt at " + profile, profile.isFile());

        final ClassLoader loader = AbstractAdapterView.class.getClassLoader();
        assertNotNull(loader);

        final List<String> lines = Files.readAllLines(profile.toPath(), StandardCharsets.UTF_8);
        final Set<String> seenRules = new HashSet<String>();
        int ruleCount = 0;
        int concreteMethodCount = 0;

        for (int index = 0; index < lines.size(); index++) {
            final String line = lines.get(index).trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            ruleCount++;
            assertTrue("Duplicate baseline profile rule: " + line, seenRules.add(line));

            final String classDescriptor = extractAndValidateClassDescriptor(line);
            final String internalName = classDescriptor.substring(1, classDescriptor.length() - 1);
            assertFalse(
                    "Wildcard class descriptor not allowed: " + line, internalName.contains("*"));

            final String binaryName = internalName.replace('/', '.');
            final Class<?> loaded = Class.forName(binaryName, false, loader);
            assertNotNull("Expected runtime class for " + binaryName, loaded);

            final int arrowIndex = line.indexOf("->");
            if (arrowIndex >= 0) {
                final String memberSpec = line.substring(arrowIndex + 2);
                validateMethodRuleSyntax(line, memberSpec);
                if (!memberSpec.contains("*")) {
                    concreteMethodCount++;
                    assertTrue(
                            "Stale concrete method in library baseline-prof.txt: " + line,
                            hasMatchingCompiledMember(loaded, memberSpec));
                }
            }
        }
        assertTrue("Library baseline-prof.txt must declare hot-path rules", ruleCount >= 20);
        assertTrue(
                "Expected concrete hot-path method rules in library baseline-prof.txt",
                concreteMethodCount >= 10);
    }

    @Test
    public void libraryBaselineProfileExcludesTestHooksColdControllersAndHostWildcards()
            throws Exception {
        final File repoRoot = resolveRepoRoot();
        final File profile = new File(repoRoot, LIBRARY_PROFILE);
        assertTrue("Expected library baseline-prof.txt at " + profile, profile.isFile());

        final ClassLoader loader = AbstractAdapterView.class.getClassLoader();
        assertNotNull(loader);

        final List<String> lines = Files.readAllLines(profile.toPath(), StandardCharsets.UTF_8);
        final Set<String> matchedMethods = new HashSet<String>();
        final List<String> matchedTestHooks = new ArrayList<String>();
        final List<String> coldControllers = new ArrayList<String>();
        final List<String> oversizedWildcards = new ArrayList<String>();
        final Set<String> coveredMethodClasses = new HashSet<String>();

        for (int index = 0; index < lines.size(); index++) {
            final String line = lines.get(index).trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            final String classDescriptor = extractAndValidateClassDescriptor(line);
            final String internalName = classDescriptor.substring(1, classDescriptor.length() - 1);
            if (FORBIDDEN_COLD_CONTROLLER_CLASSES.contains(internalName)) {
                coldControllers.add(line);
            }

            final int arrowIndex = line.indexOf("->");
            if (arrowIndex < 0) {
                continue;
            }

            final Class<?> loaded = Class.forName(internalName.replace('/', '.'), false, loader);
            final String memberSpec = line.substring(arrowIndex + 2);
            final int declaredMemberCount =
                    loaded.getDeclaredConstructors().length + loaded.getDeclaredMethods().length;
            if (memberSpec.contains("*") && declaredMemberCount > MAX_WILDCARD_CLASS_MEMBERS) {
                oversizedWildcards.add(line + " (" + declaredMemberCount + " declared members)");
            }

            final List<String> expanded = collectMatchingDeclaredMembers(loaded, memberSpec);
            assertFalse(
                    "Method rule in library baseline-prof.txt matched zero compiled members: "
                            + line,
                    expanded.isEmpty());
            coveredMethodClasses.add(internalName);
            for (int matchIndex = 0; matchIndex < expanded.size(); matchIndex++) {
                final String member = expanded.get(matchIndex);
                matchedMethods.add(internalName + "->" + member);
                final int paren = member.indexOf('(');
                final String methodName = paren >= 0 ? member.substring(0, paren) : member;
                if (isTestOnlyMethodName(methodName)) {
                    matchedTestHooks.add(internalName + "->" + member + " (from " + line + ")");
                }
            }
        }

        assertTrue(
                "library baseline-prof.txt must match 0 *ForTest/*ForTesting methods, found:\n"
                        + String.join("\n", matchedTestHooks),
                matchedTestHooks.isEmpty());
        assertTrue(
                "library baseline-prof.txt must exclude cold/optional controllers, found:\n"
                        + String.join("\n", coldControllers),
                coldControllers.isEmpty());
        assertTrue(
                "library baseline-prof.txt must not use wildcard method rules on classes with > "
                        + MAX_WILDCARD_CLASS_MEMBERS
                        + " members:\n"
                        + String.join("\n", oversizedWildcards),
                oversizedWildcards.isEmpty());

        final List<String> missingDelegates = new ArrayList<String>();
        for (final String delegate : REQUIRED_EXTRACTED_HOT_DELEGATES) {
            if (!coveredMethodClasses.contains(delegate)) {
                missingDelegates.add(delegate);
            }
        }
        assertTrue(
                "library baseline-prof.txt is missing extracted hot delegates:\n"
                        + String.join("\n", missingDelegates),
                missingDelegates.isEmpty());
        assertTrue(
                "library baseline-prof.txt expanded to "
                        + matchedMethods.size()
                        + " methods (max "
                        + MAX_LIBRARY_MATCHED_METHODS
                        + ")",
                matchedMethods.size() <= MAX_LIBRARY_MATCHED_METHODS);
    }

    @Test
    public void allNineBaselineProfilesResolveEveryClassDescriptorToLiveSources()
            throws IOException {
        final File repoRoot = resolveRepoRoot();
        final Set<String> declaredTypes = new HashSet<String>();
        final Set<String> declaredKotlinFacades = new HashSet<String>();
        indexAllSourceTypes(repoRoot, declaredTypes, declaredKotlinFacades);

        final List<String> unresolved = new ArrayList<String>();
        for (int profileIndex = 0; profileIndex < ALL_PROFILES.size(); profileIndex++) {
            final String relativePath = ALL_PROFILES.get(profileIndex);
            final File profile = new File(repoRoot, relativePath);
            assertTrue("Expected profile at " + profile, profile.isFile());

            final List<String> lines = Files.readAllLines(profile.toPath(), StandardCharsets.UTF_8);
            final Set<String> seenRules = new HashSet<String>();
            int ruleCount = 0;

            for (int lineIndex = 0; lineIndex < lines.size(); lineIndex++) {
                final String line = lines.get(lineIndex).trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                ruleCount++;
                assertTrue("Duplicate rule in " + relativePath + ": " + line, seenRules.add(line));

                final String classDescriptor = extractAndValidateClassDescriptor(line);
                final int arrowIndex = line.indexOf("->");
                if (arrowIndex >= 0) {
                    validateMethodRuleSyntax(line, line.substring(arrowIndex + 2));
                }

                final String internalName =
                        classDescriptor.substring(1, classDescriptor.length() - 1);
                assertFalse(
                        "Wildcard class descriptor not allowed in " + relativePath + ": " + line,
                        internalName.contains("*"));

                if (!resolvesInSources(internalName, declaredTypes, declaredKotlinFacades)) {
                    unresolved.add(relativePath + " -> " + internalName);
                }
            }
            assertTrue("Profile must not be empty: " + relativePath, ruleCount >= 10);
        }
        assertTrue(
                "Stale baseline profile class descriptors found:\n" + String.join("\n", unresolved),
                unresolved.isEmpty());
    }

    static File resolveRepoRoot() {
        File cursor = new File(".").getAbsoluteFile();
        while (cursor != null) {
            if (new File(cursor, "settings.gradle.kts").isFile()
                    && new File(cursor, "library").isDirectory()) {
                return cursor;
            }
            cursor = cursor.getParentFile();
        }
        throw new AssertionError("Could not locate repository root from working directory");
    }

    private static void collectProfileFiles(
            final File root, final File current, final Set<String> results) {
        final File[] entries = current.listFiles();
        if (entries == null) {
            return;
        }
        for (int index = 0; index < entries.length; index++) {
            final File entry = entries[index];
            final String name = entry.getName();
            if (entry.isDirectory()) {
                if ((root.equals(current) && "planning".equals(name))
                        || "build".equals(name)
                        || ".git".equals(name)
                        || ".gradle".equals(name)
                        || "node_modules".equals(name)
                        || "work".equals(name)) {
                    continue;
                }
                collectProfileFiles(root, entry, results);
            } else if (name.endsWith("-prof.txt")) {
                final Path relative = root.toPath().relativize(entry.toPath());
                results.add(relative.toString().replace(File.separatorChar, '/'));
            }
        }
    }

    private static void indexAllSourceTypes(
            final File repoRoot,
            final Set<String> declaredTypes,
            final Set<String> declaredKotlinFacades)
            throws IOException {
        for (int index = 0; index < SOURCE_ROOTS.size(); index++) {
            final File root = new File(repoRoot, SOURCE_ROOTS.get(index));
            if (root.isDirectory()) {
                indexSourceDirectory(root, declaredTypes, declaredKotlinFacades);
            }
        }
        final File sampleGradle = new File(repoRoot, "sample/build.gradle.kts");
        if (sampleGradle.isFile()) {
            final String content =
                    new String(Files.readAllBytes(sampleGradle.toPath()), StandardCharsets.UTF_8);
            final Matcher matcher = GENERATED_FACTORY_PATTERN.matcher(content);
            while (matcher.find()) {
                declaredTypes.add("mobi/parchment/generated/" + matcher.group(1));
            }
        }
    }

    private static void indexSourceDirectory(
            final File dir,
            final Set<String> declaredTypes,
            final Set<String> declaredKotlinFacades)
            throws IOException {
        final File[] entries = dir.listFiles();
        if (entries == null) {
            return;
        }
        for (int index = 0; index < entries.length; index++) {
            final File entry = entries[index];
            if (entry.isDirectory()) {
                indexSourceDirectory(entry, declaredTypes, declaredKotlinFacades);
                continue;
            }
            final String fileName = entry.getName();
            final boolean isJava = fileName.endsWith(".java");
            final boolean isKotlin = fileName.endsWith(".kt");
            if (!isJava && !isKotlin) {
                continue;
            }
            final String raw =
                    new String(Files.readAllBytes(entry.toPath()), StandardCharsets.UTF_8);
            final String stripped = stripCommentsAndStrings(raw);
            final Matcher pkgMatcher = PACKAGE_PATTERN.matcher(stripped);
            if (!pkgMatcher.find()) {
                continue;
            }
            final String pkgPath = pkgMatcher.group(1).replace('.', '/');
            if (isKotlin) {
                final Matcher jvmNameMatcher = JVM_NAME_PATTERN.matcher(raw);
                final String facadeName;
                if (jvmNameMatcher.find()) {
                    facadeName = jvmNameMatcher.group(1);
                } else {
                    facadeName = fileName.substring(0, fileName.length() - 3) + "Kt";
                }
                declaredKotlinFacades.add(pkgPath + "/" + facadeName);
            }
            final Matcher typeMatcher = TYPE_DECL_PATTERN.matcher(stripped);
            while (typeMatcher.find()) {
                declaredTypes.add(pkgPath + "/" + typeMatcher.group(1));
            }
        }
    }

    private static boolean resolvesInSources(
            final String internalName,
            final Set<String> declaredTypes,
            final Set<String> declaredKotlinFacades) {
        if (declaredKotlinFacades.contains(internalName)) {
            return true;
        }
        final int lastSlash = internalName.lastIndexOf('/');
        if (lastSlash < 0) {
            return false;
        }
        final String pkgPath = internalName.substring(0, lastSlash);
        final String simple = internalName.substring(lastSlash + 1);
        final String[] parts = simple.split("\\$");
        for (int index = 0; index < parts.length; index++) {
            final String part = parts[index];
            if ("Companion".equals(part) || isAllDigits(part)) {
                continue;
            }
            if (!declaredTypes.contains(pkgPath + "/" + part)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isAllDigits(final String value) {
        if (value.isEmpty()) {
            return false;
        }
        for (int index = 0; index < value.length(); index++) {
            final char ch = value.charAt(index);
            if (ch < '0' || ch > '9') {
                return false;
            }
        }
        return true;
    }

    private static String extractAndValidateClassDescriptor(final String rule) {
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
        final String descriptor = head.substring(descriptorStart);
        assertTrue(
                "Profile rule must stay inside mobi.parchment: " + rule,
                descriptor.startsWith("Lmobi/parchment/"));
        assertTrue("Class descriptor must end with ';': " + rule, descriptor.endsWith(";"));
        assertFalse("Descriptor must use '/' not '.': " + rule, descriptor.contains("."));
        return descriptor;
    }

    private static void validateMethodRuleSyntax(final String rule, final String memberSpec) {
        final int openParen = memberSpec.indexOf('(');
        final int closeParen = memberSpec.lastIndexOf(')');
        assertTrue(
                "Invalid method signature in rule: " + rule,
                openParen > 0 && closeParen > openParen && closeParen < memberSpec.length() - 1);
    }

    private static boolean hasMatchingCompiledMember(
            final Class<?> target, final String memberSpec) {
        final int openParen = memberSpec.indexOf('(');
        final String name = memberSpec.substring(0, openParen);
        final String descriptor = memberSpec.substring(openParen);

        if ("<init>".equals(name)) {
            final Constructor<?>[] constructors = target.getDeclaredConstructors();
            for (int index = 0; index < constructors.length; index++) {
                final String candidate =
                        jvmMethodDescriptor(constructors[index].getParameterTypes(), Void.TYPE);
                if (descriptor.equals(candidate)) {
                    return true;
                }
            }
            return false;
        }

        Class<?> cursor = target;
        while (cursor != null) {
            final Method[] methods = cursor.getDeclaredMethods();
            for (int index = 0; index < methods.length; index++) {
                final Method method = methods[index];
                if (name.equals(method.getName())) {
                    final String candidate =
                            jvmMethodDescriptor(method.getParameterTypes(), method.getReturnType());
                    if (descriptor.equals(candidate)) {
                        return true;
                    }
                }
            }
            cursor = cursor.getSuperclass();
        }
        return false;
    }

    private static boolean isTestOnlyMethodName(final String methodName) {
        return methodName.contains("ForTest");
    }

    private static List<String> collectMatchingDeclaredMembers(
            final Class<?> target, final String memberSpec) {
        final int openParen = memberSpec.indexOf('(');
        final int closeParen = memberSpec.lastIndexOf(')');
        final String namePattern = memberSpec.substring(0, openParen);
        final String paramsPattern = memberSpec.substring(openParen + 1, closeParen);
        final String returnPattern = memberSpec.substring(closeParen + 1);
        final Pattern nameRegex = wildcardToRegex(namePattern);
        final Pattern descriptorRegex =
                Pattern.compile(
                        "^\\("
                                + hrfDescriptorSegmentToRegex(paramsPattern)
                                + "\\)"
                                + hrfDescriptorSegmentToRegex(returnPattern)
                                + "$");

        final List<String> matched = new ArrayList<String>();
        final Constructor<?>[] constructors = target.getDeclaredConstructors();
        for (int index = 0; index < constructors.length; index++) {
            final String descriptor =
                    jvmMethodDescriptor(constructors[index].getParameterTypes(), Void.TYPE);
            if (nameRegex.matcher("<init>").matches()
                    && descriptorRegex.matcher(descriptor).matches()) {
                matched.add("<init>" + descriptor);
            }
        }
        final Method[] methods = target.getDeclaredMethods();
        for (int index = 0; index < methods.length; index++) {
            final Method method = methods[index];
            final String descriptor =
                    jvmMethodDescriptor(method.getParameterTypes(), method.getReturnType());
            if (nameRegex.matcher(method.getName()).matches()
                    && descriptorRegex.matcher(descriptor).matches()) {
                matched.add(method.getName() + descriptor);
            }
        }
        return matched;
    }

    private static Pattern wildcardToRegex(final String pattern) {
        final StringBuilder sb = new StringBuilder("^");
        for (int index = 0; index < pattern.length(); index++) {
            if (pattern.startsWith("**", index)) {
                sb.append(".*");
                index++;
            } else if (pattern.charAt(index) == '*') {
                sb.append(".*");
            } else {
                sb.append(Pattern.quote(String.valueOf(pattern.charAt(index))));
            }
        }
        sb.append('$');
        return Pattern.compile(sb.toString());
    }

    private static String hrfDescriptorSegmentToRegex(final String segment) {
        final StringBuilder sb = new StringBuilder();
        for (int index = 0; index < segment.length(); index++) {
            if (segment.startsWith("**", index)) {
                sb.append(".*");
                index++;
            } else if (segment.charAt(index) == '*') {
                sb.append("(?:\\[*[ZBCSIJFDV]|\\[*L[^;]+;)");
            } else {
                sb.append(Pattern.quote(String.valueOf(segment.charAt(index))));
            }
        }
        return sb.toString();
    }

    private static String jvmMethodDescriptor(
            final Class<?>[] parameterTypes, final Class<?> returnType) {
        final StringBuilder sb = new StringBuilder();
        sb.append('(');
        for (int index = 0; index < parameterTypes.length; index++) {
            appendTypeDescriptor(sb, parameterTypes[index]);
        }
        sb.append(')');
        appendTypeDescriptor(sb, returnType);
        return sb.toString();
    }

    private static void appendTypeDescriptor(final StringBuilder sb, final Class<?> type) {
        if (type == Void.TYPE) {
            sb.append('V');
        } else if (type == Boolean.TYPE) {
            sb.append('Z');
        } else if (type == Byte.TYPE) {
            sb.append('B');
        } else if (type == Character.TYPE) {
            sb.append('C');
        } else if (type == Short.TYPE) {
            sb.append('S');
        } else if (type == Integer.TYPE) {
            sb.append('I');
        } else if (type == Long.TYPE) {
            sb.append('J');
        } else if (type == Float.TYPE) {
            sb.append('F');
        } else if (type == Double.TYPE) {
            sb.append('D');
        } else if (type.isArray()) {
            sb.append('[');
            appendTypeDescriptor(sb, type.getComponentType());
        } else {
            sb.append('L').append(type.getName().replace('.', '/')).append(';');
        }
    }

    static String stripCommentsAndStrings(final String source) {
        final StringBuilder out = new StringBuilder(source.length());
        final int length = source.length();
        int i = 0;
        while (i < length) {
            final char ch = source.charAt(i);
            final char next = i + 1 < length ? source.charAt(i + 1) : '\0';
            if (ch == '/' && next == '/') {
                out.append(' ');
                i += 2;
                while (i < length && source.charAt(i) != '\n') {
                    i++;
                }
            } else if (ch == '/' && next == '*') {
                out.append(' ');
                i += 2;
                while (i < length) {
                    if (source.charAt(i) == '*' && i + 1 < length && source.charAt(i + 1) == '/') {
                        i += 2;
                        break;
                    }
                    if (source.charAt(i) == '\n') {
                        out.append('\n');
                    }
                    i++;
                }
            } else if (ch == '"') {
                out.append("\"\"");
                i++;
                while (i < length) {
                    if (source.charAt(i) == '\\' && i + 1 < length) {
                        i += 2;
                    } else if (source.charAt(i) == '"') {
                        i++;
                        break;
                    } else {
                        if (source.charAt(i) == '\n') {
                            out.append('\n');
                        }
                        i++;
                    }
                }
            } else if (ch == '\'') {
                out.append("''");
                i++;
                while (i < length) {
                    if (source.charAt(i) == '\\' && i + 1 < length) {
                        i += 2;
                    } else if (source.charAt(i) == '\'') {
                        i++;
                        break;
                    } else {
                        if (source.charAt(i) == '\n') {
                            out.append('\n');
                        }
                        i++;
                    }
                }
            } else {
                out.append(ch);
                i++;
            }
        }
        return out.toString();
    }
}
