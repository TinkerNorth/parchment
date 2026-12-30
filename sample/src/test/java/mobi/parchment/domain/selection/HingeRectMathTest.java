// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.domain.selection;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.Test;

public final class HingeRectMathTest {
    @Test
    public void centerHingePreservesUsableSpaceOnBothSides() {
        final HingeRectMath full = HingeRectMath.center(400, 300, 24);
        assertThat(full.mLeft).isEqualTo(188);
        assertThat(full.mRight).isEqualTo(212);
        final HingeRectMath capped = HingeRectMath.center(400, 300, 500);
        assertThat(capped.mLeft).isEqualTo(150);
        assertThat(capped.mRight).isEqualTo(250);
        final HingeRectMath narrow = HingeRectMath.center(3, 1, 0);
        assertThat(narrow.mLeft).isEqualTo(1);
        assertThat(narrow.mRight).isEqualTo(2);
    }

    @Test
    public void insufficientBoundsHaveNoHinge() {
        assertThat(HingeRectMath.center(2, 20, 1)).isNull();
        assertThat(HingeRectMath.center(50, 0, 1)).isNull();
    }
}
