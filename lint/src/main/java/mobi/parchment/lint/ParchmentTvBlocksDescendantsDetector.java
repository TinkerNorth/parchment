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
import com.intellij.psi.PsiType;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UClass;
import org.jetbrains.uast.UElement;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.UQualifiedReferenceExpression;
import org.jetbrains.uast.UReferenceExpression;
import org.jetbrains.uast.UastUtils;
import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Flags {@code android:descendantFocusability="blocksDescendants"} or {@code
 * setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)} on Parchment collections in
 * Leanback / Android TV apps, where blocking descendant focus breaks D-pad navigation into tiles.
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

    private static final Set<String> PARCHMENT_COLLECTION_FQCNS =
            Collections.unmodifiableSet(
                    new HashSet<String>(
                            Arrays.asList(
                                    "mobi.parchment.widget.adapterview.AbstractAdapterView",
                                    "mobi.parchment.widget.adapterview.listview.ListView",
                                    "mobi.parchment.widget.adapterview.gridview.GridView",
                                    "mobi.parchment.widget.adapterview.gridpatternview"
                                            + ".GridPatternView",
                                    "mobi.parchment.widget.adapterview.masonrygridview"
                                            + ".MasonryGridView",
                                    "mobi.parchment.widget.adapterview.justifiedgridview"
                                            + ".JustifiedGridView",
                                    "mobi.parchment.widget.adapterview.MaskedCarouselView")));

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
        if (owner == null || !PARCHMENT_COLLECTION_FQCNS.contains(owner.getTagName())) {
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
        return Collections.<Class<? extends UElement>>singletonList(UCallExpression.class);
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

    private static boolean isParchmentCollectionReceiver(
            final UExpression receiver, final PsiType receiverType, final UElement site) {
        if (receiverType != null) {
            return ParchmentLintSupport.isTypeAssignableTo(
                    receiverType, PARCHMENT_COLLECTION_FQCNS);
        }
        if (receiver != null) {
            final PsiType exprType = receiver.getExpressionType();
            return exprType != null
                    && ParchmentLintSupport.isTypeAssignableTo(
                            exprType, PARCHMENT_COLLECTION_FQCNS);
        }
        final UClass enclosing = UastUtils.getParentOfType(site, UClass.class, false);
        if (enclosing != null) {
            final PsiClass javaPsi = enclosing.getJavaPsi();
            return ParchmentLintSupport.isClassOrSuperInSet(javaPsi, PARCHMENT_COLLECTION_FQCNS);
        }
        return false;
    }

    private static boolean isFocusBlockDescendantsValue(
            final JavaContext context, final UExpression rawExpr) {
        final UExpression expr = ParchmentLintSupport.unwrapArgument(rawExpr);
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
                    ParchmentLintSupport.simpleReferenceName(leaf));
        }
        return false;
    }

    private final class TvBlocksDescendantsHandler extends UElementHandler {
        private final JavaContext mContext;

        TvBlocksDescendantsHandler(final JavaContext context) {
            mContext = context;
        }

        @Override
        public void visitCallExpression(final UCallExpression node) {
            if (!METHOD_SET_DESCENDANT_FOCUSABILITY.equals(ParchmentLintSupport.callName(node))) {
                return;
            }
            final List<UExpression> args = node.getValueArguments();
            if (args.size() != 1) {
                return;
            }
            if (!isFocusBlockDescendantsValue(mContext, args.get(0))) {
                return;
            }
            if (!isParchmentCollectionReceiver(node.getReceiver(), node.getReceiverType(), node)) {
                return;
            }
            final Incident incident =
                    new Incident(
                            ISSUE,
                            node,
                            mContext.getLocation(node),
                            "Do not call setDescendantFocusability(ViewGroup"
                                    + ".FOCUS_BLOCK_DESCENDANTS) on a Parchment collection in an"
                                    + " Android TV / Leanback app; it blocks D-pad focus from"
                                    + " entering tiles.");
            mContext.report(incident, map());
        }
    }
}
