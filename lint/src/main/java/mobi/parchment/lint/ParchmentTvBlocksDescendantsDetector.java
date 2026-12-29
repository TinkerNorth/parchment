// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import com.android.SdkConstants;
import com.android.resources.ResourceFolderType;
import com.android.tools.lint.client.api.UElementHandler;
import com.android.tools.lint.detector.api.Category;
import com.android.tools.lint.detector.api.ConstantEvaluator;
import com.android.tools.lint.detector.api.Context;
import com.android.tools.lint.detector.api.Detector;
import com.android.tools.lint.detector.api.Implementation;
import com.android.tools.lint.detector.api.Incident;
import com.android.tools.lint.detector.api.Issue;
import com.android.tools.lint.detector.api.JavaContext;
import com.android.tools.lint.detector.api.LintMap;
import com.android.tools.lint.detector.api.Project;
import com.android.tools.lint.detector.api.Scope;
import com.android.tools.lint.detector.api.Severity;
import com.android.tools.lint.detector.api.SourceCodeScanner;
import com.android.tools.lint.detector.api.XmlContext;
import com.android.tools.lint.detector.api.XmlScanner;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import mobi.parchment.lint.UastCallAndSetterResolver.PropertySetterMatch;
import org.jetbrains.uast.UBinaryExpression;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.UQualifiedReferenceExpression;
import org.jetbrains.uast.UReferenceExpression;
import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Flags {@code android:descendantFocusability="blocksDescendants"} or {@code
 * setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)} (including Kotlin property
 * assignments and {@code apply}/{@code with}/{@code run} scope blocks) on Parchment collections and
 * parallax stages ({@code ParallaxView}, {@code RecyclerParallaxView}) in Leanback / Android TV
 * apps, where blocking descendant focus breaks D-pad navigation into tiles.
 */
