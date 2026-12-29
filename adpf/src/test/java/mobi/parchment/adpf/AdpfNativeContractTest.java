// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.adpf;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * Pure-JVM contract test verifying 100% constant, JNI export, and ProGuard keep-rule parity across
 * {@code parchment_adpf.c}, {@link AdpfWorkloadHintSink}, {@link AdpfNativeBridge}, and {@code
 * adpf/consumer-rules.pro}.
 */
public final class AdpfNativeContractTest {

    private static final Pattern JAVA_INT_CONST_PATTERN =
            Pattern.compile(
                    "\\bstatic\\s+final\\s+int\\s+((?:RESULT|REASON)_[A-Z0-9_]+)\\s*=\\s*(-?\\d+)\\s*;");
    private static final Pattern C_ENUM_ENTRY_PATTERN =
            Pattern.compile("\\b((?:RESULT|REASON)_[A-Z0-9_]+)\\s*=\\s*(-?\\d+)\\b");
    private static final Pattern JAVA_NATIVE_METHOD_PATTERN =
            Pattern.compile("\\bnative\\s+[\\w.$<>\\[\\]]+\\s+([A-Za-z0-9_]+)\\s*\\(");
    private static final Pattern C_JNI_EXPORT_PATTERN =
            Pattern.compile("Java_mobi_parchment_adpf_AdpfNativeBridge_([A-Za-z0-9_]+)\\s*\\(");
    private static final Pattern PROGUARD_ADPF_BRIDGE_RULE_PATTERN =
            Pattern.compile(
                    "-keep(?:classeswithmembernames|classmembers)?(?:,[\\w]+)*\\s+class\\s+"
                            + "mobi\\.parchment\\.adpf\\.AdpfNativeBridge\\s*\\{([^}]*)\\}",
                    Pattern.DOTALL);

    @Test
    public void resultConstantsMatchBetweenJavaSourceReflectionAndNativeC() throws Exception {
        final Path adpfDir = resolveAdpfModuleDir();
        final String sinkSource =
                readUtf8(
                        adpfDir.resolve(
                                "src/main/java/mobi/parchment/adpf/AdpfWorkloadHintSink.java"));
        final String nativeSource = readUtf8(adpfDir.resolve("src/main/cpp/parchment_adpf.c"));

        final Map<String, Integer> javaSourceResults =
                parseConstants(sinkSource, JAVA_INT_CONST_PATTERN, "RESULT_");
        final Map<String, Integer> javaReflectedResults =
                reflectIntConstants(AdpfWorkloadHintSink.class, "RESULT_");
        final Map<String, Integer> nativeResults =
                parseConstants(nativeSource, C_ENUM_ENTRY_PATTERN, "RESULT_");

        assertThat(javaSourceResults).isNotEmpty();
        assertThat(javaSourceResults)
                .containsKeys(
                        "RESULT_OK",
                        "RESULT_UNAVAILABLE",
                        "RESULT_INVALID_HANDLE",
                        "RESULT_RATE_LIMITED",
                        "RESULT_NOT_SUPPORTED",
                        "RESULT_PIPE",
                        "RESULT_INVALID_ARG",
                        "RESULT_UNKNOWN",
                        "RESULT_PERMISSION_DENIED");
        assertThat(javaSourceResults.get("RESULT_PERMISSION_DENIED")).isEqualTo(-8);
        assertThat(javaReflectedResults).isEqualTo(javaSourceResults);
        assertThat(nativeResults).isEqualTo(javaSourceResults);

        assertThat(nativeSource)
                .containsPattern("case\\s+EPERM:\\s*return\\s+RESULT_PERMISSION_DENIED;")
                .containsPattern("case\\s+ENOTSUP:\\s*return\\s+RESULT_NOT_SUPPORTED;");
    }

