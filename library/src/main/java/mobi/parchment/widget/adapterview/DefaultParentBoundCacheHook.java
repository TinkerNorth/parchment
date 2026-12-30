// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.view.View;

/** Shares nested collection preservation across standalone and host-backed child caches. */
class DefaultParentBoundCacheHook implements ChildCacheLifecycleHook {
    static final DefaultParentBoundCacheHook INSTANCE = new DefaultParentBoundCacheHook();

    @Override
    public final void onEnterParentBoundCache(final View view) {
        ParentBoundCachePreserver.enterParentBoundCache(view);
    }

    @Override
    public final void onClearRetainedInParentBoundCache(final View view) {
        ParentBoundCachePreserver.clearRetainedInParentBoundCache(view);
    }

    @Override
    public final void onTeardownParentBoundCache(final View view) {
        ParentBoundCachePreserver.teardownParentBoundCache(view);
    }

    @Override
    public void onFinalizeDetached(final View view) {}

    @Override
    public void onRemoveOrphanedChild(final View view) {}

    @Override
    public Context hostContext() {
        return null;
    }

    @Override
    public int hostLayoutDirection() {
        return View.LAYOUT_DIRECTION_LTR;
    }
}
