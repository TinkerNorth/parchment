// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Bundle;
import android.util.SparseBooleanArray;

/**
 * Update translators and bounded expanded-state serialization helpers for {@link SectionAdapter}.
 */
final class SectionAdapterUpdates {
    static final String STATE_COLLAPSED_KEYS = "mobi.parchment.section.COLLAPSED_KEYS";
    static final int DEFAULT_MAX_SAVED_COLLAPSED_KEYS = 1024;

    private SectionAdapterUpdates() {}

    /**
     * Returns the composite start index at which a section-local prepend occurred, or {@code -1}
     * when {@code update} does not represent a prepend.
     */
    static int prependedStart(final AdapterUpdate update) {
        if (update == null) {
            return -1;
        }
        if (update instanceof SectionUpdate) {
            return ((SectionUpdate) update).prependedStart();
        }
        return update.prependedCount() > 0 ? 0 : -1;
    }

    /**
     * Returns the number of items prepended to a section by {@code update}, even when that section
     * begins after a leading static header ({@code mStart > 0}).
     */
    static int sectionPrependedCount(final AdapterUpdate update) {
        if (update == null) {
            return 0;
        }
        if (update instanceof SectionUpdate) {
            return ((SectionUpdate) update).sectionPrependedCount();
        }
        return Math.max(0, update.prependedCount());
    }

    static Bundle saveCollapsedKeys(
            final java.util.List<SectionAdapterEntry> sections, final int maxSavedKeys) {
        if (maxSavedKeys < 0) {
            throw new IllegalArgumentException(
                    "maxSavedKeys must be nonnegative, was " + maxSavedKeys);
        }
        int collapsedCount = 0;
        for (int index = 0; index < sections.size() && collapsedCount < maxSavedKeys; index++) {
            final SectionAdapterEntry section = sections.get(index);
            if (section.mKey != SectionAdapter.NO_SECTION_KEY && !section.mExpanded) {
                collapsedCount++;
            }
        }
        final int[] collapsedKeys = new int[collapsedCount];
        int out = 0;
        for (int index = 0; index < sections.size() && out < collapsedCount; index++) {
            final SectionAdapterEntry section = sections.get(index);
            if (section.mKey != SectionAdapter.NO_SECTION_KEY && !section.mExpanded) {
                collapsedKeys[out++] = section.mKey;
            }
        }
        final Bundle state = new Bundle();
        state.putIntArray(STATE_COLLAPSED_KEYS, collapsedKeys);
        return state;
    }

    static SparseBooleanArray decodeCollapsedKeys(final Bundle state) {
        if (state == null || !state.containsKey(STATE_COLLAPSED_KEYS)) {
            return null;
        }
        final int[] collapsedKeys = state.getIntArray(STATE_COLLAPSED_KEYS);
        final SparseBooleanArray collapsed =
                new SparseBooleanArray(collapsedKeys == null ? 0 : collapsedKeys.length);
        if (collapsedKeys != null) {
            for (int index = 0; index < collapsedKeys.length; index++) {
                collapsed.put(collapsedKeys[index], true);
            }
        }
        return collapsed;
    }

    static final class HeaderReplacedUpdate implements AdapterUpdate {
        private final int mOffset;

        HeaderReplacedUpdate(final int offset) {
            mOffset = offset;
        }

        @Override
        public boolean changesStructure() {
            return true;
        }

        @Override
        public int mapPosition(final int previous) {
            return previous == mOffset ? LayoutManager.INVALID_POSITION : previous;
        }

        @Override
        public int changedStart() {
            return mOffset;
        }

        @Override
        public int changedEnd() {
            return mOffset + 1;
        }

        @Override
        public Object payloadAt(final int position) {
            return UNCHANGED;
        }
    }

    static final class SectionUpdate implements AdapterUpdate {
        private final int mStart;
        private final int mPrevious;
        private final int mNext;
        private final AdapterUpdate mChild;

        SectionUpdate(
                final int start, final int previous, final int next, final AdapterUpdate update) {
            mStart = start;
            mPrevious = previous;
            mNext = next;
            mChild = update;
        }

        @Override
        public boolean changesStructure() {
            return mChild.changesStructure();
        }

        @Override
        public int mapPosition(final int previous) {
            final int local = previous - mStart;
            if (local < 0) return previous;
            if (local >= mPrevious) return previous + (mNext - mPrevious);
            final int next = mChild.mapPosition(local);
            return next < 0 ? next : mStart + next;
        }

        @Override
        public int changedStart() {
            return mStart + Math.min(mNext, mChild.changedStart());
        }

        @Override
        public int changedEnd() {
            return mStart + Math.min(mNext, mChild.changedEnd());
        }

        @Override
        public int prependedCount() {
            return mStart == 0 ? mChild.prependedCount() : 0;
        }

        /**
         * Returns the number of items prepended inside this section, even when {@code mStart > 0}.
         */
        int sectionPrependedCount() {
            return SectionAdapterUpdates.sectionPrependedCount(mChild);
        }

        /**
         * Returns the composite start position where items were prepended, or {@code -1} if this
         * update did not prepend items.
         */
        int prependedStart() {
            final int childStart = SectionAdapterUpdates.prependedStart(mChild);
            return childStart >= 0 ? mStart + childStart : -1;
        }

        @Override
        public Object payloadAt(final int position) {
            final int local = position - mStart;
            if (local < 0 || local >= mNext) return UNCHANGED;
            return mChild.payloadAt(local);
        }
    }
}
