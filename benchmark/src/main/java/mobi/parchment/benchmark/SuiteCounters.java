// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

final class SuiteCounters {
    int mCreates;
    int mBinds;
    int mMeasures;
    int mLayouts;
    int mInvalidations;
    int mMetadataReads;
    int mPrefixReads;
    int mBadPrefixReads;

    void reset() {
        mCreates = 0;
        mBinds = 0;
        mMeasures = 0;
        mLayouts = 0;
        mInvalidations = 0;
        mMetadataReads = 0;
        mPrefixReads = 0;
        mBadPrefixReads = 0;
    }
}
