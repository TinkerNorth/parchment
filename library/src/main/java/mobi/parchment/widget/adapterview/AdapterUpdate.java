// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

interface AdapterUpdate {
    Object UNCHANGED = new Object();

    boolean changesStructure();

    int mapPosition(int previous);

    Object payloadAt(int position);

    default int changedStart() {
        return 0;
    }

    default int changedEnd() {
        return Integer.MAX_VALUE;
    }

    default int prependedCount() {
        return 0;
    }
}
