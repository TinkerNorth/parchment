// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.widget;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.Adapter;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AdapterViewInitializer;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.LayoutManagerAttributes;
import mobi.parchment.widget.adapterview.SnapPosition;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class SpatialHostViews {

    private static final int SHELF_SPACING_DP = 12;
    private static final int DECK_HORIZONTAL_PADDING_DP = 24;

    private SpatialHostViews() {}

    public abstract static class BaseSpatialHostView extends ListView<Adapter> {

        public BaseSpatialHostView(final Context context) {
            super(context);
            configureClipping();
        }

        BaseSpatialHostView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
            configureClipping();
        }

        private void configureClipping() {
            setClipToPadding(false);
            setClipChildren(false);
        }

        protected boolean isCircularHost() {
            return false;
        }

        protected boolean isPagerHost() {
            return false;
        }

        protected boolean isVerticalHost() {
            return false;
        }

        protected int spacingDp() {
            return SHELF_SPACING_DP;
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributeSet) {
            final AdapterViewManager adapterViewManager = new AdapterViewManager();
            final boolean circular = isCircularHost();
            final boolean pager = isPagerHost();
            final boolean vertical = isVerticalHost();
            final int spacingPx = dpPx(context, spacingDp());
            final int pagerInterval = pager ? 1 : 0;
            final LayoutManagerAttributes attributes =
                    new LayoutManagerAttributes(
                            circular,
                            true,
                            pager,
                            pagerInterval,
                            SnapPosition.center,
                            false,
                            spacingPx,
                            false,
                            false,
                            vertical);
            final ListLayoutManager layoutManager =
                    new ListLayoutManager(this, this, adapterViewManager, attributes);
            return createAdapterViewInitializer(
                    context, pager, adapterViewManager, layoutManager, vertical, null, 0);
        }
    }

    public static final class ShelfHostView extends BaseSpatialHostView {

        public ShelfHostView(final Context context) {
            super(context);
        }

        ShelfHostView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }
    }

    public static final class CircularWheelHostView extends BaseSpatialHostView {

        public CircularWheelHostView(final Context context) {
            super(ensureAlignedLoop(context));
        }

        CircularWheelHostView(final Context context, final AttributeSet attrs) {
            super(ensureAlignedLoop(context), attrs);
        }

        @Override
        protected boolean isCircularHost() {
            return true;
        }

        private static Context ensureAlignedLoop(final Context context) {
            final TypedArray values =
                    context.obtainStyledAttributes(
                            new int[] {mobi.parchment.R.attr.parchment_alignCircularItems});
            final boolean aligned;
            try {
                aligned = values.getBoolean(0, false);
            } finally {
                values.recycle();
            }
            if (aligned) {
                return context;
            }
            final ContextThemeWrapper themed =
                    new ContextThemeWrapper(context, R.style.Playground_AlignedLoop);
            themed.getTheme().applyStyle(R.style.Playground_AlignedLoop, true);
            return themed;
        }
    }

    public static final class PagerHostView extends BaseSpatialHostView {

        public PagerHostView(final Context context) {
            super(context);
        }

        PagerHostView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        @Override
        protected boolean isPagerHost() {
            return true;
        }

        @Override
        protected int spacingDp() {
            return 0;
        }

        public void applyHorizontalPadding(final int horizontalPaddingPx) {
            final int clamped = Math.max(0, horizontalPaddingPx);
            if (getPaddingLeft() != clamped || getPaddingRight() != clamped) {
                setPadding(clamped, 0, clamped, 0);
            }
        }
    }

    public static final class AccordionHostView extends BaseSpatialHostView {

        public AccordionHostView(final Context context) {
            super(context);
        }

        AccordionHostView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
        }

        @Override
        protected int spacingDp() {
            return 0;
        }
    }

    public static final class DeckHostView extends BaseSpatialHostView {

        public DeckHostView(final Context context) {
            super(context);
            applyDeckPadding(context);
        }

        DeckHostView(final Context context, final AttributeSet attrs) {
            super(context, attrs);
            applyDeckPadding(context);
        }

        private void applyDeckPadding(final Context context) {
            final int horizontalPx = dpPx(context, DECK_HORIZONTAL_PADDING_DP);
            setPadding(horizontalPx, 0, horizontalPx, 0);
        }

        public void applyHorizontalPadding(final int horizontalPaddingPx) {
            final int clamped = Math.max(0, horizontalPaddingPx);
            if (getPaddingLeft() != clamped || getPaddingRight() != clamped) {
                setPadding(clamped, 0, clamped, 0);
            }
        }

        @Override
        protected boolean isVerticalHost() {
            return true;
        }

        @Override
        protected int spacingDp() {
            return 0;
        }
    }

    private static int dpPx(final Context context, final int dp) {
        if (dp <= 0) {
            return 0;
        }
        return Math.max(1, Math.round(dp * context.getResources().getDisplayMetrics().density));
    }
}
