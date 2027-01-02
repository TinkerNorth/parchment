// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.listview;

import static org.assertj.core.api.Assertions.assertThat;

import android.widget.FrameLayout;
import androidx.test.core.app.ApplicationProvider;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.LayoutManagerAttributes;
import mobi.parchment.widget.adapterview.SnapPosition;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class ItemExtentLimitTest {
    private static final int LIMIT = ItemExtentIndex.MAX_MATERIALIZED_ROWS;
    private static final long END = 40L * LIMIT;
    private int mReads;

    @Test
    public void aCircularListNeedsTheWholePeriodAndReadsItOnlyOnce() {
        final ItemExtentIndex tooLong = index(LIMIT + 1, true);
        assertThat(tooLong.start(1)).isEqualTo(-1);
        assertThat(tooLong.find(1)).isEqualTo(-1);
        assertThat(mReads).isZero();

        final ItemExtentIndex exact = index(LIMIT, true);
        assertThat(exact.hasFastTotalExtent()).isFalse();
        assertThat(mReads).isZero();
        assertThat(exact.start(LIMIT)).isEqualTo(END);
        assertThat(mReads).isEqualTo(LIMIT);
        assertThat(exact.hasFastTotalExtent()).isTrue();
        assertThat(exact.find(END)).isEqualTo(LIMIT - 1);
        assertThat(exact.start(LIMIT)).isEqualTo(END);
        assertThat(mReads).isEqualTo(LIMIT);
    }

    @Test
    public void aFiniteListKeepsItsKnownPrefixAfterARequestOneRowPastTheLimit() {
        final ItemExtentIndex index = index(LIMIT + 1, false);
        assertThat(index.start(LIMIT + 1)).isEqualTo(-1);
        assertThat(mReads).isZero();
        assertThat(index.start(1)).isEqualTo(40L);
        assertThat(mReads).isOne();
        assertThat(index.find(END + 1)).isEqualTo(-1);
        assertThat(mReads).isEqualTo(LIMIT);
        assertThat(index.start(LIMIT)).isEqualTo(END);
        assertThat(index.find(END)).isEqualTo(LIMIT - 1);
        assertThat(index.hasFastTotalExtent()).isFalse();
        assertThat(mReads).isEqualTo(LIMIT);
    }

    @Test
    public void pendingScalarPatchesUpdateRemoveAndConsumeWithoutRescanDrift() {
        final ItemExtentIndex index = index(10, false);
        // Materialize row 0 only (step = 32 + 8 = 40), then record unmaterialized patches at 3 & 4.
        assertThat(index.start(1)).isEqualTo(40L);
        index.observeDrawn(3, 52);
        index.observeDrawn(3, 52);
        index.observeDrawn(3, 62);
        index.observeDrawn(4, 72);
        // Reverting row 4 back to reported extent (32) removes its pending patch.
        index.observeDrawn(4, 32);
        // Materializing through row 5 consumes patched row 3 (62 + 8 = 70) and reported row 4 (40).
        assertThat(index.start(5)).isEqualTo(40L + 40L + 40L + 70L + 40L);
    }

    private ItemExtentIndex index(final int count, final boolean circular) {
        final FrameLayout host = new FrameLayout(ApplicationProvider.getApplicationContext());
        final LayoutManagerAttributes attributes =
                new LayoutManagerAttributes(
                        circular,
                        false,
                        false,
                        0,
                        SnapPosition.start,
                        false,
                        8,
                        false,
                        false,
                        true);
        final ListLayoutManager manager =
                new ListLayoutManager(host, null, new AdapterViewManager(), attributes);
        final ItemExtentProvider rows =
                (position, viewport, vertical) -> {
                    mReads++;
                    return 32;
                };
        final ItemExtentIndex index = new ItemExtentIndex(rows, count, manager, host);
        index.build();
        return index;
    }
}
