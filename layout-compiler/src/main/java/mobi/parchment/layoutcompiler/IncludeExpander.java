// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Stage 1 pipeline pass expanding static {@code <include>} and {@code <merge>} tags with cycle
 * detection, nesting depth guards, immutable source tracking, and AOSP-compatible override merging.
 */
final class IncludeExpander {
    private IncludeExpander() {}

    static ExpandedElement expandRoot(
            final XmlElement root,
            final String rootSourceName,
            final String layoutName,
            final IncludeResolver includeResolver) {
        final LinkedHashSet<String> includeStack = new LinkedHashSet<>();
        includeStack.add(layoutName);
        return expandElement(root, rootSourceName, null, false, includeStack, includeResolver);
    }

    private static ExpandedElement expandElement(
            final XmlElement element,
            final String elementSource,
            final List<XmlAttribute> overrideAttributes,
            final boolean suppressStyleLayoutParams,
            final LinkedHashSet<String> includeStack,
            final IncludeResolver includeResolver) {
        final int line = element.getLineNumber();
        final String tag = element.getTag();
        final ViewKind kind = ViewKind.resolve(tag, elementSource, line);
        if (!kind.allowsChildren && !element.getChildren().isEmpty()) {
            throw LayoutCompilationException.unsupported(
                    elementSource, line, "View <" + tag + "> does not support child elements.");
        }
        final List<ExpandedElement> expandedChildren =
                new ArrayList<>(element.getChildren().size());
        for (final XmlElement child : element.getChildren()) {
            if ("include".equals(child.getTag())) {
                expandedChildren.addAll(
                        expandInclude(child, elementSource, kind, includeStack, includeResolver));
            } else {
                expandedChildren.add(
                        expandElement(
                                child, elementSource, null, false, includeStack, includeResolver));
            }
        }
        if (expandedChildren.size() > kind.maxChildren) {
            throw LayoutCompilationException.unsupported(
                    elementSource,
                    line,
                    "View <"
                            + tag
                            + "> can host at most "
                            + kind.maxChildren
                            + " direct child element(s), found "
                            + expandedChildren.size()
                            + ".");
        }
        final List<XmlAttribute> effectiveAttrs =
                overrideAttributes != null ? overrideAttributes : element.getAttributes();
        return new ExpandedElement(
                tag,
                line,
                elementSource,
                effectiveAttrs,
                suppressStyleLayoutParams,
                expandedChildren);
    }

