// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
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
    private boolean mRefreshCustomDelegates;

    void attach(final RecyclerView host) {
        if (mAccessibility != null) {
            mAccessibility.removeAccessibilityStateChangeListener(this);
        }
        mHost = host;
        mAccessibility =
                (AccessibilityManager)
                        host.getContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
        mRefreshCustomDelegates = false;
        if (mAccessibility == null) return;
        mAccessibility.addAccessibilityStateChangeListener(this);
        if (host.getChildCount() != 0 && mAccessibility.isEnabled()) {
            mRefreshCustomDelegates = true;
            host.requestLayout();
        }
    }

    void detach() {
        if (mAccessibility != null) mAccessibility.removeAccessibilityStateChangeListener(this);
        mAccessibility = null;
        mHost = null;
        mRefreshCustomDelegates = false;
    }

    void finishLayout() {
        mRefreshCustomDelegates = false;
    }

    @Override
    public void onAccessibilityStateChanged(final boolean enabled) {
        if (enabled && mHost != null && mAccessibility != null && mAccessibility.isEnabled()) {
            mRefreshCustomDelegates = true;
            mHost.requestLayout();
        }
    }

    View obtain(final RecyclerView.Recycler recycler, final int position, final boolean preLayout) {
        final View view = recycler.getViewForPosition(position);
        if (preLayout || mHost == null || mAccessibility == null || !mAccessibility.isEnabled()) {
            return view;
        }
        final ViewGroup.LayoutParams rawParams = view.getLayoutParams();
        if (rawParams instanceof RecyclerView.LayoutParams
                && ((RecyclerView.LayoutParams) rawParams).isItemRemoved()) {
            return view;
        }
        final RecyclerViewAccessibilityDelegate hostDelegate =
                mHost.getCompatAccessibilityDelegate();
        if (hostDelegate == null) return view;
        final AccessibilityDelegateCompat itemDelegate = hostDelegate.getItemDelegate();
        if (itemDelegate == null || ViewCompat.getAccessibilityDelegate(view) == itemDelegate) {
            return view;
        }
        if (!ViewCompat.hasAccessibilityDelegate(view)) {
            if (view.getImportantForAccessibility() == View.IMPORTANT_FOR_ACCESSIBILITY_AUTO) {
                view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            }
            ViewCompat.setAccessibilityDelegate(view, itemDelegate);
        } else if (mRefreshCustomDelegates) {
            // A holder bound before accessibility was enabled may already carry an application
            // delegate. Re-binding lets AndroidX save that delegate and restore it on recycle.
            recycler.bindViewToPosition(view, position);
        }
        return view;
    }
}
