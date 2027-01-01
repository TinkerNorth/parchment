// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;
import androidx.annotation.RequiresApi;
import java.lang.reflect.Field;

final class ItemAccessibilityDelegate extends View.AccessibilityDelegate {
    private static final View.AccessibilityDelegate PLATFORM = new View.AccessibilityDelegate();
    private static final ItemAccessibilityDelegate DEFAULT =
            new ItemAccessibilityDelegate(PLATFORM);
    private final View.AccessibilityDelegate mOriginal;

    private ItemAccessibilityDelegate(final View.AccessibilityDelegate original) {
        mOriginal = original;
    }

    static void bind(final View view) {
        final View.AccessibilityDelegate original;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            original = view.getAccessibilityDelegate();
        } else {
            if (LegacyDelegate.FIELD == null) return;
            try {
                original = (View.AccessibilityDelegate) LegacyDelegate.FIELD.get(view);
            } catch (final IllegalAccessException unavailable) {
                return;
            }
        }
        if (original instanceof ItemAccessibilityDelegate) return;
        final ItemAccessibilityDelegate item =
                original == null ? DEFAULT : new ItemAccessibilityDelegate(original);
        view.setAccessibilityDelegate(item);
    }

    private static final class LegacyDelegate {
        static final Field FIELD = field();

        private static Field field() {
            // The framework provides a getter from API 29. Earlier releases store the delegate
            // here.
            try {
                final Field field = View.class.getDeclaredField("mAccessibilityDelegate");
                field.setAccessible(true);
                return field;
            } catch (final NoSuchFieldException | SecurityException unavailable) {
                return null;
            }
        }
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(
            final View host, final AccessibilityNodeInfo info) {
        mOriginal.onInitializeAccessibilityNodeInfo(host, info);
        final AbstractAdapterView<?, ?> adapterView =
                AbstractAdapterView.asAdapterViewFromParent(host.getParent());
        if (adapterView != null) {
            adapterView.mAccessibility.describeItem(host, info);
            adapterView
                    .extensions()
                    .dispatchPopulateItemAccessibility(adapterView.getPositionForView(host), info);
        }
    }

    @Override
    public boolean dispatchPopulateAccessibilityEvent(
            final View host, final AccessibilityEvent event) {
        return mOriginal.dispatchPopulateAccessibilityEvent(host, event);
    }

    @Override
    public AccessibilityNodeProvider getAccessibilityNodeProvider(final View host) {
        return mOriginal.getAccessibilityNodeProvider(host);
    }

    @Override
    public void onInitializeAccessibilityEvent(final View host, final AccessibilityEvent event) {
        mOriginal.onInitializeAccessibilityEvent(host, event);
    }

    @Override
    public void onPopulateAccessibilityEvent(final View host, final AccessibilityEvent event) {
        mOriginal.onPopulateAccessibilityEvent(host, event);
    }

    @Override
    public boolean onRequestSendAccessibilityEvent(
            final ViewGroup host, final View child, final AccessibilityEvent event) {
        return mOriginal.onRequestSendAccessibilityEvent(host, child, event);
    }

    @Override
    public boolean performAccessibilityAction(
            final View host, final int action, final Bundle args) {
        final AbstractAdapterView<?, ?> adapterView =
                AbstractAdapterView.asAdapterViewFromParent(host.getParent());
        if (adapterView != null
                && (action == AccessibilityNodeInfo.ACTION_SELECT
                        || action == AccessibilityNodeInfo.ACTION_CLEAR_SELECTION)
                && adapterView.isMultiSelectEnabled()) {
            return adapterView.mCheckedItems != null
                    && adapterView.mCheckedItems.action(
                            adapterView.getPositionForView(host), action);
        }
        if (mOriginal.performAccessibilityAction(host, action, args)) return true;
        return adapterView != null
                && adapterView
                        .extensions()
                        .dispatchPerformItemAccessibilityAction(
                                adapterView.getPositionForView(host), action);
    }

    @Override
    public void sendAccessibilityEvent(final View host, final int type) {
        mOriginal.sendAccessibilityEvent(host, type);
    }

    @Override
    public void sendAccessibilityEventUnchecked(final View host, final AccessibilityEvent event) {
        mOriginal.sendAccessibilityEventUnchecked(host, event);
    }

    @Override
    @RequiresApi(Build.VERSION_CODES.O)
    public void addExtraDataToAccessibilityNodeInfo(
            final View host,
            final AccessibilityNodeInfo info,
            final String key,
            final Bundle arguments) {
        mOriginal.addExtraDataToAccessibilityNodeInfo(host, info, key, arguments);
    }
}
