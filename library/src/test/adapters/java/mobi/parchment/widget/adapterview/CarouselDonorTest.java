// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class CarouselDonorTest {
    private static final int WIDTH = 300;
    private static final int HEIGHT = 160;
    private static final int ROW = 96;
    private static final int PREVIEW = 48;
    private static final int FULL = WIDTH - PREVIEW;
    private static final int DONOR_TYPE = 1;
    private static final int ITEM_COUNT = 4;
    private static final int WORKER_TIMEOUT_SECONDS = 5;
    private final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();

    @Test
    public void listToList() {
        transfer(new ListView<>(mActivity), new ListView<>(mActivity));
    }

    @Test
    public void carouselToCarousel() {
        transfer(new MaskedCarouselView<>(mActivity), new MaskedCarouselView<>(mActivity));
    }

    @Test
    public void listToCarousel() {
        transfer(new ListView<>(mActivity), new MaskedCarouselView<>(mActivity));
    }

    @Test
    public void carouselToList() {
        transfer(new MaskedCarouselView<>(mActivity), new ListView<>(mActivity));
    }

    private void transfer(
            final AbstractAdapterView<Rows, View> first,
            final AbstractAdapterView<Rows, View> second) {
        final Card donor;
        try (final SharedRowPool pool = new SharedRowPool(1)) {
            donor = donate(first, pool);
            assertThat(donor.mEvents).containsExactly("first 1", "unbind");

            final Rows target = new Rows("second", 1, pool);
            mount(second, target);
            assertThat(target.mBound).isSameAs(donor);
            assertDisplayed(second, donor, 1);
            assertThat(donor.mEvents).containsExactly("first 1", "unbind", "second 1");
            second.setAdapter(null);
            assertThat(donor.getParent()).isNull();
            assertThat(donor.mEvents).containsExactly("first 1", "unbind", "second 1", "unbind");
        }
        assertThat(donor.mEvents)
                .containsExactly("first 1", "unbind", "second 1", "unbind", "release");
    }

    private Card donate(final AbstractAdapterView<Rows, View> host, final SharedRowPool pool) {
        final Rows source = new Rows("first", 1, pool);
        mount(host, source);
        final Card donor = source.mBound;
        assertDisplayed(host, donor, 1);
        host.setAdapter(null);
        assertThat(donor.getParent()).isNull();
        assertThat(donor.isAttachedToWindow()).isFalse();
        assertThat(donor.getLeft()).isZero();
        return donor;
    }

    @Test
    public void selectedListCardEntersAnUnselectedPreview() {
        try (final SharedRowPool pool = new SharedRowPool(1)) {
            final ListView<Rows> list = new ListView<>(mActivity);
            final Rows source = new Rows("list", 1, pool);
            mount(list, source);
            list.setSelection(1);
            layout(list);
            final Card donor = source.mBound;
            assertThat(list.getSelectedView()).isSameAs(donor);
            assertThat(donor.isSelected()).isTrue();
            list.setAdapter(null);
            final MaskedCarouselView<Rows> carousel = new MaskedCarouselView<>(mActivity);
            final Rows target = new Rows("carousel", 1, pool);
            mount(carousel, target);
            assertThat(target.mBound).isSameAs(donor);
            assertDisplayed(carousel, donor, 1);
            assertThat(carousel.getSelectedItemPosition()).isNotEqualTo(1);
            assertThat(((View) donor.getParent()).isSelected()).isFalse();
            assertThat(donor.isSelected()).isFalse();
            carousel.setSelection(1);
            layout(carousel);
            assertThat(carousel.getSelectedView()).isSameAs(donor);
            assertThat(donor.isSelected()).isTrue();
            carousel.setAdapter(null);
        }
    }

    @Test
    public void rejectedCarouselDonationReleasesTheDetachedCardOnce() {
        final Card donor;
        try (final SharedRowPool pool = new SharedRowPool(0)) {
            donor = donate(new MaskedCarouselView<>(mActivity), pool);
            assertThat(donor.mEvents).containsExactly("first 1", "unbind", "release");
        }
        assertThat(donor.mEvents).containsExactly("first 1", "unbind", "release");
    }

    @Test
    public void replacingASharedCardReleasesOnlyTheDonorUntilThePoolCloses() {
        final Card donor;
        final Card replacement;
        try (final SharedRowPool pool = new SharedRowPool(1)) {
            donor = donate(new ListView<>(mActivity), pool);
            final Rows target = new Rows("second", 1, pool, donor);
            final MaskedCarouselView<Rows> carousel = new MaskedCarouselView<>(mActivity);
            mount(carousel, target);
            replacement = target.mBound;
            assertThat(replacement).isNotSameAs(donor);
            assertDisplayed(carousel, replacement, 1);
            assertThat(donor.mEvents).containsExactly("first 1", "unbind", "release");
            assertThat(replacement.mEvents).containsExactly("second 1");
            carousel.setAdapter(null);
            assertThat(replacement.mEvents).containsExactly("second 1", "unbind");
        }
        assertThat(donor.mEvents).containsExactly("first 1", "unbind", "release");
        assertThat(replacement.mEvents).containsExactly("second 1", "unbind", "release");
    }

    @Test
    public void aDetachedCardThatBecomesTransientCannotReturnAsScrap() {
        final MaskedCarouselView<Rows> carousel = new MaskedCarouselView<>(mActivity);
        carousel.setItemViewCacheSize(0);
        final Rows rows = new Rows("local", 1, null);
        mount(carousel, rows);
        final Card original = rows.mBound;
        assertDisplayed(carousel, original, 1);
        final int distance = 2 * FULL;
        assertThat(carousel.scrollByPixels(distance)).isEqualTo(distance);
        assertThat(original.getParent()).isNull();
        assertThat(original.mEvents).containsExactly("local 1", "unbind");
        original.setHasTransientState(true);
        try {
            assertThat(carousel.scrollByPixels(-distance)).isEqualTo(-distance);
            assertThat(rows.mBound).isNotSameAs(original);
            assertDisplayed(carousel, rows.mBound, 1);
            assertThat(original.mEvents).containsExactly("local 1", "unbind", "release");
        } finally {
            original.setHasTransientState(false);
        }
        carousel.setAdapter(null);
        assertThat(original.mEvents).containsExactly("local 1", "unbind", "release");
        assertThat(rows.mBound.mEvents).containsExactly("local 1", "unbind", "release");
    }

    @Test
    public void warmListScrap() throws InterruptedException {
        useWarmCard(new ListView<>(mActivity), ROW);
    }

    @Test
    public void warmCarouselScrap() throws InterruptedException {
        useWarmCard(new MaskedCarouselView<>(mActivity), FULL);
    }

    private void useWarmCard(final AbstractAdapterView<Rows, View> host, final int distance)
            throws InterruptedException {
        final Rows rows = new Rows("warm", 2, null);
        mount(host, rows);
        assertThat(rows.mBound).isNull();
        final Factory factory = new Factory();
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        try (final AsyncPoolWarmer warmer = new AsyncPoolWarmer(mActivity, worker)) {
            warmer.warm(host, factory, DONOR_TYPE, 1);
            worker.shutdown();
            assertThat(worker.awaitTermination(WORKER_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
            shadowOf(Looper.getMainLooper()).idle();
        } finally {
            worker.shutdownNow();
        }
        final Card donor = factory.mCreated;
        assertThat(donor).isNotNull();
        assertThat(donor.mCreatedOn).isNotSameAs(Thread.currentThread());
        assertThat(donor.mEvents).isEmpty();
        assertThat(host.scrollByPixels(distance)).isEqualTo(distance);
        assertThat(rows.mBound).isSameAs(donor);
        assertDisplayed(host, donor, 2);
        assertThat(donor.mEvents).containsExactly("warm 2");
        host.setAdapter(null);
        assertThat(donor.getParent()).isNull();
        assertThat(donor.mEvents).containsExactly("warm 2", "unbind", "release");
    }

    private void mount(final AbstractAdapterView<Rows, View> host, final Rows rows) {
        host.setAdapter(rows);
        mActivity.setContentView(host, new FrameLayout.LayoutParams(WIDTH, HEIGHT));
        layout(host);
    }

    private static void layout(final View host) {
        host.measure(
                View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
        host.layout(0, 0, WIDTH, HEIGHT);
        assertThat(host.isAttachedToWindow()).isTrue();
    }

    private static void assertDisplayed(
            final AbstractAdapterView<Rows, View> host, final Card card, final int position) {
        assertThat(card).isNotNull();
        assertThat(card.isAttachedToWindow()).isTrue();
        assertThat(host.getPositionForView(card)).isEqualTo(position);
        if (host instanceof MaskedCarouselView<?>) {
            final View window = (View) card.getParent();
            assertThat(window.getParent()).isSameAs(host);
            assertThat(window.getWidth()).isEqualTo(PREVIEW);
            assertThat(card.getWidth()).isEqualTo(FULL);
            assertThat(card.getLeft()).isEqualTo((PREVIEW - FULL) / 2);
        } else {
            assertThat(card.getParent()).isSameAs(host);
            assertThat(card.getWidth()).isEqualTo(WIDTH);
            assertThat(card.getLeft()).isZero();
        }
    }

    private static final class Card extends View implements RowLifecycle {
        private final Thread mCreatedOn = Thread.currentThread();
        private final ArrayList<String> mEvents = new ArrayList<>();

        private Card(final Context context) {
            super(context);
            setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ROW));
        }

        @Override
        public void onRowUnbound() {
            mEvents.add("unbind");
        }

        @Override
        public void onRowReleased() {
            assertThat(Looper.myLooper()).isSameAs(Looper.getMainLooper());
            mEvents.add("release");
        }
    }

    private static final class Factory implements TypedViewFactory {
        private volatile Card mCreated;

        @Override
        public View createView(final Context context, final ViewGroup parent, final int type) {
            mCreated = new Card(context);
            return mCreated;
        }
    }

    private static final class Rows extends BaseAdapter implements SharedRowPoolProvider {
        private final String mName;
        private final int mTarget;
        private final SharedRowPool mPool;
        private final Card mReplace;
        private Card mBound;

        private Rows(final String name, final int target, final SharedRowPool pool) {
            this(name, target, pool, null);
        }

        private Rows(
                final String name, final int target, final SharedRowPool pool, final Card replace) {
            mName = name;
            mTarget = target;
            mPool = pool;
            mReplace = replace;
        }

        @Override
        public int getCount() {
            return ITEM_COUNT;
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
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return position == mTarget ? DONOR_TYPE : 0;
        }

        @Override
        public SharedRowPool getSharedRowPool(final int type) {
            return type == DONOR_TYPE ? mPool : null;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            final boolean replace = position == mTarget && mReplace != null;
            if (replace) {
                assertThat(convert).isSameAs(mReplace);
                assertThat(convert.getParent()).isNull();
            }
            final Card card =
                    convert == null || replace ? new Card(parent.getContext()) : (Card) convert;
            assertThat(card.getParent()).isNull();
            card.mEvents.add(mName + " " + position);
            if (position == mTarget) mBound = card;
            return card;
        }
    }
}
