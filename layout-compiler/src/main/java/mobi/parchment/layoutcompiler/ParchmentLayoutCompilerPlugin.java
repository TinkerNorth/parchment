// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.concurrent.atomic.AtomicBoolean;
import org.gradle.api.Plugin;
import org.gradle.api.Project;

/**
 * Optional Gradle plugin ({@code mobi.parchment.layout-compiler}) compiling configured Android XML
 * layouts into pure-Java {@code TypedViewFactory} classes registered per Android variant.
 */
public final class ParchmentLayoutCompilerPlugin implements Plugin<Project> {
    /** Name of the Gradle DSL extension registered on projects applying this plugin. */
    public static final String EXTENSION_NAME = "parchmentLayoutCompiler";

    /** Creates the Gradle plugin instance. */
    public ParchmentLayoutCompilerPlugin() {}

    @Override
    public void apply(final Project project) {
        final ParchmentLayoutCompilerExtension extension =
                project.getExtensions()
                        .create(EXTENSION_NAME, ParchmentLayoutCompilerExtension.class);
        extension.getFallbackToLayoutInflater().convention(Boolean.FALSE);

        final AtomicBoolean configured = new AtomicBoolean(false);
        project.getPluginManager()
                .withPlugin(
                        "com.android.application",
                        applied ->
                                AndroidVariantRegistrar.registerApplication(
                                        project, extension, configured));
        project.getPluginManager()
                .withPlugin(
                        "com.android.library",
                        applied ->
                                AndroidVariantRegistrar.registerLibrary(
                                        project, extension, configured));
    }
}