    @Test
    public void reasonConstantsMatchBetweenJavaSourceReflectionAndNativeC() throws Exception {
        final Path adpfDir = resolveAdpfModuleDir();
        final String bridgeSource =
                readUtf8(
                        adpfDir.resolve("src/main/java/mobi/parchment/adpf/AdpfNativeBridge.java"));
        final String nativeSource = readUtf8(adpfDir.resolve("src/main/cpp/parchment_adpf.c"));

        final Map<String, Integer> javaSourceReasons =
                parseConstants(bridgeSource, JAVA_INT_CONST_PATTERN, "REASON_");
        final Map<String, Integer> javaReflectedReasons =
                reflectIntConstants(AdpfNativeBridge.class, "REASON_");
        final Map<String, Integer> nativeReasons =
                parseConstants(nativeSource, C_ENUM_ENTRY_PATTERN, "REASON_");

        assertThat(javaSourceReasons).isNotEmpty();
        assertThat(javaSourceReasons)
                .containsKeys(
                        "REASON_TOUCH_DOWN",
                        "REASON_FLING_START",
                        "REASON_PROGRAMMATIC_JUMP",
                        "REASON_GPU_BURST");
        assertThat(javaReflectedReasons).isEqualTo(javaSourceReasons);
        assertThat(nativeReasons).isEqualTo(javaSourceReasons);

        for (final String reasonName : javaSourceReasons.keySet()) {
            assertThat(nativeSource)
                    .as("Expected reasonDebugName switch case for %s", reasonName)
                    .containsPattern("case\\s+" + Pattern.quote(reasonName) + ":");
        }
    }

    @Test
    public void consumerProguardRulesAndNativeExportsCoverEveryBridgeNativeMethod()
            throws Exception {
        final Path adpfDir = resolveAdpfModuleDir();
        final String bridgeSource =
                readUtf8(
                        adpfDir.resolve("src/main/java/mobi/parchment/adpf/AdpfNativeBridge.java"));
        final String nativeSource = readUtf8(adpfDir.resolve("src/main/cpp/parchment_adpf.c"));
        final String proguardRules =
                stripProguardComments(readUtf8(adpfDir.resolve("consumer-rules.pro")));

        final Set<String> sourceNativeMethods =
                parseMatches(bridgeSource, JAVA_NATIVE_METHOD_PATTERN);
        final Set<String> reflectedNativeMethods = reflectNativeMethods(AdpfNativeBridge.class);
        final Set<String> cExportedMethods = parseMatches(nativeSource, C_JNI_EXPORT_PATTERN);

        assertThat(sourceNativeMethods).hasSize(4);
        assertThat(reflectedNativeMethods).isEqualTo(sourceNativeMethods);
        assertThat(cExportedMethods).isEqualTo(sourceNativeMethods);

        final Matcher ruleMatcher = PROGUARD_ADPF_BRIDGE_RULE_PATTERN.matcher(proguardRules);
        assertThat(ruleMatcher.find())
                .as(
                        "consumer-rules.pro must retain mobi.parchment.adpf.AdpfNativeBridge JNI"
                                + " members")
                .isTrue();
        final String fullRule = ruleMatcher.group(0);
        final String ruleBody = ruleMatcher.group(1);
        assertThat(fullRule).contains("includedescriptorclasses");

        final boolean keepsAllNativeMethods =
                Pattern.compile("\\bnative\\s+<methods>\\s*;").matcher(ruleBody).find();
        if (!keepsAllNativeMethods) {
            for (final String nativeMethod : reflectedNativeMethods) {
                assertThat(ruleBody)
                        .as("consumer-rules.pro must keep native method %s", nativeMethod)
                        .contains(nativeMethod);
            }
        }
    }

