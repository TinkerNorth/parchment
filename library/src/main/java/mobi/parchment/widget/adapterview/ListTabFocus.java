// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import java.util.ArrayList;

final class ListTabFocus {
    private final ViewGroup mShelf;
    private final TileClipping mClip = new TileClipping();
    private final Rect mBounds = new Rect();

    ListTabFocus(final ViewGroup shelf) {
        mShelf = shelf;
    }

    void filter(final ArrayList<View> stops, final int start, final int mode) {
        if (start == stops.size()) return;
        for (int index = stops.size() - 1; index >= start; index--) {
            final View stop = stops.get(index);
            if (stop != mShelf && !stop.isFocused()) {
                if (AbstractAdapterView.isVisuallyHiddenChild(mShelf, stop)
                        || !mClip.intersectsHost(mShelf, stop)) {
                    stops.remove(index);
                }
            }
        }
        if (start == stops.size() && acceptsHost(mode)) stops.add(mShelf);
    }

    private boolean acceptsHost(final int mode) {
        return mShelf.getDescendantFocusability() == ViewGroup.FOCUS_AFTER_DESCENDANTS
                && mShelf.isFocusable()
                && mShelf.isEnabled()
                && mShelf.getVisibility() == View.VISIBLE
                && mShelf.getWidth() > 0
                && mShelf.getHeight() > 0
                && (mShelf.isFocusableInTouchMode()
                        || ((mode & View.FOCUSABLES_TOUCH_MODE) == 0 && !touchscreenBlocksFocus()));
    }

    private boolean touchscreenBlocksFocus() {
        if (!mShelf.getTouchscreenBlocksFocus()) return false;
        final PackageManager manager = mShelf.getContext().getPackageManager();
        if (!manager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)) return false;
        if (Build.VERSION.SDK_INT < 26 || !mShelf.isKeyboardNavigationCluster()) return true;
        if (mShelf.hasFocus() || !(mShelf.getParent() instanceof View)) return false;
        for (ViewParent parent = mShelf.getParent();
                parent instanceof View && parent.getParent() instanceof View;
                parent = parent.getParent()) {
            if (((View) parent).isKeyboardNavigationCluster()) return false;
        }
        return true;
    }

    boolean request(
            final View root, final View remembered, final int direction, final Rect previous) {
        final ArrayList<View> stops = root.getFocusables(direction);
        if (remembered != null
                && stops.contains(remembered)
                && tryFocus(remembered, direction, previous)) return true;
        for (int index = 0; index < stops.size(); index++) {
            final View stop =
                    stops.get(direction == View.FOCUS_FORWARD ? index : stops.size() - 1 - index);
            if (stop != mShelf && stop != remembered && tryFocus(stop, direction, previous))
                return true;
        }
        return false;
    }

    private boolean tryFocus(final View stop, final int direction, final Rect previous) {
        return !AbstractAdapterView.isVisuallyHiddenChild(mShelf, stop)
                && mClip.intersectsHost(mShelf, stop)
                && stop.requestFocus(direction, previous);
    }

    int revealDistance(final View target, final boolean vertical) {
        if (!mClip.intersectsHost(mShelf, target, mBounds)) return 0;
        final int first = vertical ? mBounds.top : mBounds.left;
        final int last = vertical ? mBounds.bottom : mBounds.right;
        mClip.viewportBounds(mBounds);
        final int start = vertical ? mBounds.top : mBounds.left;
        final int end = vertical ? mBounds.bottom : mBounds.right;
        if (end <= start || last <= start || first >= end || last <= first) return 0;
        return -LayoutManager.revealDisplacement(start, end, first, last);
    }
}
