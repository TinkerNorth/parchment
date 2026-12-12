// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.os.Build;
import android.text.TextUtils;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import mobi.parchment.R;

/** Navigates the real header rows in a committed pattern snapshot. */
final class ChapterAccessibility {
    private PatternChapterIndex mIndex;
    private int mTarget = -1;
    private int mVisibleAtArrival = -1;
    private boolean mPending;

    static boolean handles(final int action) {
        return action == R.id.parchment_next_chapter || action == R.id.parchment_previous_chapter;
    }

    void describe(
            final View host,
            final AccessibilityNodeInfo node,
            final PatternChapterIndex index,
            final int first) {
        if (!host.isEnabled()) return;
        add(
                host,
                node,
                index,
                first,
                R.id.parchment_previous_chapter,
                R.string.parchment_previous_chapter);
        add(host, node, index, first, R.id.parchment_next_chapter, R.string.parchment_next_chapter);
    }

    private void add(
            final View host,
            final AccessibilityNodeInfo node,
            final PatternChapterIndex index,
            final int first,
            final int action,
            final int label) {
        if (target(index, first, action) >= 0)
            node.addAction(
                    new AccessibilityNodeInfo.AccessibilityAction(
                            action, host.getResources().getText(label)));
    }

    private int target(final PatternChapterIndex index, final int first, final int action) {
        if (index == null) return -1;
        final boolean atCursor = mIndex == index && (mPending || first == mVisibleAtArrival);
        return index.adjacentHeading(
                atCursor ? mTarget : first, action == R.id.parchment_next_chapter);
    }

    int request(final PatternChapterIndex index, final int first, final int action) {
        final int next = target(index, first, action);
        if (next >= 0) {
            mIndex = index;
            mTarget = next;
            mPending = true;
        }
        return next;
    }

    int pending(final PatternChapterIndex index) {
        if (mIndex != index) clear();
        return mPending ? mTarget : -1;
    }

    void arrived(final int first, final View heading) {
        mPending = false;
        if (heading == null || !heading.isShown()) {
            clear();
            return;
        }
        mVisibleAtArrival = first;
        if (Build.VERSION.SDK_INT >= 34) {
            heading.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_TARGETED_BY_SCROLL);
        } else {
            announceLegacyHeading(heading);
        }
    }

    // Before API 34 readers lack targeted scroll events. Before API 33 nodes are pooled.
    @SuppressWarnings("deprecation")
    private static void announceLegacyHeading(final View heading) {
        final AccessibilityNodeInfo node = heading.createAccessibilityNodeInfo();
        if (node == null) return;
        try {
            final CharSequence description = node.getContentDescription();
            final CharSequence label =
                    TextUtils.isEmpty(description) ? node.getText() : description;
            if (!TextUtils.isEmpty(label)) heading.announceForAccessibility(label);
        } finally {
            if (Build.VERSION.SDK_INT < 33) node.recycle();
        }
    }

    void clear() {
        mIndex = null;
        mTarget = -1;
        mPending = false;
        mVisibleAtArrival = -1;
    }
}
