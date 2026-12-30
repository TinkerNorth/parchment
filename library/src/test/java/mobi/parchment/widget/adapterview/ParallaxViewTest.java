// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import androidx.test.core.app.ApplicationProvider;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;

@RunWith(RobolectricTestRunner.class)
public final class ParallaxViewTest {
    private static final int VIEWPORT = 200;
    private final Context mContext = ApplicationProvider.getApplicationContext();
    private final ParallaxView mStage = new ParallaxView(mContext);
    private final CountingBackground mBackground = new CountingBackground(mContext);
    private final ListView<Rows> mForeground = onScreenList();

    private ListView<Rows> onScreenList() {
        final ViewGroup root =
                (ViewGroup) View.inflate(mContext, R.layout.attribute_parsing_snap_positions, null);
        final ListView<Rows> list = root.findViewById(R.id.snap_position_on_screen);
        root.removeView(list);
        return list;
    }

    @Test
    public void attachedMotionPreferenceFollowsBothChangesToTheSystemAnimationScale() {
        final ContentResolver resolver = mContext.getContentResolver();
        final String setting = Settings.Global.ANIMATOR_DURATION_SCALE;
        final String initial = Settings.Global.getString(resolver, setting);
        final ParallaxMotionPreference motion = new ParallaxMotionPreference(mStage);
        motion.observe();
        try {
            Settings.Global.putFloat(resolver, setting, 0f);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertThat(motion.isEnabled()).isFalse();
            Settings.Global.putFloat(resolver, setting, 1f);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertThat(motion.isEnabled()).isTrue();
        } finally {
            motion.stop();
            Settings.Global.putString(resolver, setting, initial);
        }
    }

