// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import mobi.parchment.recyclerview.internal.PatternFocusMemory;
import mobi.parchment.recyclerview.internal.PatternFocusNavigator;
import mobi.parchment.recyclerview.internal.PatternReducedMotion;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.ViewportState;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

/**
 * Deterministic chaos, soak, focus-matrix, reduced-motion zero-IPC, and async empty-frame policy
 * restoration tests for {@link PatternLayoutManager} and its internal collaborators.
 */
@RunWith(RobolectricTestRunner.class)
public final class PatternLayoutManagerChaosSoakTest {
    private static final int MAX_PARCEL_BYTES = 32_768;

    @Test
    public void
            restoredPolicyAnchorSurvivesInitialAsyncEmptyFramesAndRestoresFocusWhenDataArrives() {
        final Activity firstActivity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout firstRoot = new FrameLayout(firstActivity);
        firstActivity.setContentView(firstRoot);
        final RecyclerView firstRv = new RecyclerView(firstActivity);
        firstRv.setItemAnimator(null);
        final PatternLayoutManager firstLayout = singleTileManager(RecyclerView.VERTICAL);
        final SectionAdapter s1 = new SectionAdapter(1000L, 12);
        final SectionAdapter s2 = new SectionAdapter(2000L, 20);
        final ConcatAdapter concat1 =
                new ConcatAdapter(
                        new ConcatAdapter.Config.Builder()
                                .setIsolateViewTypes(false)
                                .setStableIdMode(
                                        ConcatAdapter.Config.StableIdMode.SHARED_STABLE_IDS)
                                .build(),
                        s1,
                        s2);
        final SectionLayoutLookup<RecyclerView.Adapter<?>> lookup = new TwoSectionLookup(s1);
        firstLayout.setSectionLayoutLookup(lookup);
        firstRv.setLayoutManager(firstLayout);
        firstRv.setAdapter(concat1);
        firstRoot.addView(firstRv, new FrameLayout.LayoutParams(200, 300));
        measureAndLayout(firstRv, 200, 300);

        // Scroll deep into section 2 and focus a descendant button inside item 16 (s2 index 4).
        firstLayout.scrollToPositionWithOffset(16, 0);
        measureAndLayout(firstRv, 200, 300);
        final View target16 = firstLayout.findViewByPosition(16);
        assertThat(target16).isNotNull();
        final Button action16 = target16.findViewById(android.R.id.button1);
        assertThat(action16.requestFocus()).isTrue();
        assertThat(firstRv.findFocus()).isSameAs(action16);
        final long expectedOffset = firstLayout.getScrollOffsetPixels();
        assertThat(expectedOffset).isPositive();

        // Parcel round-trip saved instance state.
        final Parcelable saved = roundTripParcel(firstLayout.onSaveInstanceState());

        // Recreate with an initially EMPTY async/Paging 3 adapter (mCount == 0 for 3 frames).
        final Activity secondActivity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout secondRoot = new FrameLayout(secondActivity);
        secondActivity.setContentView(secondRoot);
        final RecyclerView secondRv = new RecyclerView(secondActivity);
        secondRv.setItemAnimator(null);
        final PatternLayoutManager secondLayout = singleTileManager(RecyclerView.VERTICAL);
        final SectionAdapter async1 = new SectionAdapter(1000L, 0);
        final SectionAdapter async2 = new SectionAdapter(2000L, 0);
        final ConcatAdapter concat2 =
                new ConcatAdapter(
                        new ConcatAdapter.Config.Builder()
                                .setIsolateViewTypes(false)
                                .setStableIdMode(
                                        ConcatAdapter.Config.StableIdMode.SHARED_STABLE_IDS)
                                .build(),
                        async1,
                        async2);
        secondLayout.setSectionLayoutLookup(new TwoSectionLookup(async1));
        secondRv.setLayoutManager(secondLayout);
        secondRv.setAdapter(concat2);
        secondLayout.onRestoreInstanceState(saved);
        secondRoot.addView(secondRv, new FrameLayout.LayoutParams(200, 300));

        // Run three consecutive empty frames — mPolicyAnchor MUST NOT be clobbered!
        for (int emptyFrame = 0; emptyFrame < 3; emptyFrame++) {
            measureAndLayout(secondRv, 200, 300);
            assertThat(secondRv.getChildCount()).isZero();
        }
        // Even a nested save during the empty frames must retain policyAnchor in the Bundle.
        final Bundle midEmptySave = roundTripParcel(secondLayout.onSaveInstanceState());
        assertThat(midEmptySave.getBundle("policyAnchor")).isNotNull();

        // Async data finally arrives (Paging 3 emit / repository callback).
        async1.setCount(12);
        async2.setCount(20);
        measureAndLayout(secondRv, 200, 300);

        final View restored16 = secondLayout.findViewByPosition(16);
        assertThat(restored16).isNotNull();
        assertThat(secondRv.getChildViewHolder(restored16).getItemId()).isEqualTo(2004L);
        assertThat(secondRv.findFocus()).isSameAs(restored16.findViewById(android.R.id.button1));
        assertThat(secondLayout.getScrollOffsetPixels()).isEqualTo(expectedOffset);
    }

