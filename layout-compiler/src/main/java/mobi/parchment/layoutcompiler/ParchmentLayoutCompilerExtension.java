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
    /** Creates the Gradle extension instance (managed by Gradle). */
    public ParchmentLayoutCompilerExtension() {}

    /**
     * Returns the optional Java package name for generated factory classes. Defaults to {@code
     * <variant.namespace>.generated} when unset.
     *
     * @return the configurable output package name property
     */
    public abstract Property<String> getPackageName();

    /**
     * Returns the mapping from Android layout resource name (without {@code .xml}) to simple Java
     * class name.
     *
     * @return the configurable layout-to-class mapping property
     */
    public abstract MapProperty<String, String> getLayouts();

    /**
     * Returns whether unsupported layouts should fall back to a generated {@code
     * LayoutInflater.from(context).inflate(...)} factory. When {@code false} (default), unsupported
     * elements, attributes, or configuration-qualified overrides fail the build cleanly with exact
     * {@code file:line} diagnostics. Malformed XML and XXE payloads always fail regardless of this
     * setting.
     *
     * @return the configurable fallback mode property
     */
    public abstract Property<Boolean> getFallbackToLayoutInflater();

    /**
     * Registers {@code layoutName} with an auto-generated PascalCase factory name ending in {@code
     * Factory} (for example, {@code "recycling_card"} produces {@code "RecyclingCardFactory"}).
     *
     * @param layoutName Android layout resource name without {@code .xml}
     */
    public void layout(final String layoutName) {
        layout(layoutName, Identifiers.toFactoryClassName(layoutName));
    }

    /**
     * Registers {@code layoutName} to be compiled into {@code className}.
     *
     * @param layoutName Android layout resource name without {@code .xml}
     * @param className simple Java class name for the generated {@code TypedViewFactory}
     */
    public void layout(final String layoutName, final String className) {
        Identifiers.requireValidLayoutName(layoutName);
        Identifiers.requireValidClassName(className);
        getLayouts().put(layoutName, className);
    }
}
