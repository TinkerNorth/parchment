// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Parcel;
import java.util.Arrays;
import java.util.Set;

/** Saves at most 8 KiB of IDs. A null payload asks the app to restore its own selection. */
final class CheckedIds {
    private static final int WORDS_PER_RUN = 2;
    private static final int FIRST_OFFSET = 0;
    private static final int LENGTH_OFFSET = 1;
    private static final int MAX_DIRECT_IDS = 1_024;
    private static final int MAX_RUN_WORDS = 1_024;
    private static final int MAX_EXPANDED_IDS = 1_000_000;
    private static final int NO_IDS = 0;
    private static final long SINGLE_ID_LENGTH = 1L;
    private static final long TWO_ASCENDING_LENGTH = 2L;
    private static final long TWO_DESCENDING_LENGTH = -2L;
    private static final long RUN_STEP = 1L;

    static final CheckedIds EXTERNAL = new CheckedIds(null, null);

    private final long[] mIds;
    private final long[] mRuns;

    private CheckedIds(final long[] ids, final long[] runs) {
        mIds = ids;
        mRuns = runs;
    }

    static CheckedIds capture(final Set<Long> ids) {
        final int size = ids.size();
        if (size > MAX_EXPANDED_IDS) return EXTERNAL;
        if (size > MAX_DIRECT_IDS) return consecutiveIds(ids);
        return directIds(ids);
    }

    static CheckedIds capture(final long[] keys, final int[] next, final int head, final int size) {
        if (size > MAX_EXPANDED_IDS) return EXTERNAL;
        if (size <= 0 || head < 0 || keys == null || next == null) {
            return new CheckedIds(new long[0], null);
        }
        if (size > MAX_DIRECT_IDS) {
            final long[] runs = new long[MAX_RUN_WORDS];
            int runWords = 0;
            for (int slot = head; slot >= 0; slot = next[slot]) {
                final long id = keys[slot];
                if (runWords > 0 && append(runs, runWords, id)) continue;
                if (runWords == runs.length) return EXTERNAL;
                runs[runWords + FIRST_OFFSET] = id;
                runs[runWords + LENGTH_OFFSET] = SINGLE_ID_LENGTH;
                runWords += WORDS_PER_RUN;
            }
            return new CheckedIds(null, Arrays.copyOf(runs, runWords));
        }
        final long[] direct = new long[size];
        int index = 0;
        for (int slot = head; slot >= 0; slot = next[slot]) {
            direct[index++] = keys[slot];
        }
        return new CheckedIds(direct, null);
    }

    private static CheckedIds directIds(final Set<Long> ids) {
        final long[] keys = new long[ids.size()];
        int index = 0;
        for (final long id : ids) {
            keys[index++] = id;
        }
        return new CheckedIds(keys, null);
    }

    private static CheckedIds consecutiveIds(final Set<Long> ids) {
        final long[] runs = new long[MAX_RUN_WORDS];
        int size = 0;
        for (final long id : ids) {
            final boolean extended = size > 0 && append(runs, size, id);
            if (extended) continue;
            if (size == runs.length) return EXTERNAL;
            runs[size + FIRST_OFFSET] = id;
            runs[size + LENGTH_OFFSET] = SINGLE_ID_LENGTH;
            size += WORDS_PER_RUN;
        }
        final long[] trimmed = Arrays.copyOf(runs, size);
        return new CheckedIds(null, trimmed);
    }

    private static boolean append(final long[] runs, final int size, final long id) {
        final int runStart = size - WORDS_PER_RUN;
        final int lengthIndex = runStart + LENGTH_OFFSET;
        final long first = runs[runStart + FIRST_OFFSET];
        final long length = runs[lengthIndex];
        if (length == SINGLE_ID_LENGTH) {
            return appendToSingleRun(runs, lengthIndex, first, id);
        }
        if (length > SINGLE_ID_LENGTH) {
            return appendToAscendingRun(runs, lengthIndex, first, length, id);
        }
        return appendToDescendingRun(runs, lengthIndex, first, length, id);
    }

