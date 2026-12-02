// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.view.View;
import java.util.AbstractMap;
import java.util.Collections;
import java.util.Set;
import org.junit.Test;

public final class SelectionWindowTest {
    @Test
    public void anUnselectedWindowDoesNotTraverseAttachedPositions() {
        final SelectedPositionManager selection = new SelectedPositionManager(null);
        final CountingPositions positions = new CountingPositions();
        selection.onViewsDrawn(positions);
        assertThat(positions.mVisits).isZero();

        selection.setSelectedPosition(1);
        selection.onViewsDrawn(positions);
        assertThat(positions.mVisits).isPositive();
        selection.setSelectNothing();
        positions.mVisits = 0;
        selection.onViewsDrawn(positions);
        assertThat(positions.mVisits).isZero();
    }

    private static final class CountingPositions extends AbstractMap<View, Integer> {
        private int mVisits;

        @Override
        public Set<Entry<View, Integer>> entrySet() {
            mVisits++;
            return Collections.emptySet();
        }
    }
}
