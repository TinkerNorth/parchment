// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.Assert.fail;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.RecyclerView;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import mobi.parchment.recyclerview.PagingBridgeFixture.Stage;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {24, 36})
public final class PagingBridgeTest {
    private final PagingBridgeFixture mFeed =
            new PagingBridgeFixture(Robolectric.buildActivity(Activity.class).setup().get());

    @After
    public void stopCollecting() {
        mFeed.stopCollecting();
    }

    @Test
    public void successfulRefreshMovesTheModelAndChangesTheActionAtItsOldPosition()
            throws InterruptedException {
        assertThatThrownBy(this::enableStableIds).isInstanceOf(UnsupportedOperationException.class);
        mFeed.mPages.mInjectFailures = false;
        mFeed.startCollecting(null);
        await(Stage.ALL_PRESENTED);
        mFeed.assertLoadedCard(1, 42L);
        mFeed.assertLoadedCard(3, 91L);

        mFeed.mPages.mIds = Arrays.asList(7001L, 91L, 513L, 42L, 1301L, 22L);
        mFeed.mPrints.refresh();
        await(Stage.ALL_PRESENTED);
        assertThat(mFeed.mPages.mCreated).isEqualTo(2);
        assertThat(mFeed.mPrints.snapshot().getItems())
                .containsExactlyElementsOf(mFeed.mPages.mIds);
        mFeed.assertLoadedCard(1, 91L);
        mFeed.assertLoadedCard(3, 42L);
    }

    private void enableStableIds() {
        mFeed.mPrints.setHasStableIds(true);
    }

    @Test
    public void placeholdersHaveNoModelActionAndRetryLoadsThemInTheSameGeneration()
            throws InterruptedException {
        verifyPlaceholderLifecycle(null);
    }

    @Test
    public void placeholdersAndRetryWorkWithDefaultItemAnimatorEnabled()
            throws InterruptedException {
        final DefaultItemAnimator animator = new DefaultItemAnimator();
        verifyPlaceholderLifecycle(animator);
        animator.endAnimations();
        shadowOf(Looper.getMainLooper()).idle();
        layout();
        assertThat(animator.isRunning()).isFalse();
        assertThat(mFeed.mView.getChildCount()).isGreaterThan(0);
    }

    private void verifyPlaceholderLifecycle(final RecyclerView.ItemAnimator animator)
            throws InterruptedException {
        mFeed.startCollecting(animator);
        await(Stage.REFRESH_ERROR);
        mFeed.retryInitialLoad();
        await(Stage.APPEND_ERROR);
        mFeed.checkPlaceholdersAndRetryAppend();
        await(Stage.ALL_PRESENTED);
        mFeed.openLoadedCardAndRefresh();
        await(Stage.REFRESH_ERROR);
        mFeed.checkRetainedSnapshotAfterRefreshError();
    }

    private void layout() {
        final int width = PagingBridgeFixture.WIDTH;
        final int height = PagingBridgeFixture.HEIGHT;
        mFeed.mView.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        mFeed.mView.layout(0, 0, width, height);
    }

    private void await(final Stage stage) throws InterruptedException {
        final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        do {
            shadowOf(Looper.getMainLooper()).idle();
            layout();
            if (mFeed.hasPresented(stage)) return;
            Thread.sleep(10L);
        } while (System.nanoTime() < until);
        fail("Timed out waiting for " + stage + " with " + mFeed.states());
    }
}
