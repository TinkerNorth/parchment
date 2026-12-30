// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.data;

import mobi.parchment.sample.R;

public enum Guide {
    COMPOSE(
            R.string.guide_compose,
            R.string.guide_compose_detail,
            R.string.guide_compose_body,
            "examples/compose/README.md",
            "./gradlew -p examples/compose connectedDebugAndroidTest"),
    PAGING(
            R.string.guide_paging,
            R.string.guide_paging_detail,
            R.string.guide_paging_body,
            "recyclerview/README.md#page-remote-data-with-placeholders",
            "./gradlew :recyclerview:testDebugUnitTest --tests '*PagingBridgeTest'"),
    FRAGMENTS(
            R.string.guide_fragments,
            R.string.guide_fragments_detail,
            R.string.guide_fragments_body,
            "docs/USAGE.md#fragment-pages-and-tabs",
            null),
    TESTS(
            R.string.guide_tests,
            R.string.guide_tests_detail,
            R.string.guide_tests_body,
            "docs/TESTING.md",
            null),
    BUILD(
            R.string.guide_build,
            R.string.guide_build_detail,
            R.string.guide_build_body,
            "README.md#installation",
            "./gradlew :sample:installDebug");

    public final int mTitle;
    public final int mDetail;
    public final int mBody;
    public final String mSource;
    public final String mCommand;

    Guide(
            final int title,
            final int detail,
            final int body,
            final String source,
            final String command) {
        mTitle = title;
        mDetail = detail;
        mBody = body;
        mSource = source;
        mCommand = command;
    }

    public static Guide findByName(final String name) {
        if (name == null) {
            return null;
        }
        for (final Guide guide : values()) {
            final String guideName = guide.name();
            if (guideName.equals(name)) {
                return guide;
            }
        }
        return null;
    }
}
