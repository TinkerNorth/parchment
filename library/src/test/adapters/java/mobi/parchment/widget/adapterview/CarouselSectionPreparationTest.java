// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.CancellationSignal;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import androidx.test.core.app.ApplicationProvider;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.concurrent.Executor;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowSystemClock;

@RunWith(RobolectricTestRunner.class)
public final class CarouselSectionPreparationTest {
    private static final int WIDTH =
            View.MeasureSpec.makeMeasureSpec(242, View.MeasureSpec.EXACTLY);
    private static final int HEIGHT =
            View.MeasureSpec.makeMeasureSpec(80, View.MeasureSpec.EXACTLY);
    private static final int RESIZED_WIDTH = 260;
    private static final int SECTION_SIZE = 2;
    private static final int LOCAL_POSITION = 1;
    private static final int POSITION = SECTION_SIZE + LOCAL_POSITION;
    private static final Duration BUDGET = Duration.ofMillis(5);
    private static final Duration OVERRUN = BUDGET.multipliedBy(2);

    private final MaskedCarouselView<SectionAdapter> mHost =
            new MaskedCarouselView<>(ApplicationProvider.getApplicationContext());
    private final AdapterViewManager mRecycler = mHost.sceneLayout().getAdapterViewManager();
    private final PreparationExecutor mExecutor = new PreparationExecutor();

    @Test
    public void legacyDemandBindsPreparedContentIntoTheSharedCard() throws InterruptedException {
        assertSharedContent(false);
    }

    @Test
    public void legacyPrefetchBindsPreparedContentIntoTheSharedCard() throws InterruptedException {
        assertSharedContent(true);
    }

    private void assertSharedContent(final boolean prefetch) throws InterruptedException {
        final Cards cards = new ContentCards(mHost, mExecutor);
        install(cards, SectionAdapter.ViewTypeMode.SHARED);
        final View donor = mRecycler.getView(mHost, 0, WIDTH, HEIGHT);
        final View child = CarouselWindow.contentOf(donor);
        mRecycler.recycle(donor);
        assertNull(child.getParent());
        prepare();
        if (prefetch) {
            assertSame(donor, prefetchWindow());
        }
        final View window = mRecycler.getView(mHost, POSITION, WIDTH, HEIGHT);
        assertSame(donor, window);
        assertSame(child, CarouselWindow.contentOf(window));
        assertSame(window, child.getParent());
        assertEquals("content 1", child.getTag());
        assertEquals(1, cards.mBinds);
        assertEquals(0, cards.mCreates);
    }

    @Test
    public void replacementCannotInheritAnIsolatedCardOrAnEqualPreparedKey()
            throws InterruptedException {
        final Cards previous = new ContentCards(mHost, mExecutor);
        install(previous, SectionAdapter.ViewTypeMode.ISOLATED);
        final View donor = mRecycler.getView(mHost, SECTION_SIZE, WIDTH, HEIGHT);
        mRecycler.recycle(donor);
        prepare();
        final Cards replacement = new ContentCards(mHost, mExecutor);
        final SectionAdapter sections = mHost.getAdapter();
        sections.removeSection(1);
        sections.insertSection(1, replacement);
        final View window = mRecycler.getView(mHost, POSITION, WIDTH, HEIGHT);
        assertBound(replacement, window, "legacy 1");
        assertNotSame(previous.mCreated, replacement.mCreated);
        assertEquals(1, previous.mBinds);
    }

    @Test
    public void stagedCreationSuppliesTheExactCardToTheContentBinder() throws InterruptedException {
        final Cards cards = new CombinedCards(mHost, mExecutor);
        install(cards, SectionAdapter.ViewTypeMode.ISOLATED);
        prepare();
        final View cached = prefetchWindow();
        final View window = mRecycler.getView(mHost, POSITION, WIDTH, HEIGHT);
        assertSame(cached, window);
        assertBound(cards, window, "content 1");
        mRecycler.discard(window);
        assertEquals(1, cards.mCreated.mUnbinds);
        assertEquals(1, cards.mCreated.mReleases);
    }

