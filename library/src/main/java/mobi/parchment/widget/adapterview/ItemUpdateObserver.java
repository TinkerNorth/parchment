// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.database.DataSetObserver;

abstract class ItemUpdateObserver extends DataSetObserver {
    void onItemsUpdated(final AdapterUpdate update) {
        onChanged();
    }
}