    private static boolean appendToSingleRun(
            final long[] runs, final int lengthIndex, final long first, final long id) {
        final boolean canAscend = first != Long.MAX_VALUE;
        if (canAscend && first + RUN_STEP == id) {
            runs[lengthIndex] = TWO_ASCENDING_LENGTH;
            return true;
        }
        final boolean canDescend = first != Long.MIN_VALUE;
        if (canDescend && first - RUN_STEP == id) {
            runs[lengthIndex] = TWO_DESCENDING_LENGTH;
            return true;
        }
        return false;
    }

    private static boolean appendToAscendingRun(
            final long[] runs,
            final int lengthIndex,
            final long first,
            final long length,
            final long id) {
        final long last = first + (length - SINGLE_ID_LENGTH);
        final boolean canAscend = last != Long.MAX_VALUE;
        final boolean matchesNext = canAscend && last + RUN_STEP == id;
        if (!matchesNext) return false;
        runs[lengthIndex] = length + RUN_STEP;
        return true;
    }

    private static boolean appendToDescendingRun(
            final long[] runs,
            final int lengthIndex,
            final long first,
            final long length,
            final long id) {
        final long last = first + (length + SINGLE_ID_LENGTH);
        final boolean canDescend = last != Long.MIN_VALUE;
        final boolean matchesNext = canDescend && last - RUN_STEP == id;
        if (!matchesNext) return false;
        runs[lengthIndex] = length - RUN_STEP;
        return true;
    }

    long[] ids() {
        if (mIds != null) return mIds;
        if (mRuns != null) return expandRuns();
        return null;
    }

    private long[] expandRuns() {
        final int count = expandedCount();
        if (count == NO_IDS) return null;
        final long[] ids = new long[count];
        int index = 0;
        for (int run = 0; run + LENGTH_OFFSET < mRuns.length; run += WORDS_PER_RUN) {
            final long first = mRuns[run + FIRST_OFFSET];
            final long length = mRuns[run + LENGTH_OFFSET];
            final int step = Long.signum(length);
            final int runLength = (int) length;
            for (int offset = 0; offset != runLength; offset += step) {
                ids[index++] = first + offset;
            }
        }
        return ids;
    }

    private int expandedCount() {
        final int words = mRuns.length;
        final boolean invalidShape =
                words == NO_IDS || words > MAX_RUN_WORDS || words % WORDS_PER_RUN != 0;
        if (invalidShape) return NO_IDS;
        int count = NO_IDS;
        for (int run = 0; run + LENGTH_OFFSET < words; run += WORDS_PER_RUN) {
            final long first = mRuns[run + FIRST_OFFSET];
            final long length = mRuns[run + LENGTH_OFFSET];
            if (!isValidRun(first, length)) return NO_IDS;
            final int runCount = (int) Math.abs(length);
            count += runCount;
            if (count > MAX_EXPANDED_IDS) return NO_IDS;
        }
        return count;
    }

    private static boolean isValidRun(final long first, final long length) {
        if (length >= SINGLE_ID_LENGTH) {
            return isValidAscendingRun(first, length);
        }
        if (length <= TWO_DESCENDING_LENGTH) {
            return isValidDescendingRun(first, length);
        }
        return false;
    }

    private static boolean isValidAscendingRun(final long first, final long length) {
        if (length > MAX_EXPANDED_IDS) return false;
        final long maxSpan = length - SINGLE_ID_LENGTH;
        final long maxFirst = Long.MAX_VALUE - maxSpan;
        return first <= maxFirst;
    }

    private static boolean isValidDescendingRun(final long first, final long length) {
        if (length < -MAX_EXPANDED_IDS) return false;
        final long minSpan = length + SINGLE_ID_LENGTH;
        final long minFirst = Long.MIN_VALUE - minSpan;
        return first >= minFirst;
    }

    void writeTo(final Parcel parcel) {
        parcel.writeLongArray(mIds);
        if (mIds == null) parcel.writeLongArray(mRuns);
    }

    static CheckedIds readFrom(final Parcel parcel) {
        final long[] ids = parcel.createLongArray();
        if (ids != null) {
            return ids.length > MAX_EXPANDED_IDS ? EXTERNAL : new CheckedIds(ids, null);
        }
        final long[] runs = parcel.createLongArray();
        if (runs == null) return EXTERNAL;
        return new CheckedIds(null, runs);
    }
}
