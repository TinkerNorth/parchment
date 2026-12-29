// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.TreeSet;

/** Stage 4 emitter generating a {@code LayoutInflater}-backed fallback {@code TypedViewFactory}. */
final class InflaterFallbackEmitter {
    private static final String FALLBACK_CLASS_TEMPLATE =
            """
            /** Generated {@link TypedViewFactory} fallback for {@code $LAYOUT_NAME.xml}. */
            public final class $CLASS_NAME implements TypedViewFactory {
                public static final $CLASS_NAME INSTANCE = new $CLASS_NAME();

                public $CLASS_NAME() {}

                @Override
                public View createView(
                        final Context context, final ViewGroup parent, final int viewType) {
                    Objects.requireNonNull(context, "context");
                    return LayoutInflater.from(context).inflate(R.layout.$LAYOUT_NAME, parent, false);
                }
            }
            """;

    private InflaterFallbackEmitter() {}

    static String generate(
            final String layoutName,
            final String outputPackage,
            final String className,
            final String rPackage) {
        Identifiers.requireValidLayoutName(layoutName);
        Identifiers.requireValidPackageName(outputPackage, "outputPackage");
        Identifiers.requireValidClassName(className);
        Identifiers.requireValidPackageName(rPackage, "rPackage");

        final TreeSet<String> imports = new TreeSet<>();
        imports.add("android.content.Context");
        imports.add("android.view.LayoutInflater");
        imports.add("android.view.View");
        imports.add("android.view.ViewGroup");
        imports.add("java.util.Objects");
        if (!outputPackage.equals(rPackage)) {
            imports.add(rPackage + ".R");
        }
        if (!outputPackage.equals(AndroidAttributeTables.TYPED_VIEW_FACTORY_PACKAGE)) {
            imports.add(AndroidAttributeTables.TYPED_VIEW_FACTORY_FQCN);
        }

        final StringBuilder out = new StringBuilder(512);
        RuntimeHelperTemplates.appendFileHeader(out, outputPackage, imports);
        out.append(
                FALLBACK_CLASS_TEMPLATE
                        .replace("$LAYOUT_NAME", layoutName)
                        .replace("$CLASS_NAME", className));
        return out.toString();
    }
}
