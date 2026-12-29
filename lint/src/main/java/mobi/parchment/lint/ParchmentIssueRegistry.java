// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import com.android.tools.lint.client.api.IssueRegistry;
import com.android.tools.lint.client.api.Vendor;
import com.android.tools.lint.detector.api.ApiKt;
import com.android.tools.lint.detector.api.Issue;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Android Lint issue registry embedded into Parchment AARs via {@code lintPublish}. */
public final class ParchmentIssueRegistry extends IssueRegistry {

    private static final int MIN_LINT_API = 14;

    private static final List<Issue> ISSUES =
            Collections.unmodifiableList(
                    Arrays.asList(
                            ParchmentUnrememberedAdapterDetector.ISSUE,
                            ParchmentUnrememberedStateDetector.ISSUE,
                            ParchmentConstantShelfIdDetector.ISSUE,
                            ParchmentMutatedPatternDefinitionDetector.ISSUE,
                            ParchmentUnclosedAdpfSinkDetector.ISSUE,
                            ParchmentDuplicateHostControllerDetector.ISSUE,
                            ParchmentMissingStableKeyDetector.ISSUE,
                            ParchmentTvBlocksDescendantsDetector.ISSUE));

    private static final Vendor VENDOR =
            new Vendor(
                    "Parchment",
                    "mobi.parchment:parchment",
                    "https://github.com/TinkerNorth/parchment/issues",
                    "https://github.com/TinkerNorth/parchment");

    @Override
    public List<Issue> getIssues() {
        return ISSUES;
    }

    @Override
    public int getApi() {
        return ApiKt.CURRENT_API;
    }

    @Override
    public int getMinApi() {
        return MIN_LINT_API;
    }

    @Override
    public Vendor getVendor() {
        return VENDOR;
    }
}
