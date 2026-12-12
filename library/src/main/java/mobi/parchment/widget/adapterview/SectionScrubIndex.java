// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import mobi.parchment.widget.adapterview.SectionScrubber.Section;

/** A chapter-sized snapshot. Empty sections reserve a key and occupy no scrubber position. */
final class SectionScrubIndex {
    private final List<Section> mEntries = new ArrayList<>();
    private final Map<Long, Integer> mIndices = new HashMap<>();

    SectionScrubIndex(final List<Section> sections) {
        int previous = -1;
        for (final Section section : sections) {
            Objects.requireNonNull(section);
            final int position = section.getFirstPosition();
            final int index = position < 0 ? -1 : mEntries.size();
            if (mIndices.put(section.getKey(), index) != null)
                throw new IllegalArgumentException("Duplicate section key");
            if (position < 0) continue;
            if (position <= previous)
                throw new IllegalArgumentException("Section starts must increase");
            mEntries.add(section);
            previous = position;
        }
    }

    int size() {
        return mEntries.size();
    }

    Section at(final int ordinal) {
        return ordinal < 0 || ordinal >= size() ? null : mEntries.get(ordinal);
    }

    int ordinal(final long key) {
        final Integer value = mIndices.get(key);
        return value == null ? -1 : value;
    }

    Section forKey(final long key) {
        return at(ordinal(key));
    }

    Section forPosition(final int position) {
        int low = 0;
        int high = size();
        while (low < high) {
            final int mid = low + (high - low) / 2;
            if (at(mid).getFirstPosition() <= position) low = mid + 1;
            else high = mid;
        }
        return at(Math.max(0, low - 1));
    }
}