    @Test
    public void liveNonEmptyToEmptyTransitionClearsStalePolicyAnchor() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.getApplicationInfo().flags |= android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL;
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        final RecyclerView rv = new RecyclerView(activity);
        rv.setItemAnimator(null);
        final PatternLayoutManager layout = singleTileManager(RecyclerView.VERTICAL);
        final SectionAdapter adapter = new SectionAdapter(500L, 24);
        layout.setSectionLayoutLookup(new SingleSectionLookup(SectionLayout.grid(2)));
        rv.setLayoutManager(layout);
        rv.setAdapter(adapter);
        root.addView(rv, new FrameLayout.LayoutParams(200, 300));
        measureAndLayout(rv, 200, 300);

        // Scroll deep, swap section lookup (captures a live non-restored policy anchor), then
        // explicitly clear the adapter (N -> 0) before the lookup swap lays out.
        rv.scrollBy(0, 600);
        layout.setSectionLayoutLookup(new SingleSectionLookup(SectionLayout.rows()));
        adapter.setCount(0);
        measureAndLayout(rv, 200, 300);
        assertThat(rv.getChildCount()).isZero();

        // Saved state after live non-empty -> empty clear must NOT carry a stale policyAnchor.
        final Bundle afterClear = (Bundle) layout.onSaveInstanceState();
        assertThat(afterClear.getBundle("policyAnchor")).isNull();

