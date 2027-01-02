// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.gradle.api.Action;
import org.gradle.api.Project;
import org.gradle.api.file.Directory;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.TaskProvider;
import org.junit.rules.TemporaryFolder;

/**
 * Compiles minimal AGP {@code com.android.build.api.variant.*} stub interfaces into a temporary
 * directory at test time and loads {@link AndroidVariantRegistrar} child-first so in-JVM {@code
 * ProjectBuilder} tests exercise variant registration without committing files under a gitignored
 * {@code build/} directory.
 */
final class AgpVariantStubHarness {
    private static final Set<String> CHILD_FIRST_CLASSES =
            Set.of(
                    "mobi.parchment.layoutcompiler.AndroidVariantRegistrar",
                    "mobi.parchment.layoutcompiler.LayoutResourceTrees",
                    "mobi.parchment.layoutcompiler.Identifiers");

    private static final Map<String, String> STUB_SOURCES =
            Map.of(
                    "VariantSelector.java",
                    "package com.android.build.api.variant;\n"
                            + "public interface VariantSelector { VariantSelector all(); }\n",
                    "AndroidComponentsExtension.java",
                    "package com.android.build.api.variant;\n"
                            + "import org.gradle.api.Action;\n"
                            + "public interface AndroidComponentsExtension<D, B, V extends"
                            + " Variant> {\n"
                            + "    VariantSelector selector();\n"
                            + "    void onVariants(VariantSelector s, Action<V> c);\n"
                            + "}\n",
                    "ApplicationAndroidComponentsExtension.java",
                    "package com.android.build.api.variant;\n"
                            + "public interface ApplicationAndroidComponentsExtension extends"
                            + " AndroidComponentsExtension<Object, Object, Variant> {}\n",
                    "LibraryAndroidComponentsExtension.java",
                    "package com.android.build.api.variant;\n"
                            + "public interface LibraryAndroidComponentsExtension extends"
                            + " AndroidComponentsExtension<Object, Object, Variant> {}\n",
                    "Variant.java",
                    "package com.android.build.api.variant;\n"
                            + "import org.gradle.api.provider.Provider;\n"
                            + "public interface Variant {\n"
                            + "    String getName();\n"
                            + "    String computeTaskName(String a, String s);\n"
                            + "    Provider<String> getNamespace();\n"
                            + "    Sources getSources();\n"
                            + "}\n",
                    "Sources.java",
                    "package com.android.build.api.variant;\n"
                            + "public interface Sources {\n"
                            + "    SourceDirectories.Layered getRes();\n"
                            + "    SourceDirectories.Flat getJava();\n"
                            + "}\n",
                    "SourceDirectories.java",
                    "package com.android.build.api.variant;\n"
                            + "import java.util.Collection;\n"
                            + "import java.util.List;\n"
                            + "import kotlin.jvm.functions.Function1;\n"
                            + "import org.gradle.api.Task;\n"
                            + "import org.gradle.api.file.Directory;\n"
                            + "import org.gradle.api.file.DirectoryProperty;\n"
                            + "import org.gradle.api.provider.Provider;\n"
                            + "import org.gradle.api.tasks.TaskProvider;\n"
                            + "public interface SourceDirectories {\n"
                            + "    interface Layered { Provider<List<Collection<Directory>>>"
                            + " getStatic(); }\n"
                            + "    interface Flat { <T extends Task> void"
                            + " addGeneratedSourceDirectory(TaskProvider<T> p, Function1<?"
                            + " super T, DirectoryProperty> w); }\n"
                            + "}\n");

    private AgpVariantStubHarness() {}

    static URLClassLoader openStubClassLoader(final TemporaryFolder tempFolder) throws Exception {
        final Path srcRoot = tempFolder.newFolder("agp-stubs-src").toPath();
        final Path outRoot = tempFolder.newFolder("agp-stubs-classes").toPath();
        final Path pkgDir = srcRoot.resolve("com/android/build/api/variant");
        Files.createDirectories(pkgDir);

        final List<Path> files = new ArrayList<>(STUB_SOURCES.size());
        for (final Map.Entry<String, String> entry : STUB_SOURCES.entrySet()) {
            final Path file = pkgDir.resolve(entry.getKey());
            Files.writeString(file, entry.getValue(), StandardCharsets.UTF_8);
            files.add(file);
        }
        compileAgainstCurrentTestClasspath(files, outRoot);

        final URL mainClassesUrl =
                LayoutCompiler.class.getProtectionDomain().getCodeSource().getLocation();
        return new ChildFirstAgpClassLoader(
                new URL[] {outRoot.toUri().toURL(), mainClassesUrl},
                AgpVariantStubHarness.class.getClassLoader());
    }

    static void addExtension(
            final Project project, final Class<?> type, final String name, final Object ext)
            throws ReflectiveOperationException {
        project.getExtensions()
                .getClass()
                .getMethod("add", Class.class, String.class, Object.class)
                .invoke(project.getExtensions(), type, name, ext);
    }

