// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;

/**
 * Gradle DSL extension ({@code parchmentLayoutCompiler}) configuring which Android XML layouts are
 * compiled into Parchment {@code TypedViewFactory} Java classes.
 */
public abstract class ParchmentLayoutCompilerExtension {
    /**
     * Optional Java package name for generated factory classes. Defaults to {@code
     * <variant.namespace>.generated} when unset.
     */
    public abstract Property<String> getPackageName();

    /**
     * Mapping from Android layout resource name (without {@code .xml}) to simple Java class name.
     */
    public abstract MapProperty<String, String> getLayouts();

    /**
     * When {@code false} (default), unsupported elements or attributes fail the build cleanly with
     * exact {@code file:line} diagnostics. When {@code true}, unsupported layouts fall back to a
     * generated {@code LayoutInflater.from(context).inflate(...)} factory (malformed XML and XXE
     * always fail).
     */
    public abstract Property<Boolean> getFallbackToLayoutInflater();

    /**
     * Registers {@code layoutName} with an auto-generated PascalCase factory name ending in {@code
     * Factory} (for example, {@code "recycling_card"} -> {@code "RecyclingCardFactory"}).
     */
    public void layout(final String layoutName) {
        layout(layoutName, Identifiers.toFactoryClassName(layoutName));
    }

    /** Registers {@code layoutName} to be compiled into {@code className}. */
    public void layout(final String layoutName, final String className) {
        Identifiers.requireValidLayoutName(layoutName);
        Identifiers.requireValidClassName(className);
        getLayouts().put(layoutName, className);
    }
}
