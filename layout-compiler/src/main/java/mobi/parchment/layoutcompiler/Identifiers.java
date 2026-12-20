// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import javax.lang.model.SourceVersion;

final class Identifiers {
    private static final Pattern LAYOUT_NAME_PATTERN = Pattern.compile("[a-z][a-z0-9_]*");
    private static final Pattern IDENTIFIER_PATTERN = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final Pattern STYLE_NAME_PATTERN =
            Pattern.compile("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)*");

    private static final Set<String> RESERVED_LITERALS = Set.of("_", "true", "false", "null");
    private static final Set<String> RESTRICTED_TYPE_NAMES =
            Set.of("var", "yield", "record", "sealed", "permits");

    private Identifiers() {}

    static boolean isValidLayoutName(final String name) {
        return name != null
                && LAYOUT_NAME_PATTERN.matcher(name).matches()
                && isValidResourceName(name);
    }

    static String requireValidLayoutName(final String name) {
        if (!isValidLayoutName(name)) {
            throw new IllegalArgumentException(
                    "Invalid Android layout name '"
                            + name
                            + "': must match [a-z][a-z0-9_]* (without .xml) and must not be a"
                            + " Java keyword.");
        }
        return name;
    }

    static boolean isValidClassName(final String name) {
        return isValidJavaIdentifier(name) && !RESTRICTED_TYPE_NAMES.contains(name);
    }

    static String requireValidClassName(final String name) {
        if (!isValidClassName(name)) {
            throw new IllegalArgumentException(
                    "Invalid Java class name '"
                            + name
                            + "': must match [A-Za-z_][A-Za-z0-9_]* and must not be a Java keyword"
                            + " or restricted type identifier.");
        }
        return name;
    }

    static boolean isValidPackageName(final String name) {
        if (name == null || name.isEmpty()) {
            return false;
        }
        final String[] segments = name.split("\\.", -1);
        for (final String segment : segments) {
            if (!isValidJavaIdentifier(segment)) {
                return false;
            }
        }
        return true;
    }

    static String requireValidPackageName(final String name, final String role) {
        if (!isValidPackageName(name)) {
            throw new IllegalArgumentException(
                    "Invalid Java package name for " + role + ": '" + name + "'.");
        }
        return name;
    }

    static boolean isValidFqcn(final String name) {
        if (name == null || name.isEmpty()) {
            return false;
        }
        final String[] segments = name.split("\\.", -1);
        if (segments.length < 2) {
            return false;
        }
        for (int i = 0; i < segments.length - 1; i++) {
            if (!isValidJavaIdentifier(segments[i])) {
                return false;
            }
        }
        return isValidClassName(segments[segments.length - 1]);
    }

    static boolean isValidResourceName(final String name) {
        return isValidJavaIdentifier(name);
    }

    static String normalizeStyleName(final String styleName) {
        if (styleName == null || !STYLE_NAME_PATTERN.matcher(styleName).matches()) {
            return null;
        }
        final String normalized = styleName.replace('.', '_');
        return isValidResourceName(normalized) ? normalized : null;
    }

    static String toFactoryClassName(final String layoutName) {
        requireValidLayoutName(layoutName);
        final StringBuilder builder = new StringBuilder(layoutName.length() + 7);
        for (final String part : layoutName.split("_")) {
            if (part.isEmpty()) {
                continue;
            }
            builder.append(Character.toUpperCase(part.charAt(0)));
            if (part.length() > 1) {
                builder.append(part.substring(1).toLowerCase(Locale.ROOT));
            }
        }
        builder.append("Factory");
        return requireValidClassName(builder.toString());
    }

    private static boolean isValidJavaIdentifier(final String name) {
        return name != null
                && IDENTIFIER_PATTERN.matcher(name).matches()
                && !SourceVersion.isKeyword(name)
                && !RESERVED_LITERALS.contains(name);
    }
}
