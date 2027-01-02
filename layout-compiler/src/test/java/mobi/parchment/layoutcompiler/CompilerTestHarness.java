// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.rules.TemporaryFolder;

/**
 * Shared test harness for compiling generated {@code TypedViewFactory} sources with {@code javac
 * --release 17 -Xlint:all -Werror} against the external Android stub fixtures, loading compiled
 * factories in an isolated {@link URLClassLoader}, and asserting strict compilation failures.
 */
final class CompilerTestHarness {
    private static Path cachedCompiledStubsDir;

    private CompilerTestHarness() {}

    /**
     * Compiles generated Java source with {@code -Xlint:all -Werror} against minimal Android API 21
     * stubs to prove zero compiler warnings, zero unused imports, and zero type mismatches.
     */
    static Path compileGeneratedJavaWithXlintWerror(
            final TemporaryFolder tempFolder,
            final String packageName,
            final String className,
            final String generatedSource)
            throws IOException {
        final Path srcRoot = tempFolder.newFolder("javac-src-" + className).toPath();
        final Path outRoot = tempFolder.newFolder("javac-out-" + className).toPath();
        return compileWithAndroidStubs(srcRoot, outRoot, packageName, className, generatedSource);
    }

    static Path compileWithAndroidStubs(
            final Path srcRoot,
            final Path outRoot,
            final String packageName,
            final String className,
            final String generatedSource)
            throws IOException {
        final Path stubsClassesDir = compiledStubsDir();

        Path targetDir = srcRoot;
        for (final String segment : packageName.split("\\.", -1)) {
            targetDir = targetDir.resolve(segment);
        }
        Files.createDirectories(targetDir);
        final Path generatedFile = targetDir.resolve(className + ".java");
        Files.writeString(generatedFile, generatedSource, StandardCharsets.UTF_8);

        compileJavaSources(List.of(generatedFile), stubsClassesDir, outRoot);
        return outRoot;
    }

    static URLClassLoader openStubClassLoader(final Path compiledFactoryRoot) throws IOException {
        final Path stubsClassesDir = compiledStubsDir();
        return new URLClassLoader(
                new URL[] {compiledFactoryRoot.toUri().toURL(), stubsClassesDir.toUri().toURL()},
                null);
    }

    static void collectStubViews(
            final Object view, final Class<?> viewGroupClass, final List<Object> out)
            throws Exception {
        out.add(view);
        if (viewGroupClass.isInstance(view)) {
            final int count = (int) viewGroupClass.getMethod("getChildCount").invoke(view);
            final Method getChildAt = viewGroupClass.getMethod("getChildAt", int.class);
            for (int i = 0; i < count; i++) {
                collectStubViews(getChildAt.invoke(view, i), viewGroupClass, out);
            }
        }
    }

    static void assertStrictFailure(
            final String xml, final String expectedLocation, final String expectedMessage) {
        assertThatThrownBy(() ->
                        LayoutCompiler.compileXml(
                                xml, "bad", "com.example.gen", "BadFactory", "com.example", false))
                .isInstanceOf(LayoutCompilationException.class)
                .hasMessageContaining(expectedLocation)
                .hasMessageContaining(expectedMessage);
    }

    static Path sampleLayoutDir() {
        final Path fromModule =
                Path.of("..", "sample", "src", "main", "res", "layout")
                        .toAbsolutePath()
                        .normalize();
        if (Files.isDirectory(fromModule)) {
            return fromModule;
        }
        final Path fromRepoRoot =
                Path.of("sample", "src", "main", "res", "layout").toAbsolutePath().normalize();
        assertThat(fromRepoRoot).isDirectory();
        return fromRepoRoot;
    }

    private static synchronized Path compiledStubsDir() throws IOException {
        if (cachedCompiledStubsDir != null && Files.isDirectory(cachedCompiledStubsDir)) {
            return cachedCompiledStubsDir;
        }
        final Path stubSrcRoot = Files.createTempDirectory("parchment-android-stub-src-");
        final Path stubOutRoot = Files.createTempDirectory("parchment-android-stub-classes-");
        try {
            AndroidStubFixture.writeStubs(stubSrcRoot);
            final List<Path> stubSources = new ArrayList<>();
            try (Stream<Path> stream = Files.walk(stubSrcRoot)) {
                stream.filter(p -> p.toString().endsWith(".java")).forEach(stubSources::add);
            }
            compileJavaSources(stubSources, null, stubOutRoot);
        } catch (final IOException | RuntimeException | Error ex) {
            deleteQuietly(stubOutRoot);
            throw ex;
        } finally {
            deleteQuietly(stubSrcRoot);
        }
        Runtime.getRuntime().addShutdownHook(new Thread(() -> deleteQuietly(stubOutRoot)));
        cachedCompiledStubsDir = stubOutRoot;
        return stubOutRoot;
    }

    private static void compileJavaSources(
            final List<Path> sources, final Path classpathDir, final Path outRoot)
            throws IOException {
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler).isNotNull();
        final DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            final Iterable<? extends JavaFileObject> units =
                    fileManager.getJavaFileObjectsFromPaths(sources);
            final List<String> options = new ArrayList<>();
            options.add("--release");
            options.add("17");
            options.add("-Xlint:all");
            options.add("-Werror");
            if (classpathDir != null) {
                options.add("-classpath");
                options.add(classpathDir.toAbsolutePath().toString());
            }
            options.add("-d");
            options.add(outRoot.toAbsolutePath().toString());
            final Boolean ok =
                    compiler.getTask(null, fileManager, diagnostics, options, null, units).call();
            final StringBuilder diagText = new StringBuilder();
            for (final Diagnostic<? extends JavaFileObject> d : diagnostics.getDiagnostics()) {
                diagText.append(d.getKind())
                        .append(": ")
                        .append(d.getSource() != null ? d.getSource().getName() : "<unknown>")
                        .append(':')
                        .append(d.getLineNumber())
                        .append(": ")
                        .append(d.getMessage(Locale.ROOT))
                        .append('\n');
            }
            assertThat(ok).as("javac diagnostics:\n%s", diagText).isTrue();
        }
    }

    private static void deleteQuietly(final Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder())
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (final IOException ignored) {
                            // Best-effort cleanup of temp compilation directory.
                        }
                    });
        } catch (final IOException ignored) {
            // Best-effort cleanup of temp compilation directory.
        }
    }
}
