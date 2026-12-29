// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.view.View;

/**
 * Narrow upward hook decoupling {@link AdapterViewManager} from {@link AbstractAdapterView} for
 * nested bound-cache lifecycle and temporarily detached child finalization.
 */
interface ChildCacheLifecycleHook {
    void onEnterParentBoundCache(View view);

    void onClearRetainedInParentBoundCache(View view);

    void onTeardownParentBoundCache(View view);

    void onFinalizeDetached(View view);

    void onRemoveOrphanedChild(View view);

    Context hostContext();

    int hostLayoutDirection();
}