public final class ParchmentTvBlocksDescendantsDetector extends Detector
        implements XmlScanner, SourceCodeScanner {

    public static final Issue ISSUE =
            Issue.create(
                    "ParchmentTvBlocksDescendants",
                    "Parchment collection blocks descendant focus in an Android TV / Leanback app",
                    "Setting android:descendantFocusability=\"blocksDescendants\" or"
                            + " setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS) on a"
                            + " Parchment collection prevents D-pad focus from entering tile views"
                            + " on Android TV / Google TV. Use afterDescendants or"
                            + " beforeDescendants instead.",
                    Category.CORRECTNESS,
                    8,
                    Severity.ERROR,
                    new Implementation(
                            ParchmentTvBlocksDescendantsDetector.class,
                            EnumSet.of(Scope.RESOURCE_FILE, Scope.JAVA_FILE)));

    private static final String LEANBACK_FEATURE = "android.software.leanback";
    private static final String ATTR_DESCENDANT_FOCUSABILITY = "descendantFocusability";
    private static final String VALUE_BLOCKS_DESCENDANTS = "blocksDescendants";
    private static final String METHOD_SET_DESCENDANT_FOCUSABILITY = "setDescendantFocusability";
    private static final String CONST_FOCUS_BLOCK_DESCENDANTS = "FOCUS_BLOCK_DESCENDANTS";
    private static final int FOCUS_BLOCK_DESCENDANTS_VALUE = 0x60000;

    @Override
    public boolean appliesTo(final ResourceFolderType folderType) {
        return folderType == ResourceFolderType.LAYOUT;
    }

    @Override
    public Collection<String> getApplicableAttributes() {
        return Collections.singletonList(ATTR_DESCENDANT_FOCUSABILITY);
    }

    @Override
    public void visitAttribute(final XmlContext context, final Attr attribute) {
        if (!SdkConstants.ANDROID_URI.equals(attribute.getNamespaceURI())) {
            return;
        }
        if (!VALUE_BLOCKS_DESCENDANTS.equals(attribute.getValue())) {
            return;
        }
        final Element owner = attribute.getOwnerElement();
        if (owner == null
                || !ParchmentSymbolCatalog.PARCHMENT_COLLECTION_FQCNS.contains(
                        owner.getTagName())) {
            return;
        }
        final Incident incident =
                new Incident(
                        ISSUE,
                        attribute,
                        context.getLocation(attribute),
                        "Do not set android:descendantFocusability=\"blocksDescendants\" on "
                                + owner.getTagName()
                                + " in an Android TV / Leanback app; it blocks D-pad focus from"
                                + " entering tiles.");
        context.report(incident, map());
    }

    @Override
    public List<Class<? extends UElement>> getApplicableUastTypes() {
        return Arrays.<Class<? extends UElement>>asList(
                UCallExpression.class, UBinaryExpression.class);
    }

    @Override
    public UElementHandler createUastHandler(final JavaContext context) {
        return new TvBlocksDescendantsHandler(context);
    }

    @Override
    public boolean filterIncident(
            final Context context, final Incident incident, final LintMap map) {
        return hasLeanbackFeature(context);
    }

    private static boolean hasLeanbackFeature(final Context context) {
        final Project mainProject = context.getMainProject();
        if (manifestDeclaresLeanback(mainProject.getMergedManifest())) {
            return true;
        }
        final Project project = context.getProject();
        return project != mainProject && manifestDeclaresLeanback(project.getMergedManifest());
    }

    private static boolean manifestDeclaresLeanback(final Document manifest) {
        if (manifest == null) {
            return false;
        }
        final Element root = manifest.getDocumentElement();
        if (root == null) {
            return false;
        }
        final NodeList features = root.getElementsByTagName(SdkConstants.TAG_USES_FEATURE);
        for (int i = 0; i < features.getLength(); i++) {
            final Node node = features.item(i);
            if (!(node instanceof Element)) {
                continue;
            }
            final Element feature = (Element) node;
            final String name =
                    feature.getAttributeNS(SdkConstants.ANDROID_URI, SdkConstants.ATTR_NAME);
            if (LEANBACK_FEATURE.equals(name)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isParchmentCollectionReceiver(final PropertySetterMatch match) {
        // Strictly match by FQCN (never simple names) so android.widget.ListView / GridView
        // never false-positive.
        if (match.receiverType != null) {
            return UastComposeAndSymbolSupport.isTypeAssignableTo(
                    match.receiverType, ParchmentSymbolCatalog.PARCHMENT_COLLECTION_FQCNS);
        }
        return match.fallbackClass != null
                && UastComposeAndSymbolSupport.isClassOrSuperInSet(
                        match.fallbackClass, ParchmentSymbolCatalog.PARCHMENT_COLLECTION_FQCNS);
    }

    private static boolean isFocusBlockDescendantsValue(
            final JavaContext context, final UExpression rawExpr) {
        final UExpression expr = UastCallAndSetterResolver.unwrapArgument(rawExpr);
        if (expr == null) {
            return false;
        }
        final Object evaluated = ConstantEvaluator.evaluate(context, expr);
        if (evaluated instanceof Integer
                && ((Integer) evaluated).intValue() == FOCUS_BLOCK_DESCENDANTS_VALUE) {
            return true;
        }
        UExpression leaf = expr;
        if (expr instanceof UQualifiedReferenceExpression) {
            leaf = ((UQualifiedReferenceExpression) expr).getSelector();
        }
        if (leaf instanceof UReferenceExpression) {
            final UReferenceExpression ref = (UReferenceExpression) leaf;
            final PsiElement resolved = ref.resolve();
            if (resolved instanceof PsiField) {
                final PsiField field = (PsiField) resolved;
                if (CONST_FOCUS_BLOCK_DESCENDANTS.equals(field.getName())) {
                    final PsiClass owner = field.getContainingClass();
                    final String ownerFqn = owner != null ? owner.getQualifiedName() : null;
                    return ownerFqn == null || "android.view.ViewGroup".equals(ownerFqn);
                }
                return false;
            }
            return CONST_FOCUS_BLOCK_DESCENDANTS.equals(
                    UastComposeAndSymbolSupport.simpleReferenceName(leaf));
        }
        return false;
    }

    private final class TvBlocksDescendantsHandler extends UElementHandler {
        private final JavaContext mContext;
        private final Set<PsiElement> mReportedAnchors = new HashSet<PsiElement>();

        TvBlocksDescendantsHandler(final JavaContext context) {
            mContext = context;
        }

        @Override
        public void visitCallExpression(final UCallExpression node) {
            final PropertySetterMatch match =
                    UastCallAndSetterResolver.matchSetterCall(
                            node, METHOD_SET_DESCENDANT_FOCUSABILITY);
            if (match != null) {
                reportIfBlocked(match);
            }
        }

        @Override
        public void visitBinaryExpression(final UBinaryExpression node) {
            final PropertySetterMatch match =
                    UastCallAndSetterResolver.matchPropertyAssignment(
                            node, ATTR_DESCENDANT_FOCUSABILITY, METHOD_SET_DESCENDANT_FOCUSABILITY);
            if (match != null) {
                reportIfBlocked(match);
            }
        }

        private void reportIfBlocked(final PropertySetterMatch match) {
            if (!isFocusBlockDescendantsValue(mContext, match.valueExpression)) {
                return;
            }
            if (!isParchmentCollectionReceiver(match)) {
                return;
            }
            final PsiElement canonicalAnchor =
                    UastComposeAndSymbolSupport.canonicalPsiElement(match.dedupeAnchor);
            if (canonicalAnchor != null && !mReportedAnchors.add(canonicalAnchor)) {
                return;
            }
            final Incident incident =
                    new Incident(
                            ISSUE,
                            match.reportNode,
                            mContext.getLocation(match.reportNode),
                            "Do not call setDescendantFocusability(ViewGroup"
                                    + ".FOCUS_BLOCK_DESCENDANTS) on a Parchment collection in an"
                                    + " Android TV / Leanback app; it blocks D-pad focus from"
                                    + " entering tiles.");
            mContext.report(incident, map());
        }
    }
}
