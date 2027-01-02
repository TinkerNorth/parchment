// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.Test;

public final class BindingGenerationTest {

    @Test
    public void ghostRemapThatStartsAnotherUpdateReturnsTheOuterGeneration() {
        final AdapterViewManager recycler = new AdapterViewManager();
        recycler.boundCacheForTest().recordEviction(1);
        final int before = recycler.bindingGeneration();
        final int outer = recycler.updateBoundViews(new NestedUpdate(recycler));

        assertThat(outer).isEqualTo(before + 1);
        assertThat(recycler.bindingGeneration()).isEqualTo(before + 2);
        assertThat(recycler.bindingToken().isCurrent()).isTrue();
    }

    private static final class NestedUpdate implements AdapterUpdate {
        private final AdapterViewManager mRecycler;

        NestedUpdate(final AdapterViewManager recycler) {
            mRecycler = recycler;
        }

        @Override
        public boolean changesStructure() {
            return false;
        }

        @Override
        public int mapPosition(final int previous) {
            final AdapterViewManager.BindingGeneration token = mRecycler.bindingToken();
            assertThat(token.isCurrent()).isTrue();
            mRecycler.updateBoundViews(new RangeUpdate(RangeUpdate.Kind.INSERT, 2, 1, 0, null));
            assertThat(token.isCurrent()).isFalse();
            return previous;
        }

        @Override
        public Object payloadAt(final int position) {
            return UNCHANGED;
        }
    }
}
