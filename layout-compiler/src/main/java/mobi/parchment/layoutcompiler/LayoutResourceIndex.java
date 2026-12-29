// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NavigableSet;
import java.util.TreeSet;

/**
 * Pure-JVM index of available base {@code res/layout/<name>.xml} files (in variant priority order)
 * and configuration-qualified {@code res/layout-<qualifiers>/<name>.xml} overrides.
 */
final class LayoutResourceIndex {
    private final Map<String, Path> baseLayouts;
    private final Map<String, QualifiedOverrides> qualifiedOverrides;

    private LayoutResourceIndex(
            final Map<String, Path> baseLayouts,
            final Map<String, QualifiedOverrides> qualifiedOverrides) {
        this.baseLayouts = Collections.unmodifiableMap(baseLayouts);
        this.qualifiedOverrides = Collections.unmodifiableMap(qualifiedOverrides);
    }

    static LayoutResourceIndex fromPaths(
            final Iterable<Path> baseLayoutPaths, final Iterable<Path> qualifiedLayoutPaths) {
        final Map<String, Path> baseByName = new LinkedHashMap<>();
        for (final Path path : baseLayoutPaths) {
            addBaseLayout(baseByName, path);
        }
        final Map<String, QualifiedOverrides> qualifiedByName = new LinkedHashMap<>();
        for (final Path path : qualifiedLayoutPaths) {
            addQualifiedLayout(qualifiedByName, path);
        }
        return new LayoutResourceIndex(baseByName, qualifiedByName);
    }

    Path findBaseLayout(final String layoutName) {
        return baseLayouts.get(layoutName);
    }

    QualifiedOverrides findQualifiedOverrides(final String layoutName) {
        return qualifiedOverrides.get(layoutName);
    }

    private static void addBaseLayout(final Map<String, Path> byName, final Path path) {
        if (path == null || !Files.isRegularFile(path)) {
            return;
        }
        final Path fileNamePath = path.getFileName();
        if (fileNamePath == null) {
            return;
        }
        final String fileName = fileNamePath.toString();
        if (!fileName.endsWith(".xml") || fileName.length() <= 4) {
            return;
        }
        final String layoutName = fileName.substring(0, fileName.length() - 4);
        if (!Identifiers.isValidLayoutName(layoutName)) {
            return;
        }
        byName.putIfAbsent(layoutName, path.toAbsolutePath().normalize());
    }

    private static void addQualifiedLayout(
            final Map<String, QualifiedOverrides> byName, final Path path) {
        if (path == null || !Files.isRegularFile(path)) {
            return;
        }
        final Path normalized = path.toAbsolutePath().normalize();
        final Path parentDir = normalized.getParent();
        final Path fileNamePath = normalized.getFileName();
        if (parentDir == null || parentDir.getFileName() == null || fileNamePath == null) {
            return;
        }
        final String parentName = parentDir.getFileName().toString();
        if (!parentName.startsWith("layout-")) {
            return;
        }
        final String fileName = fileNamePath.toString();
        if (!fileName.endsWith(".xml") || fileName.length() <= 4) {
            return;
        }
        final String layoutName = fileName.substring(0, fileName.length() - 4);
        if (!Identifiers.isValidLayoutName(layoutName)) {
            return;
        }
        final String descriptor = parentName + "/" + fileName;
        final QualifiedOverrides overrides =
                byName.computeIfAbsent(layoutName, ignored -> new QualifiedOverrides());
        overrides.descriptors.add(descriptor);
        overrides.paths.add(normalized);
    }

    static final class QualifiedOverrides {
        private final TreeSet<String> descriptors = new TreeSet<>();
        private final TreeSet<Path> paths = new TreeSet<>();

        boolean isEmpty() {
            return descriptors.isEmpty();
        }

        NavigableSet<String> descriptors() {
            return Collections.unmodifiableNavigableSet(descriptors);
        }

        NavigableSet<Path> paths() {
            return Collections.unmodifiableNavigableSet(paths);
        }
    }
}
