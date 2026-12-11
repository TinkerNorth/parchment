// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.*;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.Collections;
import java.util.List;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDecoration;
import mobi.parchment.widget.adapterview.gridpatternview.SectionDrawBounds;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class SectionDecorationInstrumentedTest {
    private static final int LEFT = 9, TOP = 7, HEADER = 1, FOOTER = 2;
    private static final String ACTION = "See all photos";

    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void nativeVerticalSectionPaintsAndMovesItsInteractiveFooter() {
        exercise(false, true);
    }

    @Test
    public void nativeHorizontalSectionPaintsAndMovesItsInteractiveFooter() {
        exercise(false, false);
    }

    @Test
    public void recyclerVerticalSectionPaintsAndMovesItsInteractiveFooter() {
        exercise(true, true);
    }

    @Test
    public void recyclerHorizontalSectionPaintsAndMovesItsInteractiveFooter() {
        exercise(true, false);
    }

    private void exercise(final boolean bridge, final boolean vertical) {
        final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        final UiAutomation service = instrumentation.getUiAutomation();
        final AccessibilityManager accessibility =
                (AccessibilityManager)
                        instrumentation
                                .getTargetContext()
                                .getSystemService(Context.ACCESSIBILITY_SERVICE);
        final long deadline = SystemClock.uptimeMillis() + 5_000;
        while (!accessibility.isEnabled() && SystemClock.uptimeMillis() < deadline)
            SystemClock.sleep(10);
        assertTrue(
                "Accessibility service is enabled before holders bind", accessibility.isEnabled());
        final Gallery gallery = new Gallery(bridge, vertical);
        mActivity.getScenario().onActivity(gallery);
        mActivity.getScenario().onActivity(new CheckFlow(gallery));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        mActivity.getScenario().onActivity(new EditAndPin(gallery));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        final AccessibilityNodeInfo root = service.getRootInActiveWindow();
        assertNotNull(root);
        final List<AccessibilityNodeInfo> actions = root.findAccessibilityNodeInfosByText(ACTION);
        assertEquals(1, actions.size());
        assertTrue(actions.get(0).isVisibleToUser());
        assertTrue(actions.get(0).performAction(AccessibilityNodeInfo.ACTION_CLICK));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        mActivity.getScenario().onActivity(new Resize(gallery));
    }

    private static final class CheckFlow implements ActivityAction<HarnessActivity> {
        final Gallery mGallery;

        CheckFlow(final Gallery gallery) {
            mGallery = gallery;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            final Gallery g = mGallery;
            final Bitmap frame = g.frame();
            final SectionDrawBounds bounds = g.mTreatment.mBackground;
            assertEquals(0, bounds.getFirstPosition());
            assertEquals(5, bounds.getItemCount());
            assertEquals(0, bounds.getSectionStart());
            assertEquals(194, bounds.getSectionEnd());
            assertEquals(0, bounds.getViewportStart());
            assertEquals(LEFT, bounds.getLeft());
            assertEquals(TOP, bounds.getTop());
            assertEquals(LEFT + (g.mVertical ? 128 : 194), bounds.getRight());
            assertEquals(TOP + (g.mVertical ? 194 : 128), bounds.getBottom());
            assertEquals(g.mVertical, bounds.isVertical());
            assertEquals(Color.BLACK, frame.getPixel(0, 0));
            g.pixel(frame, 4, 2, Color.YELLOW);
            g.pixel(frame, 5, 9, Color.CYAN);
            g.pixel(frame, 35, 2, Color.RED);
            g.pixel(frame, 116, 92, Color.GREEN);
            g.pixel(frame, 100, 92, Color.MAGENTA);
            g.pixel(frame, 185, 2, Color.BLUE);
            g.pixel(frame, 198, 2, Color.BLACK);
            final View header = g.row(0);
            assertTrue(
                    AccessibilityNodeInfoCompat.wrap(header.createAccessibilityNodeInfo())
                            .isHeading());
            final View footer = g.row(4);
            assertEquals(164, g.leading(footer));
            g.mFooterId = g.id(footer);
            assertFalse(
                    AccessibilityNodeInfoCompat.wrap(footer.createAccessibilityNodeInfo())
                            .isHeading());
            final AccessibilityNodeInfo.CollectionItemInfo item =
                    footer.createAccessibilityNodeInfo().getCollectionItemInfo();
            assertNotNull(item);
            assertEquals(g.mVertical ? 1 : 2, item.getRowSpan());
            assertEquals(g.mVertical ? 2 : 1, item.getColumnSpan());
            assertTrue(footer.findViewById(android.R.id.button1).requestFocus());
            g.tap(179, 64);
        }
    }

    private static final class EditAndPin implements ActivityAction<HarnessActivity> {
        final Gallery mGallery;

        EditAndPin(final Gallery gallery) {
            mGallery = gallery;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            final Gallery g = mGallery;
            assertEquals(1, g.mClicks);
            g.mPolicy = g.mPolicy.withPinnedHeader(20);
            g.refresh();
            final Bitmap previousPolicy = g.frame();
            g.pixel(previousPolicy, 5, 9, Color.CYAN);
            g.size(128);
            if (g.mRecycler != null)
                g.mRecycler.scrollBy(g.mVertical ? 0 : 64, g.mVertical ? 64 : 0);
            else ((AbstractAdapterView<?, ?>) g.mNative).scrollForInput(-64);
            final Bitmap pinned = g.frame();
            assertEquals(64, g.mTreatment.mBackground.getViewportStart());
            g.pixel(pinned, 9, 9, Color.YELLOW);
            g.pixel(pinned, 27, 9, Color.CYAN);
            g.pixel(pinned, 36, 92, Color.MAGENTA);
            final View body = g.row(3);
            assertTrue(body.requestFocus());
            final int bodyAnchor = g.leading(body);
            g.mFeatured.mCount += 2;
            if (g.mRecycler != null) g.mRecyclerCards.notifyItemRangeInserted(4, 2);
            else g.mNativeCards.notifyItemRangeInserted(4, 2);
            if (g.mHost.getChildCount() == 0) {
                g.drawFrame();
                assertNull(g.mTreatment.mBackground);
                assertNull(g.mTreatment.mOverlay);
            } else {
                g.frame();
                assertEquals(194, g.mTreatment.mBackground.getSectionEnd());
            }
            g.size(128);
            g.frame();
            assertEquals(262, g.mTreatment.mBackground.getSectionEnd());
            assertEquals(7, g.mTreatment.mBackground.getItemCount());
            assertEquals(64, g.mTreatment.mBackground.getViewportStart());
            assertEquals(bodyAnchor, g.leading(g.row(3)));
            final View footer = g.row(6);
            assertEquals(g.mFooterId, g.id(footer));
            assertEquals(232 - 64, g.leading(footer));
        }
    }

    private static final class Resize implements ActivityAction<HarnessActivity> {
        final Gallery mGallery;

        Resize(final Gallery gallery) {
            mGallery = gallery;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            assertEquals(2, mGallery.mClicks);
            mGallery.size(148);
            mGallery.frame();
            final SectionDrawBounds bounds = mGallery.mTreatment.mBackground;
            assertEquals(292, bounds.getSectionEnd());
            assertEquals(
                    148,
                    mGallery.mVertical
                            ? bounds.getRight() - bounds.getLeft()
                            : bounds.getBottom() - bounds.getTop());
        }
    }

    private static final class Treatment implements SectionDecoration {
        final Paint mPaint = new Paint();
        SectionDrawBounds mBackground, mOverlay;

        @Override
        public void drawBackground(final Canvas canvas, final SectionDrawBounds bounds) {
            mBackground = bounds;
            canvas.drawColor(Color.GREEN);
        }

        @Override
        public void drawOverlay(final Canvas canvas, final SectionDrawBounds b) {
            mOverlay = b;
            mPaint.setColor(Color.CYAN);
            if (b.isVertical())
                canvas.drawRect(
                        b.getLeft() + 8, b.getTop(), b.getLeft() + 12, b.getBottom(), mPaint);
            else
                canvas.drawRect(b.getLeft(), b.getTop() + 8, b.getRight(), b.getTop() + 12, mPaint);
            final long local = b.getSectionStart() + 100 - b.getViewportStart();
            mPaint.setColor(Color.MAGENTA);
            if (b.isVertical())
                canvas.drawRect(b.getLeft(), TOP + local, b.getRight(), TOP + local + 2, mPaint);
            else canvas.drawRect(LEFT + local, b.getTop(), LEFT + local + 2, b.getBottom(), mPaint);
        }
    }

    private static final class Gallery
            implements ActivityAction<HarnessActivity>,
                    SectionLayoutLookup<Object>,
                    View.OnClickListener {
        final boolean mBridge, mVertical;
        final Treatment mTreatment = new Treatment();
        final Chapter mFeatured = new Chapter(true);
        SectionLayout mPolicy =
                SectionLayout.grid(2).withHeader(20).withFooter(30).withDecoration(mTreatment);
        ViewGroup mHost;
        RecyclerView mRecycler;
        PatternLayoutManager mManager;
        GridPatternView<SectionAdapter> mNative;
        RecyclerCards mRecyclerCards;
        NativeCards mNativeCards;
        long mFooterId;
        int mClicks;

        Gallery(final boolean bridge, final boolean vertical) {
            mBridge = bridge;
            mVertical = vertical;
        }

        @Override
        public SectionLayout layoutFor(final Object child) {
            return child == mRecyclerCards || child == mNativeCards
                    ? mPolicy
                    : SectionLayout.rows();
        }

        @Override
        public void onClick(final View v) {
            mClicks++;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            final GridPatternItemDefinition tile = new GridPatternItemDefinition(0, 0, 1, 1);
            final Chapter following = new Chapter(false);
            if (mBridge) {
                mRecycler = new RecyclerView(activity);
                mManager =
                        new PatternLayoutManager(
                                mVertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                                8,
                                1f,
                                Collections.singletonList(
                                        new GridPatternGroupDefinition(
                                                mVertical, Collections.singletonList(tile))));
                mRecycler.setLayoutManager(mManager);
                mRecycler.setItemAnimator(null);
                mRecyclerCards = new RecyclerCards(this, mFeatured);
                final ConcatAdapter.Config stable =
                        new ConcatAdapter.Config.Builder()
                                .setStableIdMode(
                                        ConcatAdapter.Config.StableIdMode.SHARED_STABLE_IDS)
                                .build();
                mRecycler.setAdapter(
                        new ConcatAdapter(
                                stable, mRecyclerCards, new RecyclerCards(this, following)));
                mHost = mRecycler;
            } else {
                final ViewGroup views =
                        (ViewGroup)
                                activity.getLayoutInflater()
                                        .inflate(
                                                R.layout.instrumented_sticky_gallery,
                                                activity.content(),
                                                false);
                mNative =
                        views.findViewById(
                                mVertical ? R.id.sticky_vertical : R.id.sticky_horizontal);
                views.removeView(mNative);
                mNative.addGridPatternGroupDefinition(Collections.singletonList(tile));
                mNativeCards = new NativeCards(this, mFeatured);
                final SectionAdapter adapter = new SectionAdapter(9, true);
                adapter.insertSection(0, mNativeCards);
                adapter.insertSection(1, new NativeCards(this, following));
                mNative.setAdapter(adapter);
                mNative.setItemAnimationsEnabled(false);
                mHost = mNative;
            }
            refresh();
            mHost.setPadding(LEFT, TOP, 11, 13);
            mHost.setBackgroundColor(Color.BLACK);
            mHost.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            activity.content().addView(mHost);
            size(128);
        }

        void refresh() {
            if (mRecycler == null) mNative.setSectionLayoutLookup(this);
            else mManager.setSectionLayoutLookup(this);
        }

        void size(final int breadth) {
            final int w = mVertical ? breadth + 20 : 236, h = mVertical ? 236 : breadth + 20;
            mHost.setLayoutParams(new FrameLayout.LayoutParams(w, h));
            mHost.measure(
                    View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            mHost.layout(0, 0, w, h);
        }

        Bitmap frame() {
            final Bitmap frame = drawFrame();
            assertNotNull(mTreatment.mBackground);
            assertSame(mTreatment.mBackground, mTreatment.mOverlay);
            return frame;
        }

        Bitmap drawFrame() {
            final Bitmap bmp =
                    Bitmap.createBitmap(
                            mHost.getWidth(), mHost.getHeight(), Bitmap.Config.ARGB_8888);
            mTreatment.mBackground = null;
            mTreatment.mOverlay = null;
            mHost.draw(new Canvas(bmp));
            return bmp;
        }

        void pixel(final Bitmap frame, final int along, final int across, final int color) {
            assertEquals(
                    color,
                    frame.getPixel(
                            LEFT + (mVertical ? across : along),
                            TOP + (mVertical ? along : across)));
        }

        View row(final int pos) {
            for (int i = 0; i < mHost.getChildCount(); i++) {
                final View view = mHost.getChildAt(i);
                if ((mRecycler == null
                                ? mNative.getPositionForView(view)
                                : mRecycler.getChildAdapterPosition(view))
                        == pos) return view;
            }
            throw new AssertionError("Missing row at " + pos);
        }

        int leading(final View view) {
            return mVertical ? view.getTop() - TOP : view.getLeft() - LEFT;
        }

        long id(final View view) {
            return mRecycler == null
                    ? mNative.getItemIdAtPosition(mNative.getPositionForView(view))
                    : mRecycler.getChildViewHolder(view).getItemId();
        }

        void tap(final int along, final int across) {
            final long down = SystemClock.uptimeMillis();
            for (final int action : new int[] {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
                final MotionEvent event =
                        MotionEvent.obtain(
                                down,
                                down + action,
                                action,
                                LEFT + (mVertical ? across : along),
                                TOP + (mVertical ? along : across),
                                0);
                try {
                    mHost.dispatchTouchEvent(event);
                } finally {
                    event.recycle();
                }
            }
        }

        View create(final ViewGroup parent, final int type) {
            if (type == FOOTER) {
                final FrameLayout footer = new FrameLayout(parent.getContext());
                footer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                footer.setBackgroundColor(Color.BLUE);
                final Button action = new Button(parent.getContext());
                action.setId(android.R.id.button1);
                action.setContentDescription(ACTION);
                action.setText("See all");
                action.setBackgroundColor(Color.TRANSPARENT);
                action.setFocusableInTouchMode(true);
                action.setOnClickListener(this);
                footer.addView(action, new FrameLayout.LayoutParams(-1, -1));
                return footer;
            }
            final TextView view = new TextView(parent.getContext());
            view.setFocusableInTouchMode(type == 0);
            view.setBackgroundColor(type == HEADER ? Color.YELLOW : Color.RED);
            return view;
        }
    }

    private static final class Chapter {
        final boolean mFeature;
        int mCount = 5;

        Chapter(final boolean feature) {
            mFeature = feature;
        }

        int type(final int pos) {
            if (!mFeature) return 0;
            if (pos == 0) return HEADER;
            return pos == mCount - 1 ? FOOTER : 0;
        }

        long id(final int pos) {
            return mFeature ? (type(pos) == FOOTER ? 999 : pos) : 1000L + pos;
        }
    }

    private static final class NativeCards extends IncrementalAdapter {
        final Gallery mGallery;
        final Chapter mChapter;

        NativeCards(final Gallery gallery, final Chapter chapter) {
            mGallery = gallery;
            mChapter = chapter;
        }

        @Override
        public int getCount() {
            return mChapter.mCount;
        }

        @Override
        public Long getItem(final int pos) {
            return mChapter.id(pos);
        }

        @Override
        public long getItemId(final int pos) {
            return mChapter.id(pos);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getViewTypeCount() {
            return 3;
        }

        @Override
        public int getItemViewType(final int pos) {
            return mChapter.type(pos);
        }

        @Override
        public View getView(final int pos, final View recycled, final ViewGroup host) {
            return recycled == null ? mGallery.create(host, mChapter.type(pos)) : recycled;
        }
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(final View view) {
            super(view);
        }
    }

    private static final class RecyclerCards extends RecyclerView.Adapter<Holder> {
        final Gallery mGallery;
        final Chapter mChapter;

        RecyclerCards(final Gallery gallery, final Chapter chapter) {
            mGallery = gallery;
            mChapter = chapter;
            setHasStableIds(true);
        }

        @Override
        public int getItemCount() {
            return mChapter.mCount;
        }

        @Override
        public int getItemViewType(final int pos) {
            return mChapter.type(pos);
        }

        @Override
        public long getItemId(final int pos) {
            return mChapter.id(pos);
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup host, final int type) {
            return new Holder(mGallery.create(host, type));
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int pos) {}
    }
}