    @Test
    public void nativeSourceUses64SlotZeroInitializedBssTableAndPreservesValidationOrder()
            throws Exception {
        final Path adpfDir = resolveAdpfModuleDir();
        final String nativeSource = readUtf8(adpfDir.resolve("src/main/cpp/parchment_adpf.c"));

        assertThat(nativeSource)
                .containsPattern("ADPF_MAX_SLOTS\\s*=\\s*64")
                .containsPattern(
                        "static\\s+pthread_mutex_t\\s+sTableLock\\s*=\\s*PTHREAD_MUTEX_INITIALIZER;")
                .containsPattern("static\\s+AdpfSlot\\s+sSlots\\[ADPF_MAX_SLOTS\\];")
                .doesNotContain("handleToSession")
                .doesNotContain("sessionToHandle");

        final int notifyIndex =
                nativeSource.indexOf(
                        "Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease");
        assertThat(notifyIndex).isGreaterThan(0);
        final String notifyBody = nativeSource.substring(notifyIndex);
        final int zeroHandleCheck = notifyBody.indexOf("if (sessionHandle == 0)");
        final int argCheck = notifyBody.indexOf("if (!notifyCpu && !notifyGpu)");
        final int reasonCheck = notifyBody.indexOf("reasonDebugName(reasonCode)");
        final int mutexLock = notifyBody.indexOf("pthread_mutex_lock(&sTableLock)");

        assertThat(zeroHandleCheck).isGreaterThan(0);
        assertThat(argCheck).isGreaterThan(zeroHandleCheck);
        assertThat(reasonCheck).isGreaterThan(argCheck);
        assertThat(mutexLock).isGreaterThan(reasonCheck);
    }

    private static Path resolveAdpfModuleDir() {
        Path cursor = Path.of("").toAbsolutePath().normalize();
        for (int depth = 0; depth < 6 && cursor != null; depth++) {
            if (Files.isRegularFile(cursor.resolve("src/main/cpp/parchment_adpf.c"))) {
                return cursor;
            }
            final Path nested = cursor.resolve("adpf");
            if (Files.isRegularFile(nested.resolve("src/main/cpp/parchment_adpf.c"))) {
                return nested;
            }
            cursor = cursor.getParent();
        }
        throw new AssertionError(
                "Unable to locate :adpf module directory from " + Path.of("").toAbsolutePath());
    }

    private static String readUtf8(final Path path) throws IOException {
        return Files.readString(path, StandardCharsets.UTF_8);
    }

    private static String stripProguardComments(final String rules) {
        final StringBuilder cleaned = new StringBuilder();
        final List<String> lines = List.of(rules.split("\\R"));
        for (int i = 0; i < lines.size(); i++) {
            final String line = lines.get(i).trim();
            if (!line.startsWith("#")) {
                cleaned.append(line).append('\n');
            }
        }
        return cleaned.toString();
    }

    private static Map<String, Integer> parseConstants(
            final String source, final Pattern pattern, final String prefix) {
        final Map<String, Integer> values = new LinkedHashMap<>();
        final Matcher matcher = pattern.matcher(source);
        while (matcher.find()) {
            final String name = matcher.group(1);
            if (!name.startsWith(prefix)) {
                continue;
            }
            final int parsedValue = Integer.parseInt(matcher.group(2));
            final Integer previous = values.put(name, parsedValue);
            assertThat(previous).as("Duplicate constant %s", name).isNull();
        }
        return values;
    }

    private static Map<String, Integer> reflectIntConstants(
            final Class<?> clazz, final String prefix) throws IllegalAccessException {
        final Map<String, Integer> values = new LinkedHashMap<>();
        final Field[] fields = clazz.getDeclaredFields();
        for (int i = 0; i < fields.length; i++) {
            final Field field = fields[i];
            final int modifiers = field.getModifiers();
            if (Modifier.isStatic(modifiers)
                    && Modifier.isFinal(modifiers)
                    && field.getType() == int.class
                    && field.getName().startsWith(prefix)) {
                field.setAccessible(true);
                values.put(field.getName(), field.getInt(null));
            }
        }
        return values;
    }

    private static Set<String> parseMatches(final String source, final Pattern pattern) {
        final Set<String> matches = new LinkedHashSet<>();
        final Matcher matcher = pattern.matcher(source);
        while (matcher.find()) {
            final String name = matcher.group(1);
            assertThat(matches.add(name)).as("Duplicate match %s", name).isTrue();
        }
        return matches;
    }

    private static Set<String> reflectNativeMethods(final Class<?> clazz) {
        final Set<String> names = new LinkedHashSet<>();
        final Method[] methods = clazz.getDeclaredMethods();
        for (int i = 0; i < methods.length; i++) {
            final Method method = methods[i];
            if (Modifier.isNative(method.getModifiers())) {
                names.add(method.getName());
            }
        }
        return names;
    }
}
