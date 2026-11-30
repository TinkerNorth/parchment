// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.*;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {24, 36})
public final class ItemAccessibilityDelegateTest {
    @Test
    public void adapterSuppliedAccessibilitySurvivesTheCollectionDelegate() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final ListView<BaseAdapter> view = new ListView<>(activity);
        activity.setContentView(view);
        view.setAdapter(new CustomRows());
        final int spec = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
        view.measure(spec, spec);
        view.layout(0, 0, 200, 200);
        final View child = view.getChildAt(1);
        final AccessibilityNodeInfo node = child.createAccessibilityNodeInfo();
        assertEquals("adapter label", node.getContentDescription());
        assertTrue(child.performAccessibilityAction(99, null));
        assertNotNull(node.getCollectionItemInfo());
        assertEquals(1, node.getCollectionItemInfo().getRowIndex());
    }

    private static final class CustomDelegate extends View.AccessibilityDelegate {
        @Override
        public boolean performAccessibilityAction(
                final View view, final int action, final Bundle arguments) {
            return action == 99 || super.performAccessibilityAction(view, action, arguments);
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(
                final View view, final AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(view, info);
            info.setContentDescription("adapter label");
        }
    }

    private static final class CustomRows extends BaseAdapter {
        @Override
        public int getCount() {
            return 5;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View view = recycled == null ? new View(parent.getContext()) : recycled;
            view.setLayoutParams(new ViewGroup.LayoutParams(100, 100));
            view.setAccessibilityDelegate(new CustomDelegate());
            return view;
        }
    }
}