    @Test
    public void changedSpecsDiscardPreparedContentAndUseTheStagedBinderOnce()
            throws InterruptedException {
        final Cards cards = new CombinedCards(mHost, mExecutor);
        install(cards, SectionAdapter.ViewTypeMode.ISOLATED);
        prepare();
        final int resized =
                View.MeasureSpec.makeMeasureSpec(RESIZED_WIDTH, View.MeasureSpec.EXACTLY);
        final View window = mRecycler.getView(mHost, POSITION, resized, HEIGHT);
        assertBound(cards, window, "fallback 1");
        assertEquals(RESIZED_WIDTH, cards.mCreated.getMeasuredWidth());
    }

    @Test
    public void demandResumesTheSamePreparedCardAfterCreation() throws InterruptedException {
        resumeAfterPause(OVERRUN, Duration.ZERO, 0);
    }

    @Test
    public void demandResumesTheSamePreparedWindowAfterBinding() throws InterruptedException {
        resumeAfterPause(Duration.ZERO, OVERRUN, 1);
    }

    private void resumeAfterPause(
            final Duration create, final Duration bind, final int expectedBinds)
            throws InterruptedException {
        final Cards cards = new StagedCards(mHost);
        cards.mCreateDuration = create;
        cards.mBindDuration = bind;
        install(cards, SectionAdapter.ViewTypeMode.ISOLATED);
        prepare();
        final long deadline = mRecycler.nanoTime() + BUDGET.toNanos();
        assertTrue(mRecycler.prefetchStep(mHost, POSITION, WIDTH, HEIGHT, deadline, false));
        assertTrue(mRecycler.hasPendingPreparedJob());
        assertNull(mRecycler.peekBoundView(POSITION));
        assertEquals(1, cards.mCreates);
        assertEquals(expectedBinds, cards.mBinds);
        final Card original = cards.mCreated;
        assertEquals(0, original.getMeasuredWidth());
        final View window = mRecycler.getView(mHost, POSITION, WIDTH, HEIGHT);
        assertFalse(mRecycler.hasPendingPreparedJob());
        assertSame(original, CarouselWindow.contentOf(window));
        assertEquals(View.MeasureSpec.getSize(WIDTH), original.getMeasuredWidth());
        assertBound(cards, window, "staged 1");
    }

    @Test
    public void successfulNullStagedPayloadStillUsesThePreparedOverload()
            throws InterruptedException {
        final StagedCards cards = new StagedCards(mHost);
        install(cards, SectionAdapter.ViewTypeMode.ISOLATED);
        prepare();
        final View window = mRecycler.getView(mHost, POSITION, WIDTH, HEIGHT);
        assertEquals(LOCAL_POSITION, cards.mPreparedPosition);
        assertBound(cards, window, "staged 1");
    }

    private void install(final Cards second, final SectionAdapter.ViewTypeMode mode) {
        final SectionAdapter sections =
                new SectionAdapter(2, SectionAdapter.StableIdMode.NONE, mode);
        sections.insertSection(0, new Cards(mHost));
        sections.insertSection(1, second);
        mHost.setAdapter(sections);
        mRecycler.setItemViewCacheSize(2);
        mRecycler.setItemPrefetchEnabled(true);
        mRecycler.setStagedPrepareExecutorForTest(mExecutor);
    }

    private void prepare() throws InterruptedException {
        final boolean scheduled = mRecycler.prepareWorkerOnly(POSITION, WIDTH, HEIGHT);
        assertTrue(scheduled);
        mExecutor.runOnlyTask();
    }

    private View prefetchWindow() {
        final boolean prefetched =
                mRecycler.prefetch(mHost, POSITION, WIDTH, HEIGHT, Long.MAX_VALUE);
        assertTrue(prefetched);
        assertTrue(mExecutor.mTasks.isEmpty());
        return mRecycler.peekBoundView(POSITION);
    }

    private static void assertBound(final Cards cards, final View window, final String tag) {
        assertEquals(1, cards.mCreates);
        assertEquals(1, cards.mBinds);
        assertEquals(tag, cards.mCreated.getTag());
        assertTrue(window instanceof CarouselWindow);
        assertSame(cards.mCreated, CarouselWindow.contentOf(window));
        assertSame(window, cards.mCreated.getParent());
        assertEquals(0, cards.mCreated.mUnbinds);
        assertEquals(0, cards.mCreated.mReleases);
    }

