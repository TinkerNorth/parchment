// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.content.Context;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.RecyclerViewAccessibilityDelegate;

/** Lets AndroidX install its item delegate on holders bound before a service was enabled. */
final class RecyclerItemAccessibility
        implements AccessibilityManager.AccessibilityStateChangeListener {
    private RecyclerView mHost;
    private AccessibilityManager mAccessibility;

    void attach(final RecyclerView host) {
        mHost = host;
        mAccessibility =
                (AccessibilityManager)
                        host.getContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
        mAccessibility.addAccessibilityStateChangeListener(this);
        if (host.getChildCount() != 0 && mAccessibility.isEnabled()) host.requestLayout();
    }

    void detach() {
        if (mAccessibility != null) mAccessibility.removeAccessibilityStateChangeListener(this);
        mAccessibility = null;
        mHost = null;
    }

    @Override
    public void onAccessibilityStateChanged(final boolean enabled) {
        if (enabled && mHost != null && mAccessibility.isEnabled()) mHost.requestLayout();
    }

    View obtain(final RecyclerView.Recycler recycler, final int position) {
        final View view = recycler.getViewForPosition(position);
        if (mAccessibility == null || !mAccessibility.isEnabled()) return view;
        final RecyclerViewAccessibilityDelegate hostDelegate =
                mHost.getCompatAccessibilityDelegate();
        if (hostDelegate == null) return view;
        final AccessibilityDelegateCompat itemDelegate = hostDelegate.getItemDelegate();
        if (itemDelegate != null && ViewCompat.getAccessibilityDelegate(view) != itemDelegate) {
            // A cached or scrapped holder can be returned without a bind. The AndroidX binding
            // path also saves an application's own delegate and restores it when the row recycles.
            recycler.bindViewToPosition(view, position);
        }
        return view;
    }
}
