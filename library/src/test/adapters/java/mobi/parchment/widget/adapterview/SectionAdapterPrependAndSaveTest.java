// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public final class SectionAdapterPrependAndSaveTest {

    private static final class SimpleIncrementalAdapter extends IncrementalAdapter {
        private final List<Long> mIds = new ArrayList<>();

        SimpleIncrementalAdapter(final int count, final long startId) {
            for (int i = 0; i < count; i++) {
                mIds.add(startId + i);
            }
        }

        void prepend(final int count, final long firstId) {
            for (int i = count - 1; i >= 0; i--) {
                mIds.add(0, firstId + i);
            }
            notifyItemRangeInserted(0, count);
        }

        void emitNullUpdate() {
            dispatchUpdate(null);
        }

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Object getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return mIds.get(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            return convertView != null ? convertView : new View(parent.getContext());
        }
    }

    private static final class RecordingObserver extends ItemUpdateObserver {
        AdapterUpdate mLastUpdate;
        int mChangedCount;

        @Override
        public void onChanged() {
            mChangedCount++;
        }

        @Override
        void onItemsUpdated(final AdapterUpdate update) {
            mLastUpdate = update;
        }
    }

    @Test
    public void sectionUpdateReportsPrependedStartBehindLeadingHeaderAndNestedSections() {
        final SimpleIncrementalAdapter header = new SimpleIncrementalAdapter(2, 1L);
        final SimpleIncrementalAdapter body = new SimpleIncrementalAdapter(5, 100L);
        final SimpleIncrementalAdapter nestedPrefix = new SimpleIncrementalAdapter(3, 500L);
        final SimpleIncrementalAdapter nestedBody = new SimpleIncrementalAdapter(4, 1000L);

        final SectionAdapter inner =
                new SectionAdapter(
                        4, SectionAdapter.StableIdMode.SHARED, SectionAdapter.ViewTypeMode.SHARED);
        inner.insertSection(0, nestedPrefix, 10);
        inner.insertSection(1, nestedBody, 11);

        final SectionAdapter outer =
                new SectionAdapter(
                        4, SectionAdapter.StableIdMode.SHARED, SectionAdapter.ViewTypeMode.SHARED);
        outer.insertSection(0, header, 1);
        outer.insertSection(1, body, 2);
        outer.insertSection(2, inner, 3);

        final RecordingObserver observer = new RecordingObserver();
        outer.registerDataSetObserver(observer);

        // Prepend at section 0 (mStart == 0): both prependedCount() and sectionPrependedCount()
        // match.
        header.prepend(2, 10L);
        assertNotNull(observer.mLastUpdate);
        assertEquals(2, observer.mLastUpdate.prependedCount());
        assertEquals(2, SectionAdapter.sectionPrependedCount(observer.mLastUpdate));
        assertEquals(0, SectionAdapter.prependedStart(observer.mLastUpdate));

        // Prepend at section 1 behind 4-item leading header:
        // prependedCount() remains 0 (preserving 3.1/3.2 contract), while prependedStart() == 4!
        body.prepend(3, 50L);
        assertNotNull(observer.mLastUpdate);
        assertEquals(0, observer.mLastUpdate.prependedCount());
        assertEquals(3, SectionAdapter.sectionPrependedCount(observer.mLastUpdate));
        assertEquals(4, SectionAdapter.prependedStart(observer.mLastUpdate));

        // Prepend inside nested SectionAdapter's second child (offset = 4 header + 8 body + 3
        // nestedPrefix = 15).
        nestedBody.prepend(2, 900L);
        assertNotNull(observer.mLastUpdate);
        assertEquals(0, observer.mLastUpdate.prependedCount());
        assertEquals(2, SectionAdapter.sectionPrependedCount(observer.mLastUpdate));
        assertEquals(15, SectionAdapter.prependedStart(observer.mLastUpdate));

        // Non-prepend update (middle insert) reports prependedStart == -1.
        body.notifyItemRangeInserted(2, 1);
        assertEquals(-1, SectionAdapter.prependedStart(observer.mLastUpdate));
        assertEquals(0, SectionAdapter.sectionPrependedCount(observer.mLastUpdate));
    }

    @Test
    public void nullChildUpdateSafelyFallsBackToOnChanged() {
        final SimpleIncrementalAdapter child = new SimpleIncrementalAdapter(3, 1L);
        final SectionAdapter composite =
                new SectionAdapter(
                        2, SectionAdapter.StableIdMode.SHARED, SectionAdapter.ViewTypeMode.SHARED);
        composite.insertSection(0, child, 1);

        final RecordingObserver observer = new RecordingObserver();
        composite.registerDataSetObserver(observer);

        child.emitNullUpdate();
        assertEquals(1, observer.mChangedCount);
    }

    @Test
    public void saveExpandedStateEnforcesDefaultAndExplicitBinderBudgetCaps() {
        final SectionAdapter composite =
                new SectionAdapter(
                        1, SectionAdapter.StableIdMode.NONE, SectionAdapter.ViewTypeMode.SHARED);
        final int totalSections = SectionAdapter.DEFAULT_MAX_SAVED_COLLAPSED_KEYS + 300;
        for (int key = 0; key < totalSections; key++) {
            composite.insertSection(key, new SimpleIncrementalAdapter(1, key + 1L), key);
            composite.setSectionExpanded(key, false);
        }

        final Bundle defaultBundle = composite.saveExpandedState();
        final int[] defaultKeys =
                defaultBundle.getIntArray(SectionAdapterUpdates.STATE_COLLAPSED_KEYS);
        assertNotNull(defaultKeys);
        assertEquals(SectionAdapter.DEFAULT_MAX_SAVED_COLLAPSED_KEYS, defaultKeys.length);
        assertEquals(0, defaultKeys[0]);
        assertEquals(
                SectionAdapter.DEFAULT_MAX_SAVED_COLLAPSED_KEYS - 1,
                defaultKeys[defaultKeys.length - 1]);

        final Bundle customBundle = composite.saveExpandedState(16);
        final int[] customKeys =
                customBundle.getIntArray(SectionAdapterUpdates.STATE_COLLAPSED_KEYS);
        assertNotNull(customKeys);
        assertEquals(16, customKeys.length);

        final Bundle zeroBundle = composite.saveExpandedState(0);
        final int[] zeroKeys = zeroBundle.getIntArray(SectionAdapterUpdates.STATE_COLLAPSED_KEYS);
        assertNotNull(zeroKeys);
        assertEquals(0, zeroKeys.length);

        assertThrows(IllegalArgumentException.class, () -> composite.saveExpandedState(-1));

        // Restore custom cap bundle onto a fresh adapter and verify first 16 stay collapsed.
        final SectionAdapter restored =
                new SectionAdapter(
                        1, SectionAdapter.StableIdMode.NONE, SectionAdapter.ViewTypeMode.SHARED);
        for (int key = 0; key < 32; key++) {
            restored.insertSection(key, new SimpleIncrementalAdapter(1, key + 1L), key);
        }
        restored.restoreExpandedState(customBundle);
        for (int key = 0; key < 16; key++) {
            assertFalse(restored.isSectionExpanded(key));
        }
        for (int key = 16; key < 32; key++) {
            assertTrue(restored.isSectionExpanded(key));
        }
    }
}
