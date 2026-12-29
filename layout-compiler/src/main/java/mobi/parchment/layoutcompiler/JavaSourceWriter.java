// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.EnumSet;
import java.util.TreeSet;

/**
 * Mutable code-generation buffer for a single generated {@code TypedViewFactory} source file,
 * collecting Java statements, imports, and declarative {@link HelperId} requirements.
 */
final class JavaSourceWriter {
    private final String layoutName;
    private final String outputPackage;
    private final String className;
    private final String rPackage;
    private final TreeSet<String> imports = new TreeSet<>();
    private final StringBuilder body = new StringBuilder(1024);
    private final EnumSet<HelperId> requiredHelpers = EnumSet.noneOf(HelperId.class);

    private int nextViewIndex;
    private boolean rootNeedsMargins;

    JavaSourceWriter(
            final String layoutName,
            final String outputPackage,
            final String className,
            final String rPackage) {
        this.layoutName = layoutName;
        this.outputPackage = outputPackage;
        this.className = className;
        this.rPackage = rPackage;
        imports.add("android.content.Context");
        imports.add("android.view.View");
        imports.add("android.view.ViewGroup");
        imports.add("android.widget.FrameLayout");
        imports.add("android.widget.LinearLayout");
        imports.add("android.widget.RelativeLayout");
        imports.add("java.util.Objects");
        if (!outputPackage.equals(AndroidAttributeTables.TYPED_VIEW_FACTORY_PACKAGE)) {
            imports.add(AndroidAttributeTables.TYPED_VIEW_FACTORY_FQCN);
        }
    }

    String nextChildVar() {
        return "v" + (++nextViewIndex);
    }

    void addImport(final String fqcn) {
        if (fqcn != null) {
            imports.add(fqcn);
        }
    }

    void useAppR() {
        if (!outputPackage.equals(rPackage)) {
            imports.add(rPackage + ".R");
        }
    }

    void requireHelper(final HelperId helper) {
        if (helper != null) {
            requiredHelpers.add(helper);
        }
    }

    void markRootNeedsMargins() {
        rootNeedsMargins = true;
    }

    String use(final ValueParser.DimExpr dim) {
        if (dim.usesAppR()) {
            useAppR();
        }
        if (dim.helper() != null) {
            requireHelper(dim.helper());
        }
        return dim.code();
    }

    String use(final ValueParser.ResourceRef ref) {
        if (ref.usesAppR()) {
            useAppR();
        }
        return ref.code();
    }

    String use(final ValueParser.BoolExpr expr) {
        if (expr.usesAppR()) {
            useAppR();
        }
        return expr.code();
    }

    ValueParser.StyleRef use(final ValueParser.StyleRef ref) {
        if (ref.usesAppR()) {
            useAppR();
        }
        return ref;
    }

    String use(final ValueParser.CodeExpr expr) {
        if (expr.usesAppR()) {
            useAppR();
        }
        if (expr.requiredImport() != null) {
            addImport(expr.requiredImport());
        }
        if (expr.requiredHelper() != null) {
            requireHelper(expr.requiredHelper());
        }
        return expr.code();
    }

    StringBuilder body() {
        return body;
    }

    void line(final String text) {
        body.append(text).append('\n');
    }

    void line(final String indent, final String text) {
        body.append(indent).append(text).append('\n');
    }

    void call(final String target, final String method, final String args) {
        body.append("        ")
                .append(target)
                .append('.')
                .append(method)
                .append('(')
                .append(args)
                .append(");\n");
    }

    void call(final String indent, final String target, final String method, final String args) {
        body.append(indent)
                .append(target)
                .append('.')
                .append(method)
                .append('(')
                .append(args)
                .append(");\n");
    }

    String emitLocalIntIndented(final String indent, final String localName, final String expr) {
        body.append(indent)
                .append("final int ")
                .append(localName)
                .append(" = ")
                .append(expr)
                .append(";\n");
        return localName;
    }

    String emitSharedLocalIndented(
            final String indent,
            final ValueParser.DimExpr dim,
            final int uses,
            final String localName) {
        if (dim == null || uses <= 0) {
            return null;
        }
        final String expr = use(dim);
        if (uses > 1 && ValueParser.isNonTrivialExpr(expr)) {
            return emitLocalIntIndented(indent, localName, expr);
        }
        return expr;
    }

    String renderSource() {
        final EnumSet<HelperId> resolvedHelpers = HelperId.resolveClosure(requiredHelpers);
        final TreeSet<String> allImports = new TreeSet<>(imports);
        allImports.addAll(HelperId.collectImports(resolvedHelpers));

        final StringBuilder out = new StringBuilder(body.length() + 2048);
        RuntimeHelperTemplates.appendFileHeader(out, outputPackage, allImports);
        out.append("/** Generated {@link TypedViewFactory} for {@code ")
                .append(layoutName)
                .append(".xml}. */\n");
        out.append("public final class ")
                .append(className)
                .append(" implements TypedViewFactory {\n");
        out.append("    public static final ")
                .append(className)
                .append(" INSTANCE = new ")
                .append(className)
                .append("();\n\n");
        out.append("    public ").append(className).append("() {}\n\n");
        out.append("    @Override\n");
        out.append("    public View createView(\n");
        out.append(
                "            final Context context, final ViewGroup parent, final int viewType)"
                        + " {\n");
        out.append("        Objects.requireNonNull(context, \"context\");\n");
        out.append(body);
        out.append("\n        return root;\n");
        out.append("    }\n");

        RuntimeHelperTemplates.appendHelpers(out, rootNeedsMargins, resolvedHelpers);
        out.append("}\n");
        return out.toString();
    }
}