    private static final class PreparationExecutor implements Executor {
        private static final long TIMEOUT_MS = 5000L;
        private final ArrayDeque<Runnable> mTasks = new ArrayDeque<>();

        @Override
        public void execute(final Runnable task) {
            mTasks.add(task);
        }

        private void runOnlyTask() throws InterruptedException {
            assertEquals(1, mTasks.size());
            final Runnable task = mTasks.remove();
            final Thread worker = new Thread(task, "section-worker");
            worker.start();
            worker.join(TIMEOUT_MS);
            assertFalse(worker.isAlive());
        }
    }

    private static final class Card extends View implements RowLifecycle {
        private int mUnbinds;
        private int mReleases;

        private Card(final Context context) {
            super(context);
        }

        @Override
        public void onRowUnbound() {
            mUnbinds++;
        }

        @Override
        public void onRowReleased() {
            mReleases++;
        }
    }

    private static class Cards extends BaseAdapter {
        private final ViewGroup mHost;
        private int mCreates;
        private int mBinds;
        private Card mCreated;
        private Duration mCreateDuration = Duration.ZERO;
        private Duration mBindDuration = Duration.ZERO;

        private Cards(final ViewGroup host) {
            mHost = host;
        }

        @Override
        public int getCount() {
            return SECTION_SIZE;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            return bind(convert, parent, "legacy " + position);
        }

        public final View createView(
                final Context context, final ViewGroup parent, final int type) {
            assertSame(mHost, parent);
            assertEquals(0, type);
            mCreates++;
            mCreated = new Card(context);
            if (!mCreateDuration.isZero()) ShadowSystemClock.advanceBy(mCreateDuration);
            return mCreated;
        }

        final View bind(final View convert, final ViewGroup parent, final String tag) {
            assertSame(mHost, parent);
            final View child =
                    convert == null ? createView(parent.getContext(), parent, 0) : convert;
            assertEquals(Card.class, child.getClass());
            assertNull(child.getParent());
            child.setTag(tag);
            mBinds++;
            if (!mBindDuration.isZero()) ShadowSystemClock.advanceBy(mBindDuration);
            return child;
        }
    }

    private static class ContentCards extends Cards implements ItemContentAdapter<Integer, String> {
        private final Executor mExecutor;

        private ContentCards(final ViewGroup host, final Executor executor) {
            super(host);
            mExecutor = executor;
        }

        @Override
        public Executor getItemPreparationExecutor() {
            return mExecutor;
        }

        @Override
        public Integer getItemPreparationKey(
                final int position, final int width, final int height) {
            return position;
        }

        @Override
        public String prepareItemContent(final Integer input, final CancellationSignal stop) {
            return "content " + input;
        }

        @Override
        public View bindPreparedItem(
                final int position,
                final View convert,
                final ViewGroup parent,
                final String value) {
            assertEquals(LOCAL_POSITION, position);
            return bind(convert, parent, value);
        }
    }

    private static final class CombinedCards extends ContentCards implements StagedAdapter {
        private CombinedCards(final ViewGroup host, final Executor executor) {
            super(host, executor);
        }

        @Override
        public boolean supportsAsyncPreparation() {
            return true;
        }

        @Override
        public void bindView(final int position, final View view, final ViewGroup parent) {
            bind(view, parent, "fallback " + position);
        }
    }

    private static final class StagedCards extends Cards implements StagedAdapter {
        private int mPreparedPosition = -1;

        private StagedCards(final ViewGroup host) {
            super(host);
        }

        @Override
        public boolean supportsAsyncPreparation() {
            return true;
        }

        @Override
        public Object prepareItem(final int position) {
            mPreparedPosition = position;
            return null;
        }

        @Override
        public void bindView(final int position, final View view, final ViewGroup parent) {
            throw new AssertionError("Prepared overload required");
        }

        @Override
        public void bindView(
                final int position,
                final View view,
                final ViewGroup parent,
                final Object prepared) {
            assertNull(prepared);
            bind(view, parent, "staged " + position);
        }
    }
}
