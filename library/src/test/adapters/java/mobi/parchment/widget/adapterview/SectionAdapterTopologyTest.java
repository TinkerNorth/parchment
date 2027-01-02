// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import android.view.View;
import android.view.ViewGroup;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class SectionAdapterTopologyTest {
    private final SectionAdapter mFirst = new SectionAdapter(2, false);
    private final SectionAdapter mSecond = new SectionAdapter(2, false);
    private final SectionAdapter mRoot = new SectionAdapter(5, false);
    private final VirtualRows mLeaf = new VirtualRows(4);
    private final Changes mChanges = new Changes();

    @Test
    public void overlappingSubtreesAreRejectedBeforeRegisteringAnotherObserver() {
        mFirst.insertSection(0, mLeaf);
        mSecond.insertSection(0, mLeaf);
        mRoot.insertSection(0, mFirst);
        mRoot.registerDataSetObserver(mChanges);
        assertThatIllegalArgumentException().isThrownBy(this::installSecond);
        mLeaf.notifyItemRangeChanged(0, 1, null);
        assertThat(mRoot.getCount()).isEqualTo(4);
        assertThat(mChanges.mGranular).isEqualTo(1);
    }

    @Test
    public void mutatingAnInstalledDescendantChecksItsWholeTree() {
        mRoot.insertSection(0, mFirst);
        installSecond();
        mFirst.insertSection(0, mLeaf);
        assertThatIllegalArgumentException().isThrownBy(this::addLeafToSecond);
        assertThat(mRoot.getCount()).isEqualTo(4);
        mFirst.removeSection(0);
        addLeafToSecond();
        assertThat(mRoot.getCount()).isEqualTo(4);
    }

    @Test
    public void removedCompositeCanBeInstalledInAnotherParent() {
        mFirst.insertSection(0, mLeaf);
        mRoot.insertSection(0, mFirst);
        assertThatIllegalArgumentException().isThrownBy(this::reuseFirst);
        mRoot.removeSection(0);
        reuseFirst();
        assertThat(mSecond.getCount()).isEqualTo(4);
        assertThat(mRoot.getCount()).isZero();
    }

    @Test
    public void oversizedInsertionLeavesSectionsTypeCapacityAndObserversIntact() {
        mRoot.insertSection(0, new VirtualRows(Integer.MAX_VALUE));
        mRoot.registerDataSetObserver(mChanges);
        assertThatIllegalArgumentException().isThrownBy(this::insertLeaf);
        assertThat(mRoot.getCount()).isEqualTo(Integer.MAX_VALUE);
        assertThat(mRoot.getItemId(Integer.MAX_VALUE - 1)).isEqualTo(Integer.MAX_VALUE - 1L);
        assertThat(mChanges.mGranular).isZero();
        mRoot.removeSection(0);
        insertLeaf();
        assertThat(mRoot.getCount()).isEqualTo(4);
    }

    @Test
    public void insertionIntoNestedSectionsChecksTheRootCount() {
        mRoot.insertSection(0, new VirtualRows(Integer.MAX_VALUE));
        installSecond();
        assertThatIllegalArgumentException().isThrownBy(this::addLeafToSecond);
        assertThat(mSecond.getCount()).isZero();
        assertThat(mRoot.getCount()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    public void childGrowingPastTheLimitRejectsTheEditAndRecoversWithAFullRefresh() {
        mRoot.insertSection(0, new VirtualRows(Integer.MAX_VALUE - 4));
        insertLeaf();
        mRoot.registerDataSetObserver(mChanges);
        assertThatIllegalStateException().isThrownBy(this::growLeaf);
        assertThatIllegalStateException().isThrownBy(mRoot::getCount);
        assertThat(mChanges.mGranular).isZero();
        mLeaf.mCount = 3;
        mLeaf.notifyItemRangeRemoved(3, 2);
        assertThat(mRoot.getCount()).isEqualTo(Integer.MAX_VALUE - 1);
        assertThat(mChanges.mFull).isEqualTo(1);
        assertThat(mChanges.mGranular).isZero();
    }

    @Test
    public void removingAnOversizedChildRepairsTheTreeAndRefreshesObservers() {
        mRoot.insertSection(0, new VirtualRows(Integer.MAX_VALUE - 4));
        insertLeaf();
        mRoot.registerDataSetObserver(mChanges);
        assertThatIllegalStateException().isThrownBy(this::growLeaf);
        mRoot.removeSection(1);
        assertThat(mChanges.mFull).isEqualTo(1);
        assertThat(mRoot.getCount()).isEqualTo(Integer.MAX_VALUE - 4);
    }

    @Test
    public void observingAfterDetachedOverflowDoesNotPartiallyAttachTheTree() {
        mRoot.insertSection(0, mSecond);
        mSecond.insertSection(0, new VirtualRows(Integer.MAX_VALUE - 4));
        addLeafToSecond();
        mLeaf.mCount = 5;
        assertThatIllegalStateException().isThrownBy(this::observeRoot);
        mLeaf.mCount = 4;
        observeRoot();
        mLeaf.notifyItemRangeChanged(0, 1, null);
        assertThat(mChanges.mGranular).isEqualTo(1);
    }

    @Test
    public void nestedOverflowIsVisibleAtRootAndRemovingTheSubtreeRecovers() {
        mFirst.insertSection(0, new VirtualRows(Integer.MAX_VALUE - 4));
        mFirst.insertSection(1, mLeaf);
        mRoot.insertSection(0, mFirst);
        observeRoot();
        assertThat(mRoot.getCount()).isEqualTo(Integer.MAX_VALUE);
        assertThatIllegalStateException().isThrownBy(this::growLeaf);
        assertThatIllegalStateException().isThrownBy(mRoot::getCount);
        mRoot.removeSection(0);
        assertThat(mRoot.getCount()).isZero();
        assertThat(mChanges.mFull).isOne();
        assertThat(mChanges.mGranular).isZero();
    }

    private void observeRoot() {
        mRoot.registerDataSetObserver(mChanges);
    }

    private void growLeaf() {
        mLeaf.mCount = 5;
        mLeaf.notifyItemRangeInserted(4, 1);
    }

    private void installSecond() {
        mRoot.insertSection(mRoot.getCount() == 0 ? 0 : 1, mSecond);
    }

    private void insertLeaf() {
        mRoot.insertSection(mRoot.getCount() == 0 ? 0 : 1, mLeaf);
    }

    private void addLeafToSecond() {
        mSecond.insertSection(0, mLeaf);
    }

    private void reuseFirst() {
        mSecond.insertSection(0, mFirst);
    }

    private static final class Changes extends ItemUpdateObserver {
        private int mGranular;
        private int mFull;

        @Override
        public void onChanged() {
            mFull++;
        }

        @Override
        void onItemsUpdated(final AdapterUpdate update) {
            mGranular++;
        }
    }

    private static final class VirtualRows extends IncrementalAdapter {
        private int mCount;

        private VirtualRows(final int count) {
            mCount = count;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            throw new AssertionError("Counting virtual rows must not bind a view");
        }
    }
}