    private static List<ExpandedElement> expandInclude(
            final XmlElement includeElement,
            final String referrerSource,
            final ViewKind parentKind,
            final LinkedHashSet<String> includeStack,
            final IncludeResolver includeResolver) {
        final int line = includeElement.getLineNumber();
        if (!includeElement.getChildren().isEmpty()) {
            throw LayoutCompilationException.unsupported(
                    referrerSource, line, "Element <include> must not contain child elements.");
        }
        String targetLayoutName = null;
        XmlAttribute includeId = null;
        XmlAttribute includeVisibility = null;
        final Map<String, XmlAttribute> includeLayoutAttrs = new LinkedHashMap<>();

        for (final XmlAttribute attr : includeElement.getAttributes()) {
            final String ns = attr.getNamespaceUri();
            final String local = attr.getLocalName();
            if (AndroidAttributeTables.TOOLS_NS.equals(ns)) {
                continue;
            }
            if (ns.isEmpty()) {
                if ("layout".equals(local)) {
                    targetLayoutName = parseIncludeLayoutRef(attr.getValue(), referrerSource, line);
                    continue;
                }
                throw AndroidAttributeTables.unsupportedAttr(attr, "include", referrerSource, line);
            }
            if (!AndroidAttributeTables.ANDROID_NS.equals(ns)) {
                throw AndroidAttributeTables.unsupportedAttr(attr, "include", referrerSource, line);
            }
            if ("theme".equals(local)) {
                throw LayoutCompilationException.unsupported(
                        referrerSource,
                        line,
                        "Unsupported attribute 'android:theme' on <include>.");
            }
            if ("id".equals(local)) {
                includeId = attr;
                continue;
            }
            if ("visibility".equals(local)) {
                includeVisibility = attr;
                continue;
            }
            if (local.startsWith("layout_")) {
                AndroidAttributeTables.validateIncludeLayoutAttrAllowed(
                        attr, parentKind, referrerSource, line);
                includeLayoutAttrs.put(local, attr);
                continue;
            }
            throw AndroidAttributeTables.unsupportedAttr(attr, "include", referrerSource, line);
        }

        if (targetLayoutName == null) {
            throw LayoutCompilationException.unsupported(
                    referrerSource,
                    line,
                    "Element <include> is missing required layout=\"@layout/...\" attribute.");
        }
        if (!includeLayoutAttrs.isEmpty()
                && (!includeLayoutAttrs.containsKey("layout_width")
                        || !includeLayoutAttrs.containsKey("layout_height"))) {
            throw LayoutCompilationException.unsupported(
                    referrerSource,
                    line,
                    "Element <include> with android:layout_* overrides must specify both"
                            + " android:layout_width and android:layout_height.");
        }

        if (includeStack.contains(targetLayoutName)) {
            final StringBuilder chain = new StringBuilder();
            for (final String entry : includeStack) {
                chain.append(entry).append(" -> ");
            }
            chain.append(targetLayoutName);
            throw LayoutCompilationException.xmlError(
                    referrerSource, line, "Cyclic <include> detected: " + chain + ".", null);
        }
        if (includeStack.size() - 1 >= AndroidAttributeTables.MAX_INCLUDE_DEPTH) {
            throw LayoutCompilationException.unsupported(
                    referrerSource,
                    line,
                    "Maximum <include> nesting depth ("
                            + AndroidAttributeTables.MAX_INCLUDE_DEPTH
                            + ") exceeded while including '@layout/"
                            + targetLayoutName
                            + "'.");
        }
        if (includeResolver == null) {
            throw LayoutCompilationException.unsupported(
                    referrerSource,
                    line,
                    "Included layout '@layout/"
                            + targetLayoutName
                            + "' could not be resolved (no include resolver configured).");
        }
        final ResolvedInclude included =
                includeResolver.resolve(targetLayoutName, referrerSource, line);
        if (included == null || included.root == null) {
            throw LayoutCompilationException.unsupported(
                    referrerSource,
                    line,
                    "Included layout '@layout/"
                            + targetLayoutName
                            + "' was not found (expected res/layout/"
                            + targetLayoutName
                            + ".xml).");
        }

        final XmlElement includedRoot = included.root;
        final String includedSource =
                included.sourceName != null && !included.sourceName.isEmpty()
                        ? included.sourceName
                        : targetLayoutName + ".xml";

        includeStack.add(targetLayoutName);
        try {
            if ("merge".equals(includedRoot.getTag())) {
                if (includeId != null
                        || includeVisibility != null
                        || !includeLayoutAttrs.isEmpty()) {
                    throw LayoutCompilationException.unsupported(
                            referrerSource,
                            line,
                            "Element <include> targeting <merge> layout '"
                                    + targetLayoutName
                                    + "' must not specify android:id, android:visibility, or"
                                    + " android:layout_* attributes.");
                }
                for (final XmlAttribute mergeAttr : includedRoot.getAttributes()) {
                    if (!AndroidAttributeTables.TOOLS_NS.equals(mergeAttr.getNamespaceUri())) {
                        throw LayoutCompilationException.unsupported(
                                includedSource,
                                includedRoot.getLineNumber(),
                                "Unsupported attribute '"
                                        + mergeAttr.getQualifiedName()
                                        + "' on <merge>.");
                    }
                }
                final List<ExpandedElement> inlined =
                        new ArrayList<>(includedRoot.getChildren().size());
                for (final XmlElement mergeChild : includedRoot.getChildren()) {
                    if ("include".equals(mergeChild.getTag())) {
                        inlined.addAll(
                                expandInclude(
                                        mergeChild,
                                        includedSource,
                                        parentKind,
                                        includeStack,
                                        includeResolver));
                    } else {
                        inlined.add(
                                expandElement(
                                        mergeChild,
                                        includedSource,
                                        null,
                                        false,
                                        includeStack,
                                        includeResolver));
                    }
                }
                return inlined;
            }

            if ("include".equals(includedRoot.getTag())) {
                throw LayoutCompilationException.unsupported(
                        includedSource,
                        includedRoot.getLineNumber(),
                        "Unsupported layout element <include> at root of included layout '"
                                + targetLayoutName
                                + "'.");
            }

            final boolean overrideLayoutParams = !includeLayoutAttrs.isEmpty();
            final List<XmlAttribute> mergedAttrs =
                    new ArrayList<>(
                            includedRoot.getAttributes().size() + includeLayoutAttrs.size() + 2);
            for (final XmlAttribute attr : includedRoot.getAttributes()) {
                final String attrNs = attr.getNamespaceUri();
                final String attrLocal = attr.getLocalName();
                if (AndroidAttributeTables.ANDROID_NS.equals(attrNs)) {
                    if (overrideLayoutParams && attrLocal.startsWith("layout_")) {
                        continue;
                    }
                    if (includeId != null && "id".equals(attrLocal)) {
                        continue;
                    }
                    if (includeVisibility != null && "visibility".equals(attrLocal)) {
                        continue;
                    }
                }
                mergedAttrs.add(attr);
            }
            if (includeId != null) {
                mergedAttrs.add(includeId);
            }
            if (includeVisibility != null) {
                mergedAttrs.add(includeVisibility);
            }
            if (overrideLayoutParams) {
                mergedAttrs.addAll(includeLayoutAttrs.values());
            }

            return Collections.singletonList(
                    expandElement(
                            includedRoot,
                            includedSource,
                            mergedAttrs,
                            overrideLayoutParams,
                            includeStack,
                            includeResolver));
        } finally {
            includeStack.remove(targetLayoutName);
        }
    }

    private static String parseIncludeLayoutRef(
            final String rawValue, final String sourceName, final int line) {
        final String value = rawValue.trim();
        if (value.startsWith("@android:layout/")) {
            throw LayoutCompilationException.unsupported(
                    sourceName,
                    line,
                    "Unsupported framework layout reference '" + rawValue + "' on <include>.");
        }
        if (!value.startsWith("@layout/")) {
            throw LayoutCompilationException.unsupported(
                    sourceName, line, "Unsupported value '" + rawValue + "' for layout.");
        }
        final String name = value.substring(8);
        if (!Identifiers.isValidLayoutName(name)) {
            throw LayoutCompilationException.unsupported(
                    sourceName, line, "Unsupported value '" + rawValue + "' for layout.");
        }
        return name;
    }
}