        // Repopulating after an explicit clear starts cleanly without stale policy-anchor jumps.
        adapter.setCount(24);
        measureAndLayout(rv, 200, 300);
        assertThat(rv.getChildCount()).isPositive();
        assertThat(layout.getScrollOffsetPixels()).isGreaterThanOrEqualTo(0L);
    }

    @Test
    public void onFocusSearchFailedMatrixAcrossAxesRtlAndReverseLayoutWithoutLoopsOrLeaks() {
        for (final boolean vertical : new boolean[] {true, false}) {
            for (final boolean rtl : new boolean[] {false, true}) {
                for (final boolean reverse : new boolean[] {false, true}) {
                    // 1. Verify PatternFocusNavigator.resolveSearchStep aligns with FocusFinder &
                    // AndroidX LinearLayoutManager physical reading order across all 8 configs.
                    final int expectedForward =
                            vertical
                                    ? (reverse ? -1 : 1)
                                    : (rtl ? (reverse ? 1 : -1) : (reverse ? -1 : 1));
                    assertThat(
                                    PatternFocusNavigator.resolveSearchStep(
                                            View.FOCUS_FORWARD, vertical, reverse, rtl))
                            .as("FOCUS_FORWARD v=%s rtl=%s rev=%s", vertical, rtl, reverse)
                            .isEqualTo(expectedForward);
                    assertThat(
                                    PatternFocusNavigator.resolveSearchStep(
                                            View.FOCUS_BACKWARD, vertical, reverse, rtl))
                            .as("FOCUS_BACKWARD v=%s rtl=%s rev=%s", vertical, rtl, reverse)
                            .isEqualTo(-expectedForward);
                    // Orthogonal directions always return 0.
                    final int orthogonal = vertical ? View.FOCUS_LEFT : View.FOCUS_UP;
                    assertThat(
                                    PatternFocusNavigator.resolveSearchStep(
                                            orthogonal, vertical, reverse, rtl))
                            .isZero();

                    // 2. Real RecyclerView traversal across a >1-viewport non-focusable gap.
                    // Items: 0..19, each 100px along scroll axis in a 200px viewport.
                    // Focusable ONLY at positions 4, 8, 12 (gap of 3 non-focusable items = 300px >
                    // 200px viewport between focusable tiles!).
                    final Activity activity =
                            Robolectric.buildActivity(Activity.class).setup().get();
                    activity.getApplicationInfo().flags |=
                            android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL;
                    final FrameLayout root = new FrameLayout(activity);
                    activity.setContentView(root);
                    final RecyclerView rv = new RecyclerView(activity);
                    rv.setItemAnimator(null);
                    rv.setLayoutDirection(
                            rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
                    final PatternLayoutManager layout =
                            singleTileManager(
                                    vertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL);
                    layout.setReverseLayout(reverse);
                    final GapFocusAdapter adapter = new GapFocusAdapter(20, 4, 8, 12);
                    rv.setLayoutManager(layout);
                    rv.setAdapter(adapter);
                    final int width = vertical ? 100 : 200;
                    final int height = vertical ? 200 : 100;
                    root.addView(rv, new FrameLayout.LayoutParams(width, height));
                    measureAndLayout(rv, width, height);
                    assertThat(layout.getLayoutDirection())
                            .as("Resolved layout direction rtl=%s", rtl)
                            .isEqualTo(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);

                    // Position item 8 cleanly inside the viewport and focus it.
                    layout.scrollToPositionWithOffset(8, 0);
                    measureAndLayout(rv, width, height);
                    final View tile8 = layout.findViewByPosition(8);
                    assertThat(tile8).isNotNull();
                    assertThat(tile8.requestFocus()).isTrue();

                    // FOCUS_FORWARD must cross the 3-item non-focusable gap in the exact
                    // FocusFinder direction (12 when expectedForward > 0, 4 when < 0) without
                    // leaving non-visible intermediate gap items attached.
                    final int expectedTarget = expectedForward > 0 ? 12 : 4;
                    final View next = rv.focusSearch(tile8, View.FOCUS_FORWARD);
                    assertThat(next)
                            .as("focusSearch forward v=%s rtl=%s rev=%s", vertical, rtl, reverse)
                            .isNotNull();
                    assertThat(layout.getPosition(next)).isEqualTo(expectedTarget);
                    // Intermediate non-focusable gap tiles (9, 10, 11 or 5, 6, 7) must not leak.
                    final int midGap = expectedForward > 0 ? 10 : 6;
                    assertThat(layout.findViewByPosition(midGap)).isNull();

                    // Re-center on 8 and verify FOCUS_BACKWARD finds the opposite focusable tile.
                    layout.scrollToPositionWithOffset(8, 0);
                    measureAndLayout(rv, width, height);
                    final View tile8Again = layout.findViewByPosition(8);
                    assertThat(tile8Again).isNotNull();
                    assertThat(tile8Again.requestFocus()).isTrue();
                    final View prev = rv.focusSearch(tile8Again, View.FOCUS_BACKWARD);
                    assertThat(prev)
                            .as("focusSearch backward v=%s rtl=%s rev=%s", vertical, rtl, reverse)
                            .isNotNull();
                    assertThat(layout.getPosition(prev)).isEqualTo(expectedForward > 0 ? 4 : 12);
                }
            }
        }
    }

    @Test
    @Config(sdk = 35)
    public void reducedMotionApi26PlusUsesProcessLocalValueAnimatorWithZeroContentResolverIpc() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final Context forbiddenResolverContext =
                new ContextWrapper(activity) {
                    @Override
                    public Context getApplicationContext() {
                        return this;
                    }

                    @Override
                    public ContentResolver getContentResolver() {
                        throw new AssertionError("Unexpected ContentResolver IPC on API 26+");
                    }
                };
        final View host = new View(forbiddenResolverContext);
        final PatternReducedMotion monitor = new PatternReducedMotion();
        final float originalScale = ValueAnimator.getDurationScale();
        try {
            monitor.attach(host);
            setAnimatorScale(1f);
            for (int i = 0; i < 100; i++) {
                assertThat(monitor.isReducedMotion(host)).isFalse();
            }
            setAnimatorScale(0f);
            for (int i = 0; i < 100; i++) {
                assertThat(monitor.isReducedMotion(host)).isTrue();
            }
            setAnimatorScale(1f);
            assertThat(monitor.isReducedMotion(host)).isFalse();
            monitor.detach();
        } finally {
            setAnimatorScale(originalScale);
        }
    }

    @Test
    @Config(sdk = 25)
    public void reducedMotionApi25CachesViaSingleContentObserverAndUnregistersOnDetach() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final ContentResolver resolver = activity.getApplicationContext().getContentResolver();
        final Uri uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE);
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f);

        final View host = new View(activity);
        final PatternReducedMotion monitor = new PatternReducedMotion();
        try {
            final int beforeObservers = shadowOf(resolver).getContentObservers(uri).size();
            monitor.attach(host);
            final Collection<ContentObserver> afterAttach =
                    shadowOf(resolver).getContentObservers(uri);
            assertThat(afterAttach.size()).isEqualTo(beforeObservers + 1);
            assertThat(monitor.isReducedMotion(host)).isFalse();

            // Mutate setting WITHOUT notifying observer -> cached value stays false (0 per-frame
            // IPC reads!).
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
            for (int i = 0; i < 50; i++) {
                assertThat(monitor.isReducedMotion(host)).isFalse();
            }

            // Deliver ContentObserver push -> cache refreshes once and reports true.
            for (final ContentObserver observer : afterAttach) {
                observer.onChange(false);
            }
            assertThat(monitor.isReducedMotion(host)).isTrue();

            // Detaching must unregister the observer cleanly.
            monitor.detach();
            assertThat(shadowOf(resolver).getContentObservers(uri).size())
                    .isEqualTo(beforeObservers);
        } finally {
            monitor.detach();
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        }
    }

    @Test
    public void focusMemoryPureJvmFsmClearsStableIdOnRemovalAndPreservesStableIdOnItemsChanged() {
        final PatternFocusMemory memory = new PatternFocusMemory();
        memory.remember(10, 1010L, android.R.id.button1, false);
        assertThat(memory.hasMemory()).isTrue();
        assertThat(memory.position()).isEqualTo(10);
        assertThat(memory.id()).isEqualTo(1010L);
        assertThat(memory.descendantId()).isEqualTo(android.R.id.button1);
        assertThat(memory.isRow()).isFalse();

        // Removing items strictly before position shifts position while preserving ID.
        memory.onItemsRemoved(2, 3);
        assertThat(memory.position()).isEqualTo(7);
        assertThat(memory.id()).isEqualTo(1010L);

        // Inserting items at or before position shifts position forward.
        memory.onItemsAdded(7, 2);
        assertThat(memory.position()).isEqualTo(9);
        assertThat(memory.id()).isEqualTo(1010L);

        // Moving the focused range updates position.
        memory.onItemsMoved(8, 2, 3);
        assertThat(memory.position()).isEqualTo(3);
        assertThat(memory.id()).isEqualTo(1010L);

        // notifyDataSetChanged clears stale positional index when stable ID exists while retaining
        // stable ID so focus resolves by identity rather than stale slot.
        memory.onItemsChanged();
        assertThat(memory.position()).isEqualTo(RecyclerView.NO_POSITION);
        assertThat(memory.id()).isEqualTo(1010L);
        assertThat(memory.descendantId()).isEqualTo(android.R.id.button1);

        // Removing the focused item itself clears position, id, descendantId, and isRow completely.
        memory.remember(5, 505L, android.R.id.button2, false);
        memory.onItemsRemoved(4, 3);
        assertThat(memory.hasMemory()).isFalse();
        assertThat(memory.position()).isEqualTo(RecyclerView.NO_POSITION);
        assertThat(memory.id()).isEqualTo(RecyclerView.NO_ID);
        assertThat(memory.descendantId()).isEqualTo(View.NO_ID);
        assertThat(memory.isRow()).isFalse();

        // Save/restore round-trip into Bundle.
        memory.remember(14, 9014L, android.R.id.button1, false);
        final Bundle bundle = new Bundle();
        memory.saveTo(bundle, null, null);
        final PatternFocusMemory restored = new PatternFocusMemory();
        restored.restoreFrom(bundle, false);
        assertThat(restored.position()).isEqualTo(14);
        assertThat(restored.id()).isEqualTo(9014L);
        assertThat(restored.descendantId()).isEqualTo(android.R.id.button1);
        assertThat(restored.isRestorePending()).isTrue();
    }

    @Test
    public void seededChaosSoakOverSectionedAndLargePatternsMaintainsInvariantsAndBoundedParcel() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.getApplicationInfo().flags |= android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL;
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        final RecyclerView rv = new RecyclerView(activity);
        rv.setItemAnimator(null);
        PatternLayoutManager layout = singleTileManager(RecyclerView.VERTICAL);
        final MutableAdapter primary = new MutableAdapter(1_000L, 40);
        final MutableAdapter secondary = new MutableAdapter(500_000L, 30);
        final ConcatAdapter concat =
                new ConcatAdapter(
                        new ConcatAdapter.Config.Builder()
                                .setIsolateViewTypes(false)
                                .setStableIdMode(
                                        ConcatAdapter.Config.StableIdMode.SHARED_STABLE_IDS)
                                .build(),
                        primary,
                        secondary);
        final SectionLayoutLookup<RecyclerView.Adapter<?>> lookup =
                new SectionLayoutLookup<RecyclerView.Adapter<?>>() {
                    @Override
                    public SectionLayout layoutFor(final RecyclerView.Adapter<?> child) {
                        if (child == primary) {
                            return SectionLayout.grid(2).withPinnedHeader(48);
                        }
                        return SectionLayout.rows();
                    }
                };
        rv.setLayoutManager(layout);
        rv.setAdapter(concat);
        root.addView(rv, new FrameLayout.LayoutParams(240, 320));
        measureAndLayout(rv, 240, 320);

        final Random rng = new Random(0x5041524348L);
        boolean usingSectionLookup = false;
        boolean usingConcat = true;
        boolean reverseLayout = false;
        boolean stackFromEnd = false;
        final MutableAdapter hugeAdapter = new MutableAdapter(2_000_000L, 100_000);

        for (int step = 0; step < 240; step++) {
            final int op = rng.nextInt(14);
            switch (op) {
                case 0: // Scroll delta
                    rv.scrollBy(0, rng.nextInt(900) - 450);
                    break;
                case 1: // Instant jump
                    final int total = rv.getAdapter() != null ? rv.getAdapter().getItemCount() : 0;
                    if (total > 0) {
                        layout.scrollToPosition(rng.nextInt(total));
                        measureAndLayout(rv, 240, 320);
                    }
                    break;
                case 2: // Jump with offset
                    final int countForOffset =
                            rv.getAdapter() != null ? rv.getAdapter().getItemCount() : 0;
                    if (countForOffset > 0) {
                        layout.scrollToPositionWithOffset(
                                rng.nextInt(countForOffset), rng.nextInt(160) - 40);
                        measureAndLayout(rv, 240, 320);
                    }
                    break;
                case 3: // Smooth scroll + advance clock
                    final int countSmooth =
                            rv.getAdapter() != null ? rv.getAdapter().getItemCount() : 0;
                    if (countSmooth > 0) {
                        rv.smoothScrollToPosition(rng.nextInt(Math.min(countSmooth, 40)));
                        ShadowLooper.idleMainLooper(64, TimeUnit.MILLISECONDS);
                    }
                    break;
                case 4: // Insert range in primary
                    if (usingConcat && primary.getItemCount() < 120) {
                        primary.insertAt(
                                rng.nextInt(primary.getItemCount() + 1), 1 + rng.nextInt(5));
                        measureAndLayout(rv, 240, 320);
                    }
                    break;
                case 5: // Remove range in primary
                    if (usingConcat && primary.getItemCount() > 0) {
                        final int start = rng.nextInt(primary.getItemCount());
                        final int rem =
                                Math.min(primary.getItemCount() - start, 1 + rng.nextInt(5));
                        primary.removeAt(start, rem);
                        measureAndLayout(rv, 240, 320);
                    }
                    break;
                case 6: // Move within secondary
                    if (usingConcat && secondary.getItemCount() >= 2) {
                        final int from = rng.nextInt(secondary.getItemCount());
                        final int to = rng.nextInt(secondary.getItemCount());
                        if (from != to) {
                            secondary.move(from, to);
                            measureAndLayout(rv, 240, 320);
                        }
                    }
                    break;
                case 7: // Clear to 0 then repopulate
                    if (usingConcat) {
                        primary.resetCount(0);
                        secondary.resetCount(0);
                        measureAndLayout(rv, 240, 320);
                        assertThat(rv.getChildCount()).isZero();
                        primary.resetCount(5 + rng.nextInt(30));
                        secondary.resetCount(5 + rng.nextInt(30));
                        measureAndLayout(rv, 240, 320);
                    }
                    break;
                case 8: // Toggle 100k-item adapter vs sectioned ConcatAdapter
                    usingConcat = !usingConcat;
                    rv.setAdapter(usingConcat ? concat : hugeAdapter);
                    if (!usingConcat && usingSectionLookup) {
                        layout.setSectionLayoutLookup(null);
                        usingSectionLookup = false;
                    }
                    measureAndLayout(rv, 240, 320);
                    break;
                case 9: // Toggle SectionLayoutLookup
                    if (usingConcat) {
                        usingSectionLookup = !usingSectionLookup;
                        layout.setSectionLayoutLookup(usingSectionLookup ? lookup : null);
                        measureAndLayout(rv, 240, 320);
                    }
                    break;
                case 10: // Toggle reverseLayout / stackFromEnd / RTL / FocusAlignment
                    reverseLayout = rng.nextBoolean();
                    stackFromEnd = rng.nextBoolean();
                    layout.setReverseLayout(reverseLayout);
                    layout.setStackFromEnd(stackFromEnd);
                    rv.setLayoutDirection(
                            rng.nextBoolean()
                                    ? View.LAYOUT_DIRECTION_RTL
                                    : View.LAYOUT_DIRECTION_LTR);
                    layout.setFocusAlignment(rng.nextBoolean() ? SnapAlignment.CENTER : null);
                    measureAndLayout(rv, 240, 320);
                    break;
                case 11: // Focus + offscreen focusSearch probe
                    if (rv.getChildCount() > 0) {
                        final View child = rv.getChildAt(rng.nextInt(rv.getChildCount()));
                        if (child != null) {
                            child.requestFocus();
                            rv.focusSearch(
                                    child,
                                    rng.nextBoolean() ? View.FOCUS_FORWARD : View.FOCUS_BACKWARD);
                        }
                    }
                    break;
                case 12: // Accessibility collection node info probe
                    final AccessibilityNodeInfoCompat info = AccessibilityNodeInfoCompat.obtain();
                    rv.getCompatAccessibilityDelegate().onInitializeAccessibilityNodeInfo(rv, info);
                    break;
                case 13: // Save + Parcel size bound + fresh manager restore
                    final Parcelable state = layout.onSaveInstanceState();
                    final byte[] bytes = marshallBundle((Bundle) state);
                    assertThat(bytes.length)
                            .as("Saved Parcel size at chaos step %d", step)
                            .isLessThan(MAX_PARCEL_BYTES);
                    final Bundle restored = unmarshallBundle(bytes);
                    final PatternLayoutManager fresh = singleTileManager(RecyclerView.VERTICAL);
                    fresh.setReverseLayout(reverseLayout);
                    fresh.setStackFromEnd(stackFromEnd);
                    if (usingSectionLookup && usingConcat) {
                        fresh.setSectionLayoutLookup(lookup);
                    }
                    rv.setLayoutManager(fresh);
                    fresh.onRestoreInstanceState(restored);
                    layout = fresh;
                    measureAndLayout(rv, 240, 320);
                    break;
                default:
                    break;
            }

            // Universal invariants after every step.
            assertThat(rv.getChildCount())
                    .as("Bounded attached child count at step %d", step)
                    .isLessThanOrEqualTo(48);
            final ViewportState viewport = layout.getViewportState();
            assertThat(viewport).isNotNull();
            final int totalItems = rv.getAdapter() != null ? rv.getAdapter().getItemCount() : 0;
            if (totalItems > 0 && rv.getChildCount() > 0) {
                assertThat(layout.getScrollOffsetPixels())
                        .as("Valid scroll offset at step %d", step)
                        .isNotEqualTo(AbstractAdapterView.UNKNOWN_SCROLL_OFFSET);
            }
        }
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static PatternLayoutManager singleTileManager(final int orientation) {
        final boolean vertical = orientation == RecyclerView.VERTICAL;
        return new PatternLayoutManager(
                orientation,
                0,
                1,
                Collections.singletonList(
                        new GridPatternGroupDefinition(
                                vertical,
                                Collections.singletonList(
                                        new GridPatternItemDefinition(0, 0, 1, 1)))));
    }

    private static void measureAndLayout(final RecyclerView rv, final int width, final int height) {
        rv.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        rv.layout(0, 0, width, height);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static Bundle roundTripParcel(final Parcelable value) {
        return unmarshallBundle(marshallBundle((Bundle) value));
    }

    private static byte[] marshallBundle(final Bundle value) {
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.writeBundle(value);
            return parcel.marshall();
        } finally {
            parcel.recycle();
        }
    }

    private static Bundle unmarshallBundle(final byte[] bytes) {
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.unmarshall(bytes, 0, bytes.length);
            parcel.setDataPosition(0);
            return parcel.readBundle(Bundle.class.getClassLoader());
        } finally {
            parcel.recycle();
        }
    }

    private static void setAnimatorScale(final float scale) {
        ReflectionHelpers.callStaticMethod(
                ValueAnimator.class,
                "setDurationScale",
                ReflectionHelpers.ClassParameter.from(float.class, scale));
    }

    private static final class TwoSectionLookup
            implements SectionLayoutLookup<RecyclerView.Adapter<?>> {
        private final RecyclerView.Adapter<?> mFirst;

        private TwoSectionLookup(final RecyclerView.Adapter<?> first) {
            mFirst = first;
        }

        @Override
        public SectionLayout layoutFor(final RecyclerView.Adapter<?> child) {
            return child == mFirst ? SectionLayout.grid(2) : SectionLayout.rows();
        }
    }

    private static final class SingleSectionLookup
            implements SectionLayoutLookup<RecyclerView.Adapter<?>> {
        private final SectionLayout mLayout;

        private SingleSectionLookup(final SectionLayout layout) {
            mLayout = layout;
        }

        @Override
        public SectionLayout layoutFor(final RecyclerView.Adapter<?> child) {
            return mLayout;
        }
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        private Holder(final View itemView) {
            super(itemView);
        }
    }

    private static final class SectionAdapter extends RecyclerView.Adapter<Holder> {
        private final long mBaseId;
        private int mCount;

        private SectionAdapter(final long baseId, final int count) {
            mBaseId = baseId;
            mCount = count;
            setHasStableIds(true);
        }

        void setCount(final int count) {
            mCount = count;
            notifyDataSetChanged();
        }

        @Override
        public long getItemId(final int position) {
            return mBaseId + position;
        }

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int viewType) {
            final LinearLayout row = new LinearLayout(parent.getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            final Button button = new Button(parent.getContext());
            button.setId(android.R.id.button1);
            button.setFocusable(true);
            button.setFocusableInTouchMode(true);
            row.addView(button, new LinearLayout.LayoutParams(100, 100));
            return new Holder(row);
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            holder.itemView.setTag(mBaseId + position);
        }
    }

    private static final class GapFocusAdapter extends RecyclerView.Adapter<Holder> {
        private final int mCount;
        private final int[] mFocusablePositions;

        private GapFocusAdapter(final int count, final int... focusablePositions) {
            mCount = count;
            mFocusablePositions = focusablePositions;
        }

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int viewType) {
            final View tile = new View(parent.getContext());
            tile.setLayoutParams(new RecyclerView.LayoutParams(100, 100));
            return new Holder(tile);
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            boolean focusable = false;
            for (final int candidate : mFocusablePositions) {
                if (candidate == position) {
                    focusable = true;
                    break;
                }
            }
            holder.itemView.setFocusable(focusable);
            holder.itemView.setFocusableInTouchMode(focusable);
        }
    }

    private static final class MutableAdapter extends RecyclerView.Adapter<Holder> {
        private final List<Long> mIds;
        private final long mBaseId;
        private long mNextId;
        private int mVirtualCount;

        private MutableAdapter(final long baseId, final int initialCount) {
            mBaseId = baseId;
            setHasStableIds(true);
            if (initialCount > 500) {
                mIds = null;
                mVirtualCount = initialCount;
            } else {
                mIds = new ArrayList<>(initialCount);
                for (int i = 0; i < initialCount; i++) {
                    mIds.add(baseId + i);
                }
                mNextId = baseId + initialCount;
            }
        }

        void insertAt(final int index, final int count) {
            for (int i = 0; i < count; i++) {
                mIds.add(index + i, mNextId++);
            }
            notifyItemRangeInserted(index, count);
        }

        void removeAt(final int index, final int count) {
            for (int i = 0; i < count; i++) {
                mIds.remove(index);
            }
            notifyItemRangeRemoved(index, count);
        }

        void move(final int from, final int to) {
            final Long moved = mIds.remove(from);
            mIds.add(to, moved);
            notifyItemMoved(from, to);
        }

        void resetCount(final int count) {
            mIds.clear();
            for (int i = 0; i < count; i++) {
                mIds.add(mNextId++);
            }
            notifyDataSetChanged();
        }

        @Override
        public long getItemId(final int position) {
            return mIds != null ? mIds.get(position) : mBaseId + position;
        }

        @Override
        public int getItemCount() {
            return mIds != null ? mIds.size() : mVirtualCount;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int viewType) {
            final View tile = new View(parent.getContext());
            tile.setFocusable(true);
            tile.setFocusableInTouchMode(true);
            return new Holder(tile);
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            holder.itemView.setTag(position);
        }
    }
}
