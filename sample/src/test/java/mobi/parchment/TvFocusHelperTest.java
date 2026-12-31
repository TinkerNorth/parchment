// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import java.time.Duration;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.TvCardFrame;
import mobi.parchment.ui.widget.TvFocusHelper;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
public final class TvFocusHelperTest {
    private ActivityController<Activity> mController;
    private FrameLayout mRoot;

    @Before
    public void attachRoot() {
        mController = Robolectric.buildActivity(Activity.class).setup();
        mRoot = new FrameLayout(mController.get());
        mController.get().setContentView(mRoot);
    }

    @After
    public void closeWindow() {
        mController.close();
    }

    @Test
    public void removalBeforeRecycleCancelsTheRunningLiftAndRestoresTheCard() {
        final TvCardFrame card = new TvCardFrame(mController.get());
        mRoot.addView(card);
        assertThat(card.isAttachedToWindow()).isTrue();
        TvFocusHelper.applyFocusLift(card, true);
        final ObjectAnimator lift = advanceLift(card);
        mRoot.removeView(card);
        assertThat(card.isAttachedToWindow()).isFalse();
        assertThat(lift.isStarted()).isFalse();
        assertAtRest(card);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(lift.getDuration() * 2));
        assertAtRest(card);
    }

    @Test
    public void removingTheFocusedCardCancelsItsReturnAnimationAndAllowsANewLift() {
        final TvCardFrame card = new TvCardFrame(mController.get());
        card.setFocusableInTouchMode(true);
        TvFocusHelper.installFocusLift(card, null);
        mRoot.addView(card);
        assertThat(card.requestFocus()).isTrue();
        final ObjectAnimator lift = advanceLift(card);
        mRoot.removeView(card);
        assertThat(lift.isStarted()).isFalse();
        assertAtRest(card);

        mRoot.addView(card);
        assertThat(card.requestFocus()).isTrue();
        final ObjectAnimator next = advanceLift(card);
        assertThat(next).isNotSameAs(lift);
        next.end();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(lift.getDuration() * 2));
        assertLifted(card);
        mRoot.removeView(card);
        assertAtRest(card);
    }

    @Test
    public void recyclingDuringLiftLeavesLaterTransformsUnderTheNewOwnersControl() {
        final TvCardFrame card = new TvCardFrame(mController.get());
        mRoot.addView(card);
        TvFocusHelper.applyFocusLift(card, true);
        final ObjectAnimator lift = advanceLift(card);
        card.onRowUnbound();
        assertThat(lift.isStarted()).isFalse();
        assertAtRest(card);
        card.setTranslationZ(4f);
        mRoot.removeView(card);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(lift.getDuration() * 2));
        assertThat(card.getTranslationZ()).isEqualTo(4f);
    }

    @Test
    public void disabledAnimationsSnapToFocusedScaleAndResetOnDetach() {
        final TvCardFrame card = new TvCardFrame(mController.get());
        mRoot.addView(card);
        final float original = ValueAnimator.getDurationScale();
        try {
            setAnimatorScale(0f);
            TvFocusHelper.applyFocusLift(card, true);
            assertThat(card.getTag(R.id.tv_focus_animator_tag)).isNull();
            assertLifted(card);
            mRoot.removeView(card);
            assertAtRest(card);
        } finally {
            setAnimatorScale(original);
        }
    }

    @Test
    public void pendingInitialFocusCannotStealFocusAfterHostDetachesAndReturns() {
        final View search = new View(mController.get());
        search.setFocusableInTouchMode(true);
        mRoot.addView(search);
        final FrameLayout host = new FrameLayout(mController.get());
        mRoot.addView(host);
        assertThat(host.isAttachedToWindow()).isTrue();
        TvFocusHelper.requestInitialContentFocus(host);
        mRoot.removeView(host);
        mRoot.addView(host);
        final View card = new View(mController.get());
        card.setFocusableInTouchMode(true);
        host.addView(card);
        assertThat(search.requestFocus()).isTrue();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(mRoot.findFocus()).isSameAs(search);
        TvFocusHelper.requestInitialContentFocus(host);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(mRoot.findFocus()).isSameAs(card);
    }

    private static void setAnimatorScale(final float scale) {
        ReflectionHelpers.callStaticMethod(
                ValueAnimator.class,
                "setDurationScale",
                ReflectionHelpers.ClassParameter.from(float.class, scale));
    }

    private static ObjectAnimator advanceLift(final View card) {
        final ObjectAnimator lift = (ObjectAnimator) card.getTag(R.id.tv_focus_animator_tag);
        assertThat(lift).isNotNull();
        assertThat(lift.isRunning()).isTrue();
        lift.setCurrentPlayTime(lift.getDuration() / 2);
        assertThat(card.getScaleX()).isGreaterThan(1f).isLessThan(1.05f);
        assertThat(card.getScaleY()).isEqualTo(card.getScaleX());
        assertThat(card.getTranslationZ()).isPositive();
        assertThat(card.hasTransientState()).isFalse();
        return lift;
    }

    private static void assertLifted(final View card) {
        assertThat(card.getScaleX()).isEqualTo(1.05f);
        assertThat(card.getScaleY()).isEqualTo(1.05f);
        assertThat(card.getTranslationZ())
                .isEqualTo(card.getResources().getDimension(R.dimen.tv_focus_elevation));
    }

    private static void assertAtRest(final View card) {
        assertThat(card.getTag(R.id.tv_focus_animator_tag)).isNull();
        assertThat(card.getScaleX()).isEqualTo(1f);
        assertThat(card.getScaleY()).isEqualTo(1f);
        assertThat(card.getTranslationZ()).isZero();
        assertThat(card.hasTransientState()).isFalse();
    }
}
