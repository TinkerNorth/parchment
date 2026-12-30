// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade;

import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;

final class PredictiveProbe {
    private PredictiveProbe() {}

    static void verify(final PatternLayoutManager manager) {
        JavaContractProbe.check(
                manager.supportsPredictiveItemAnimations(),
                "Expected predictive layout after committing the pattern");
        manager.scrollToPosition(1);
        JavaContractProbe.check(
                !manager.supportsPredictiveItemAnimations(),
                "Pending scroll must suspend predictive layout");
    }
}
