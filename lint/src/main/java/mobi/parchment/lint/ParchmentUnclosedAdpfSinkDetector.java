// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import com.android.tools.lint.client.api.UElementHandler;
import com.android.tools.lint.detector.api.Category;
import com.android.tools.lint.detector.api.Detector;
import com.android.tools.lint.detector.api.Implementation;
import com.android.tools.lint.detector.api.Issue;
import com.android.tools.lint.detector.api.JavaContext;
import com.android.tools.lint.detector.api.Scope;
import com.android.tools.lint.detector.api.Severity;
import com.android.tools.lint.detector.api.SourceCodeScanner;
import java.util.Collections;
import java.util.List;
import mobi.parchment.lint.SinkOriginResolver.SinkCreation;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UElement;

/**
 * Warns when {@code AdpfWorkloadHintSink.create()} is invoked without closing the sink in the
 * enclosing method, class lifecycle, {@code try}-with-resources / {@code use}, or {@code
 * DisposableEffect}.
 */
public final class ParchmentUnclosedAdpfSinkDetector extends Detector implements SourceCodeScanner {

    public static final Issue ISSUE =
            Issue.create(
                    "ParchmentUnclosedAdpfSink",
                    "AdpfWorkloadHintSink created without close()",
                    "AdpfWorkloadHintSink holds native ADPF PerformanceHint resources and must be"
                            + " closed via close() when the host view or screen is torn down (for"
                            + " example in onDestroy(), onDetachedFromWindow(), try-with-resources,"
                            + " Kotlin use { }, or DisposableEffect.onDispose).",
                    Category.CORRECTNESS,
                    7,
                    Severity.WARNING,
                    new Implementation(
                            ParchmentUnclosedAdpfSinkDetector.class, Scope.JAVA_FILE_SCOPE));

    @Override
    public List<Class<? extends UElement>> getApplicableUastTypes() {
        return Collections.<Class<? extends UElement>>singletonList(UCallExpression.class);
    }

    @Override
    public UElementHandler createUastHandler(final JavaContext context) {
        return new UnclosedAdpfSinkHandler(context);
    }

    private static final class UnclosedAdpfSinkHandler extends UElementHandler {
        private final JavaContext mContext;

        UnclosedAdpfSinkHandler(final JavaContext context) {
            mContext = context;
        }

        @Override
        public void visitCallExpression(final UCallExpression node) {
            if (!SinkOriginResolver.isAdpfCreateCall(node)) {
                return;
            }
            final SinkCreation creation = SinkOriginResolver.resolveCreation(node);
            if (SinkLifecycleAnalyzer.isProperlyHandled(creation)) {
                return;
            }
            mContext.report(
                    ISSUE,
                    node,
                    mContext.getLocation(node),
                    "AdpfWorkloadHintSink.create() should be paired with close() in the"
                            + " enclosing lifecycle or DisposableEffect.");
        }
    }
}