    static Object createComponentsProxy(
            final ClassLoader loader,
            final Class<?> extensionType,
            final AtomicInteger onVariantsCalls,
            final List<Object> variants)
            throws ClassNotFoundException {
        final Class<?> selectorType =
                loader.loadClass("com.android.build.api.variant.VariantSelector");
        final Object selector =
                Proxy.newProxyInstance(
                        loader,
                        new Class<?>[] {selectorType},
                        (proxy, method, args) -> "all".equals(method.getName()) ? proxy : null);
        return Proxy.newProxyInstance(
                loader,
                new Class<?>[] {extensionType},
                (proxy, method, args) -> {
                    if ("selector".equals(method.getName())) {
                        return selector;
                    }
                    if ("onVariants".equals(method.getName())) {
                        onVariantsCalls.incrementAndGet();
                        final Object action = args[1];
                        for (final Object variant : variants) {
                            Action.class.getMethod("execute", Object.class).invoke(action, variant);
                        }
                        return null;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    static Object createVariantProxy(
            final ClassLoader loader,
            final String name,
            final String computedTaskName,
            final Provider<String> namespace,
            final Object resSources,
            final Object javaSources)
            throws ClassNotFoundException {
        final Class<?> sourcesType = loader.loadClass("com.android.build.api.variant.Sources");
        final Object sources =
                Proxy.newProxyInstance(
                        loader,
                        new Class<?>[] {sourcesType},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getRes" -> resSources;
                                    case "getJava" -> javaSources;
                                    default ->
                                            throw new UnsupportedOperationException(
                                                    method.getName());
                                });
        final Class<?> variantType = loader.loadClass("com.android.build.api.variant.Variant");
        return Proxy.newProxyInstance(
                loader,
                new Class<?>[] {variantType},
                (proxy, method, args) ->
                        switch (method.getName()) {
                            case "getName" -> name;
                            case "computeTaskName" -> computedTaskName;
                            case "getNamespace" -> namespace;
                            case "getSources" -> sources;
                            default -> throw new UnsupportedOperationException(method.getName());
                        });
    }

    static Object createLayeredResProxy(
            final ClassLoader loader, final Provider<List<Collection<Directory>>> resStatic)
            throws ClassNotFoundException {
        final Class<?> layeredType =
                loader.loadClass("com.android.build.api.variant.SourceDirectories$Layered");
        return Proxy.newProxyInstance(
                loader,
                new Class<?>[] {layeredType},
                (proxy, method, args) -> {
                    if ("getStatic".equals(method.getName())) {
                        return resStatic;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    static Object createFlatJavaProxy(
            final ClassLoader loader,
            final AtomicReference<TaskProvider<?>> wiredTaskRef,
            final AtomicReference<Object> wiredDirFnRef)
            throws ClassNotFoundException {
        final Class<?> flatType =
                loader.loadClass("com.android.build.api.variant.SourceDirectories$Flat");
        return Proxy.newProxyInstance(
                loader,
                new Class<?>[] {flatType},
                (proxy, method, args) -> {
                    if ("addGeneratedSourceDirectory".equals(method.getName())) {
                        wiredTaskRef.set((TaskProvider<?>) args[0]);
                        wiredDirFnRef.set(args[1]);
                        return null;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static void compileAgainstCurrentTestClasspath(
            final List<Path> sources, final Path outRoot) throws IOException {
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler).isNotNull();
        final DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            final List<String> options =
                    List.of(
                            "--release",
                            "17",
                            "-classpath",
                            System.getProperty("java.class.path"),
                            "-d",
                            outRoot.toAbsolutePath().toString());
            final Boolean ok =
                    compiler.getTask(
                                    null,
                                    fileManager,
                                    diagnostics,
                                    options,
                                    null,
                                    fileManager.getJavaFileObjectsFromPaths(sources))
                            .call();
            final StringBuilder diag = new StringBuilder();
            for (final Diagnostic<? extends JavaFileObject> d : diagnostics.getDiagnostics()) {
                diag.append(d.getMessage(Locale.ROOT)).append('\n');
            }
            assertThat(ok).as("AGP stub compilation failed:\n%s", diag).isTrue();
        }
    }

    private static final class ChildFirstAgpClassLoader extends URLClassLoader {
        ChildFirstAgpClassLoader(final URL[] urls, final ClassLoader parent) {
            super(urls, parent);
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve)
                throws ClassNotFoundException {
            if (name.startsWith("com.android.build.api.variant.")
                    || CHILD_FIRST_CLASSES.contains(name)) {
                synchronized (getClassLoadingLock(name)) {
                    Class<?> loaded = findLoadedClass(name);
                    if (loaded == null) {
                        loaded = findClass(name);
                    }
                    if (resolve) {
                        resolveClass(loaded);
                    }
                    return loaded;
                }
            }
            return super.loadClass(name, resolve);
        }
    }
}
