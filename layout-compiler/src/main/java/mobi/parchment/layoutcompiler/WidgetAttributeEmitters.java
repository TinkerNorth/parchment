// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Stage 3 tree emitter coordinating {@link BaseViewEmitter}, {@link ImageViewEmitter}, {@link
 * CompoundViewEmitter}, {@link TextViewEmitter}, and {@link LayoutParamsEmitter} over an expanded
 * layout tree.
 */
final class WidgetAttributeEmitters {
    private WidgetAttributeEmitters() {}

    static void emitTree(final ExpandedElement root, final JavaSourceWriter writer) {
        emitElement(root, null, null, null, writer);
    }

    private static void emitElement(
            final ExpandedElement element,
            final String parentVar,
            final ViewKind parentKind,
            final Boolean parentRtl,
            final JavaSourceWriter writer) {
        final String sourceName = element.sourceName;
        final int line = element.lineNumber;
        final String tag = element.tag;
        final ViewKind kind = ViewKind.resolve(tag, sourceName, line);
        final boolean isRoot = parentVar == null;

        final Map<String, XmlAttribute> androidAttrs = new LinkedHashMap<>();
        XmlAttribute styleAttr = null;
        for (final XmlAttribute attr : element.attributes) {
            final String ns = attr.getNamespaceUri();
            if (AndroidAttributeTables.TOOLS_NS.equals(ns)) {
                continue;
            }
            if (ns.isEmpty()) {
                if ("style".equals(attr.getLocalName())) {
                    if (kind == ViewKind.CUSTOM) {
                        throw LayoutCompilationException.unsupported(
                                sourceName,
                                line,
                                "Unsupported attribute 'style' on custom view <" + tag + ">.");
                    }
                    styleAttr = attr;
                    continue;
                }
                throw LayoutCompilationException.unsupported(
                        sourceName,
                        line,
                        "Unsupported attribute '"
                                + attr.getQualifiedName()
                                + "' on <"
                                + tag
                                + ">.");
            }
            if (!AndroidAttributeTables.ANDROID_NS.equals(ns)) {
                throw LayoutCompilationException.unsupported(
                        sourceName,
                        line,
                        "Unsupported attribute '"
                                + attr.getQualifiedName()
                                + "' on <"
                                + tag
                                + ">.");
            }
            AndroidAttributeTables.validateAndroidAttributeAllowed(
                    attr, kind, parentKind, tag, sourceName, line);
            androidAttrs.put(attr.getLocalName(), attr);
        }

        final XmlAttribute widthAttr = androidAttrs.get("layout_width");
        final XmlAttribute heightAttr = androidAttrs.get("layout_height");
        if (widthAttr == null || heightAttr == null) {
            throw LayoutCompilationException.unsupported(
                    sourceName,
                    line,
                    "Missing required android:layout_width or android:layout_height on <"
                            + tag
                            + ">.");
        }

        final String varName = isRoot ? "root" : writer.nextChildVar();
        if (!isRoot) {
            writer.body().append('\n');
        }

        final String typeName;
        if (kind == ViewKind.CUSTOM) {
            typeName = tag;
        } else {
            writer.addImport(kind.importFqcn);
            typeName = kind.simpleName;
        }

        final ValueParser.StyleRef styleRef =
                styleAttr != null
                        ? writer.use(
                                ValueParser.parseStyleRef(
                                        styleAttr.getValue(), "style", sourceName, line))
                        : null;
        final String resolvedStyleExpr;
        final boolean styleIsDynamic;
        if (styleRef != null && styleRef.isThemeAttr()) {
            writer.requireHelper(HelperId.RESOLVE_THEME_RES_ID);
            resolvedStyleExpr = varName + "Style";
            styleIsDynamic = true;
            writer.body()
                    .append("        final int ")
                    .append(resolvedStyleExpr)
                    .append(" = resolveThemeResId(context, ")
                    .append(styleRef.code())
                    .append(");\n");
        } else if (styleRef != null) {
            resolvedStyleExpr = styleRef.code();
            styleIsDynamic = false;
        } else {
            resolvedStyleExpr = null;
            styleIsDynamic = false;
        }

        BaseViewEmitter.emitConstructor(
                writer, varName, typeName, kind, resolvedStyleExpr, styleIsDynamic);

        final String widthExpr =
                writer.use(
                        ValueParser.parseLayoutSize(
                                widthAttr.getValue(), "layout_width", sourceName, line));
        final String heightExpr =
                writer.use(
                        ValueParser.parseLayoutSize(
                                heightAttr.getValue(), "layout_height", sourceName, line));
        final String lpStyleExpr = element.suppressStyleLayoutParams ? null : resolvedStyleExpr;
        final boolean lpStyleIsDynamic = !element.suppressStyleLayoutParams && styleIsDynamic;

        if (isRoot) {
            LayoutParamsEmitter.emitRootLayoutParams(
                    writer,
                    varName,
                    widthExpr,
                    heightExpr,
                    lpStyleExpr,
                    lpStyleIsDynamic,
                    androidAttrs,
                    sourceName,
                    line);
        }

        final Boolean elementRtl = resolveElementRtl(androidAttrs, parentRtl);
        final boolean hasStyle = resolvedStyleExpr != null;

        BaseViewEmitter.emitBaseAndContainerAttributes(
                writer, varName, tag, kind, hasStyle, elementRtl, androidAttrs, sourceName, line);
        ImageViewEmitter.emit(writer, varName, kind, hasStyle, androidAttrs, sourceName, line);
        BaseViewEmitter.emitMaxDimensions(writer, varName, kind, androidAttrs, sourceName, line);
        CompoundViewEmitter.emitProgressBar(writer, varName, kind, androidAttrs, sourceName, line);
        CompoundViewEmitter.emitCompoundButton(
                writer, varName, kind, androidAttrs, sourceName, line);
        TextViewEmitter.emit(
                writer,
                varName,
                tag,
                kind,
                resolvedStyleExpr,
                styleIsDynamic,
                androidAttrs,
                sourceName,
                line);

        if (!isRoot) {
            LayoutParamsEmitter.emitChildAttachment(
                    writer,
                    varName,
                    parentVar,
                    parentKind,
                    widthExpr,
                    heightExpr,
                    lpStyleExpr,
                    lpStyleIsDynamic,
                    androidAttrs,
                    sourceName,
                    line);
        }

        for (final ExpandedElement child : element.children) {
            emitElement(child, varName, kind, elementRtl, writer);
        }
    }

    private static Boolean resolveElementRtl(
            final Map<String, XmlAttribute> androidAttrs, final Boolean parentRtl) {
        final XmlAttribute dirAttr = androidAttrs.get("layoutDirection");
        if (dirAttr == null) {
            return parentRtl;
        }
        final String val = dirAttr.getValue();
        if ("rtl".equals(val)) {
            return Boolean.TRUE;
        }
        if ("ltr".equals(val)) {
            return Boolean.FALSE;
        }
        if ("locale".equals(val)) {
            return null;
        }
        return parentRtl;
    }
}