    @Test
    public void missingPlaneLeavesANeutralStageAndCanBeSuppliedLater() {
        layout();
        assertThat(mStage.getChildCount()).isZero();
        mBackground.setAdapter(new Rows(6, 100));
        mStage.addView(mBackground);
        layout();
        assertThat(mBackground.getChildCount()).isZero();
        mStage.addView(mForeground);
        mForeground.setAdapter(new Rows(6, 100));
        layout();
        assertThat(mBackground.getChildCount()).isPositive();
        mStage.removeView(mForeground);
        layout();
        assertThat(mBackground.getChildCount()).isZero();
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsAChildThatIsNotAnAdapterViewport() {
        mStage.addView(new View(mContext));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsPlanesWithDifferentScrollDirections() {
        final ViewGroup inflated =
                (ViewGroup) View.inflate(mContext, R.layout.wrap_content_horizontal_list, null);
        final View horizontal = inflated.findViewById(R.id.wrap_content_view);
        inflated.removeView(horizontal);
        mStage.addView(mBackground);
        mStage.addView(horizontal);
    }

    @Test(expected = IllegalStateException.class)
    public void rejectsAThirdPlane() {
        pair(new Rows(1, 80), new Rows(1, 100));
        mStage.addView(new ListView<>(mContext));
    }

    @Test
    public void onlyForegroundDeterminesTheWrapContentSize() {
        mStage.setPadding(3, 7, 11, 13);
        mBackground.setAdapter(new Rows(3, 450));
        mForeground.setAdapter(new Rows(3, 60));
        mStage.addView(mBackground);
        final FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(70, 90);
        params.setMargins(2, 3, 5, 7);
        mStage.addView(mForeground, params);
        final int atMost = View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.AT_MOST);
        mStage.measure(atMost, atMost);
        assertThat(mStage.getMeasuredWidth()).isEqualTo(91);
        assertThat(mStage.getMeasuredHeight()).isEqualTo(120);
        assertThat(mBackground.getMeasuredWidth()).isEqualTo(77);
        assertThat(mBackground.getMeasuredHeight()).isEqualTo(100);
    }

    @Test
    public void matchParentForegroundExpandsToTheResolvedMinimumHostBreadth() {
        final Rows narrow = new Rows(3, 50);
        narrow.mWidth = 48;
        mStage.setMinimumWidth(190);
        mStage.setPadding(3, 0, 7, 0);
        mStage.addView(mBackground);
        mStage.addView(mForeground);
        mForeground.setAdapter(narrow);
        final int width = View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.AT_MOST);
        final int height = View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY);
        mStage.measure(width, height);
        assertThat(mStage.getMeasuredWidth()).isEqualTo(190);
        assertThat(mForeground.getMeasuredWidth()).isEqualTo(180);
        assertThat(mBackground.getMeasuredWidth()).isEqualTo(180);
    }

    @Test
    public void passivePlaneRejectsTouchKeysAccessibilityAndSelectionAndRecoversOnRemoval() {
        mBackground.setFocusableInTouchMode(true);
        mBackground.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        mBackground.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        pair(new Rows(8, 80), new Rows(8, 100));
        assertThat(mBackground.isFocusable()).isFalse();
        assertThat(mBackground.getImportantForAccessibility())
                .isEqualTo(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        assertThat(mBackground.getDescendantFocusability())
                .isEqualTo(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        final MotionEvent touch = MotionEvent.obtain(10, 10, MotionEvent.ACTION_DOWN, 20, 20, 0);
        try {
            assertThat(mBackground.dispatchTouchEvent(touch)).isFalse();
        } finally {
            touch.recycle();
        }
        final KeyEvent down = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN);
        assertThat(mBackground.dispatchKeyEvent(down)).isFalse();
        assertThat(
                        mBackground.performAccessibilityAction(
                                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
                .isFalse();
        mBackground.setSelection(1);
        assertThat(mBackground.getSelectedItemPosition()).isNotEqualTo(1);
        mStage.removeView(mBackground);
        assertThat(mBackground.isFocusableInTouchMode()).isTrue();
        assertThat(mBackground.isFocusable()).isTrue();
        assertThat(mBackground.getImportantForAccessibility())
                .isEqualTo(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        assertThat(mBackground.getDescendantFocusability())
                .isEqualTo(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        final FrameLayout ordinaryHost = new FrameLayout(mContext);
        ordinaryHost.addView(mBackground);
        final int exact = View.MeasureSpec.makeMeasureSpec(VIEWPORT, View.MeasureSpec.EXACTLY);
        ordinaryHost.measure(exact, exact);
        ordinaryHost.layout(0, 0, VIEWPORT, VIEWPORT);
        mBackground.setSelection(1);
        assertThat(mBackground.getSelectedItemPosition()).isEqualTo(1);
    }

    @Test
    public void backgroundMovesInTheSameFrameWhilePublicScrollEventsBelongToTheForeground() {
        final ScrollReport front = new ScrollReport();
        final ScrollReport back = new ScrollReport();
        mForeground.setOnScrollListener(front);
        mBackground.setOnScrollListener(back);
        pair(new Rows(12, 80), new Rows(12, 100));
        mStage.scrollTo(0, 9);
        assertThat(
                        mForeground.performAccessibilityAction(
                                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
                .isTrue();
        assertThat(front.mDistance).isEqualTo(-VIEWPORT);
        assertThat(back.mDistance).isZero();
        assertThat(back.mStates).isZero();
        assertThat(mBackground.getFirstVisiblePosition()).isGreaterThan(0);
        assertThat(mStage.getScrollY()).isEqualTo(9);
    }

    @Test
    public void reducedMotionHoldsTheAlignedPoseInsideAnOversizedScene() {
        pair(new Rows(1, 320), new Rows(1, 600));
        mStage.setMotionEnabled(false);
        layout();
        final int aligned = mBackground.getChildAt(0).getTop();
        assertThat(aligned).isEqualTo(-60);
        assertThat(
                        mForeground.performAccessibilityAction(
                                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
                .isTrue();
        assertThat(mBackground.getChildAt(0).getTop()).isEqualTo(aligned);
        mStage.setMotionEnabled(true);
        layout();
        assertThat(mBackground.getChildAt(0).getTop()).isEqualTo(-60);
        assertThat(
                        mForeground.performAccessibilityAction(
                                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
                .isTrue();
        assertThat(mBackground.getChildAt(0).getTop()).isEqualTo(-120);
    }

    @Test
    public void foregroundMotionOnlyInvalidatesBackgroundWhenItsPoseChanges() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        activity.setContentView(mStage);
        pair(new Rows(1, 320), new Rows(1, 600));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        mStage.setMotionEnabled(false);
        layout();
        final AbstractAdapterView<?, ?> foreground = mForeground;
        mBackground.mInvalidations = 0;
        mBackground.mDescendantInvalidations = 0;
        for (int step = 0; step < 48; step++) {
            assertThat(foreground.scrollForInput(-2)).isEqualTo(-2);
        }
        assertThat(mBackground.getChildAt(0).getTop()).isEqualTo(-60);
        assertThat(mBackground.mInvalidations).isZero();
        assertThat(mBackground.mDescendantInvalidations).isZero();
        mStage.setMotionEnabled(true);
        layout();
        final int continuousTopBefore = mBackground.getChildAt(0).getTop();
        mBackground.mInvalidations = 0;
        mBackground.mDescendantInvalidations = 0;
        foreground.scrollForInput(-20);
        assertThat(mBackground.getChildAt(0).getTop()).isLessThan(continuousTopBefore);
        assertThat(mBackground.mInvalidations).isZero();
        assertThat(mBackground.mDescendantInvalidations).isPositive();
        mStage.setOptions(
                new ParallaxOptions.Builder()
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .build());
        layout();
        final int isolatedTopBefore = mBackground.getChildAt(0).getTop();
        mBackground.mInvalidations = 0;
        foreground.scrollForInput(-20);
        assertThat(mBackground.getChildAt(0).getTop()).isLessThan(isolatedTopBefore);
        assertThat(mBackground.mInvalidations).isPositive();
    }

    @Test
    public void endsTogetherClearsTheBackgroundUntilCorrespondenceIsRestored() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
        activity.setContentView(mStage);
        final ParallaxOptions.Builder builder =
                new ParallaxOptions.Builder().edges(ParallaxOptions.Edges.ENDS_TOGETHER);
        mStage.setOptions(builder.build());
        pair(new Rows(2, VIEWPORT), new Rows(2, VIEWPORT));
        assertThat(mBackground.getChildCount()).isOne();
        mStage.setOptions(builder.sceneMap(ParallaxSceneMap.byPosition(new int[] {0})).build());
        layout();
        assertThat(mBackground.getChildCount()).isZero();
        mStage.setOptions(builder.sceneMap(ParallaxSceneMap.byPosition(new int[] {0, 1})).build());
        layout();
        assertThat(mBackground.getChildCount()).isOne();
        assertThat(mForeground.scrollByPixels(VIEWPORT)).isEqualTo(VIEWPORT);
        mStage.setOptions(builder.sceneMap(ParallaxSceneMap.byPosition(new int[] {0, -1})).build());
        layout();
        assertThat(mBackground.getChildCount()).isZero();
        assertThat(mForeground.getFirstVisiblePosition()).isOne();
    }

    @Test
    public void changingOnlyTheSceneClipOrClearingTheLastCellInvalidatesThePlane() {
        pair(new Rows(1, 80), new Rows(1, 100));
        final AbstractAdapterView<?, ?> plane = mBackground;
        plane.placeScene(0, 60, false, false, 100);
        final View row = mBackground.getChildAt(0);
        mBackground.mInvalidations = 0;
        plane.placeScene(0, 60, true, false, 100);
        assertThat(mBackground.getChildAt(0)).isSameAs(row);
        assertThat(row.getTop()).isEqualTo(60);
        assertThat(mBackground.mInvalidations).isPositive();
        row.setLayoutParams(new ViewGroup.LayoutParams(90, 80));
        mBackground.mInvalidations = 0;
        layout();
        assertThat(mBackground.getChildAt(0)).isSameAs(row);
        assertThat(row.getWidth()).isEqualTo(90);
        assertThat(mBackground.mInvalidations).isPositive();
        mBackground.mInvalidations = 0;
        plane.clearScene();
        assertThat(mBackground.getChildCount()).isZero();
        assertThat(mBackground.mInvalidations).isPositive();
        mBackground.mInvalidations = 0;
        plane.clearScene();
        assertThat(mBackground.mInvalidations).isZero();
    }

    @Test
    public void idleAdapterRebindAndReplacementReachTheBackgroundWithoutMovingForeground() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setContentView(mStage);
        final Rows original = new Rows(4, 100);
        pair(original, new Rows(4, 140));
        final int before = mForeground.getChildAt(0).getTop();
        mBackground.mInvalidations = 0;
        original.mRevision = 2;
        original.notifyItemRangeChanged(0, 1, "changed");
        layout();
        assertThat(mBackground.getChildAt(0).getTag()).isEqualTo(2);
        assertThat(mBackground.mInvalidations).isPositive();
        final Rows replacement = new Rows(4, 75);
        replacement.mRevision = 3;
        mBackground.mInvalidations = 0;
        mBackground.setAdapter(replacement);
        layout();
        assertThat(mBackground.getChildAt(0).getTag()).isEqualTo(3);
        assertThat(mBackground.getChildAt(0).getHeight()).isEqualTo(75);
        assertThat(mBackground.mInvalidations).isPositive();
        assertThat(mForeground.getChildAt(0).getTop()).isEqualTo(before);
        mForeground.setAdapter(null);
        layout();
        assertThat(mBackground.getChildCount()).isZero();
    }

    @Test
    public void backgroundReplacementDuringBindingLeavesOnlyTheNewGeneration() {
        final Rows replacement = new Rows(4, 90);
        replacement.mRevision = 9;
        final Rows original = new Rows(4, 100);
        original.mReplaceOnBind = replacement;
        original.mBackground = mBackground;
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setContentView(mStage);
        pair(original, new Rows(4, 110));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        layout();
        assertThat(mBackground.getAdapter()).isSameAs(replacement);
        assertThat(mBackground.getChildCount()).isPositive();
        for (int index = 0; index < mBackground.getChildCount(); index++) {
            assertThat(mBackground.getChildAt(index).getTag()).isEqualTo(9);
        }
    }

    @Test
    public void foregroundReplacementFromAKeyLookupDiscardsTheIncompleteMap() {
        final Rows front = new Rows(4, 100);
        final Rows replacement = new Rows(1, 200);
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setContentView(mStage);
        pair(new Rows(4, 100), front);
        front.mReplaceOnKey = replacement;
        front.mKeyPlane = mForeground;
        final ParallaxSceneMap keys = new ParallaxSceneMap(new long[] {0}, new long[] {2});
        mStage.setOptions(
                new ParallaxOptions.Builder()
                        .sceneMap(keys)
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .build());
        layout();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        layout();
        assertThat(mForeground.getAdapter()).isSameAs(replacement);
        assertThat(mBackground.getChildCount()).isOne();
        assertThat(mBackground.getPositionForView(mBackground.getChildAt(0))).isEqualTo(2);
    }

    @Test
    public void switchingPresentationInsideABindCannotPaintTheOldStrip() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setContentView(mStage);
        final Rows back = new Rows(4, 50);
        back.mStage = mStage;
        back.mOptionsOnBind =
                new ParallaxOptions.Builder()
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .build();
        pair(back, new Rows(4, 100));
        assertThat(mBackground.getChildCount()).isZero();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        layout();
        assertThat(mBackground.getChildCount()).isOne();
    }

    private void pair(final Rows back, final Rows front) {
        mBackground.setAdapter(back);
        mForeground.setAdapter(front);
        mStage.addView(mBackground);
        mStage.addView(mForeground);
        layout();
    }

    private void layout() {
        final int exactly = View.MeasureSpec.makeMeasureSpec(VIEWPORT, View.MeasureSpec.EXACTLY);
        mStage.measure(exactly, exactly);
        mStage.layout(0, 0, VIEWPORT, VIEWPORT);
    }

    private static final class ScrollReport implements OnScrollListener {
        private int mDistance;
        private int mStates;

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {
            mDistance += displacement;
        }

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState state) {
            mStates++;
        }
    }

    private static final class CountingBackground extends ListView<Rows> {
        private int mInvalidations;
        private int mDescendantInvalidations;

        CountingBackground(final Context context) {
            super(context);
        }

        @Override
        public void invalidate() {
            mInvalidations++;
            super.invalidate();
        }

        @Override
        public void onDescendantInvalidated(final View child, final View target) {
            mDescendantInvalidations++;
            super.onDescendantInvalidated(child, target);
        }
    }

    private static final class Rows extends IncrementalAdapter implements FixedItemExtentProvider {
        private final int mCount;
        private final int mSize;
        private int mRevision;
        private int mWidth = ViewGroup.LayoutParams.MATCH_PARENT;
        private ListView<Rows> mBackground;
        private Rows mReplaceOnBind;
        private Rows mReplaceOnKey;
        private ListView<Rows> mKeyPlane;
        private ParallaxView mStage;
        private ParallaxOptions mOptionsOnBind;

        Rows(final int count, final int size) {
            mCount = count;
            mSize = size;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            if (mReplaceOnKey != null) {
                final Rows replacement = mReplaceOnKey;
                mReplaceOnKey = null;
                mKeyPlane.setAdapter(replacement);
            }
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return mSize;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            final View row = convert == null ? new View(parent.getContext()) : convert;
            row.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mSize));
            row.setTag(mRevision);
            if (mOptionsOnBind != null) {
                final ParallaxOptions options = mOptionsOnBind;
                mOptionsOnBind = null;
                mStage.setOptions(options);
            }
            if (mReplaceOnBind != null) {
                final Rows replacement = mReplaceOnBind;
                mReplaceOnBind = null;
                mBackground.setAdapter(replacement);
            }
            return row;
        }

        @Override
        public View getView(
                final int position, final View row, final ViewGroup parent, final Object payload) {
            return getView(position, row, parent);
        }
    }
}
