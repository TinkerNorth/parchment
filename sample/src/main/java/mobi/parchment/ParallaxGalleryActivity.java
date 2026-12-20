// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.Arrays;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.ParallaxOptions;
import mobi.parchment.widget.adapterview.ParallaxView;
import mobi.parchment.widget.adapterview.RecyclerParallaxView;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;

public final class ParallaxGalleryActivity extends Activity {
    private static final String WALK = "walk";
    private static final String CHOOSING_WALK = "choosingWalk";
    private static final String CUSTOM = "customPair";
    private static final String REDUCED = "reduced";
    private static final String HARDWARE_PLANE = "hardwarePlane";
    private boolean mReduced;
    private boolean mHardwarePlane;
    private AtlasWalk mWalk;
    private AtlasPair mCustom;
    private AlertDialog mChooser;
    private TextView mPlaneStatus;
    private View mAttachListenerPair;
    private View mObservedPair;
    private ViewTreeObserver mObservedTree;
    private boolean mHasRenderedPlaneStatus;
    private boolean mLastDisplayedPlaneActive;
    private boolean mPlaneStatusPending;
    private ActivePlaneProbe mActivePlaneProbe;
    private int mPlanePreDrawDispatchCount;
    private final View.OnAttachStateChangeListener mPlaneStatusAttach = new PlaneStatusAttach(this);
    private final ViewTreeObserver.OnPreDrawListener mPlaneStatusPreDraw =
            new PlaneStatusPreDraw(this);
    private final Runnable mPlaneStatusRunnable = new PlaneStatusRunnable(this);

    static Intent intentFor(final Context context, final AtlasWalk walk) {
        return new Intent(context, ParallaxGalleryActivity.class).putExtra(WALK, walk.name());
    }

    static Intent intentFor(final Context context, final AtlasPair pair) {
        return new Intent(context, ParallaxGalleryActivity.class).putExtra(CUSTOM, pair.toBundle());
    }

    @Override
    protected void onCreate(final Bundle savedState) {
        super.onCreate(savedState);
        setContentView(R.layout.activity_atlas);
        mReduced = savedState != null && savedState.getBoolean(REDUCED);
        mHardwarePlane = savedState != null && savedState.getBoolean(HARDWARE_PLANE);
        mPlaneStatus = findViewById(R.id.atlas_plane_status);
        getActionBar().setDisplayHomeAsUpEnabled(true);
        final Bundle custom = getIntent().getBundleExtra(CUSTOM);
        final Button navigate = findViewById(R.id.atlas_navigate);
        if (custom == null) {
            setTitle(R.string.atlas_name);
            final String walk =
                    savedState == null
                            ? getIntent().getStringExtra(WALK)
                            : savedState.getString(WALK);
            showWalk(walk == null ? AtlasWalk.PASSAGE : AtlasWalk.valueOf(walk));
            navigate.setText(R.string.atlas_choose_walk);
            if (savedState != null && savedState.getBoolean(CHOOSING_WALK)) chooseWalk();
        } else {
            setTitle(R.string.atlas_pair_setup);
            mCustom = AtlasPair.fromBundle(custom);
            showScene(
                    getText(R.string.atlas_custom_preview),
                    mCustom.description(this),
                    mCustom.mPresentation,
                    mCustom.create(this));
            navigate.setText(R.string.atlas_edit_setup);
        }
        navigate.setOnClickListener(new Navigate(this));
    }

    @Override
    public boolean onCreateOptionsMenu(final Menu menu) {
        getMenuInflater().inflate(R.menu.atlas, menu);
        syncMenuItems(menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(final Menu menu) {
        syncMenuItems(menu);
        return super.onPrepareOptionsMenu(menu);
    }

    private void syncMenuItems(final Menu menu) {
        final MenuItem reduce = menu.findItem(R.id.atlas_reduce_motion);
        if (reduce != null) motionLabel(reduce);
        final MenuItem hardware = menu.findItem(R.id.atlas_hardware_plane);
        if (hardware != null) hardware.setChecked(mHardwarePlane);
    }

    private void motionLabel(final MenuItem item) {
        item.setTitle(mReduced ? R.string.system_motion : R.string.reduce_motion);
    }

    private void applyMotion(final View pair) {
        if (pair instanceof RecyclerParallaxView) {
            ((RecyclerParallaxView) pair).setMotionEnabled(!mReduced);
        } else if (pair instanceof ParallaxView) {
            ((ParallaxView) pair).setMotionEnabled(!mReduced);
        }
    }

    private static void applyHardwarePlane(final View pair, final boolean enabled) {
        if (pair instanceof RecyclerParallaxView) {
            ((RecyclerParallaxView) pair).setHardwareBackgroundPlaneEnabled(enabled);
        } else if (pair instanceof ParallaxView) {
            ((ParallaxView) pair).setHardwareBackgroundPlaneEnabled(enabled);
        }
    }

    private boolean isHardwarePlaneActive(final View pair) {
        if (mActivePlaneProbe != null) {
            return mActivePlaneProbe.isHardwarePlaneActive(pair);
        }
        if (pair instanceof RecyclerParallaxView) {
            return ((RecyclerParallaxView) pair).isHardwareBackgroundPlaneActive();
        }
        if (pair instanceof ParallaxView) {
            return ((ParallaxView) pair).isHardwareBackgroundPlaneActive();
        }
        return false;
    }

    private View currentPair() {
        final FrameLayout stage = findViewById(R.id.atlas_stage);
        return stage.getChildAt(0);
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        final int id = item.getItemId();
        if (id == R.id.atlas_reduce_motion) {
            mReduced = !mReduced;
            motionLabel(item);
            final View pair = currentPair();
            if (pair != null) {
                applyMotion(pair);
                if (mHardwarePlane) {
                    updatePlaneStatus(pair);
                }
            }
            return true;
        }
        if (id == R.id.atlas_hardware_plane) {
            mHardwarePlane = !mHardwarePlane;
            item.setChecked(mHardwarePlane);
            final View pair = currentPair();
            if (pair != null) {
                applyHardwarePlane(pair, mHardwarePlane);
            }
            syncPlaneStatusObservation(pair);
            return true;
        }
        return UpIsBack.handles(this, item) || super.onOptionsItemSelected(item);
    }

    @Override
    protected void onSaveInstanceState(final Bundle savedState) {
        super.onSaveInstanceState(savedState);
        savedState.putBoolean(REDUCED, mReduced);
        savedState.putBoolean(HARDWARE_PLANE, mHardwarePlane);
        if (mWalk != null) savedState.putString(WALK, mWalk.name());
        savedState.putBoolean(CHOOSING_WALK, mChooser != null && mChooser.isShowing());
    }

    @Override
    protected void onDestroy() {
        unregisterPlaneStatusListener();
        cancelPendingPlaneStatus();
        if (mChooser != null) mChooser.dismiss();
        super.onDestroy();
    }

    private void chooseWalk() {
        final AtlasWalk[] walks = AtlasWalk.values();
        final CharSequence[] names = new CharSequence[walks.length];
        for (int index = 0; index < walks.length; index++)
            names[index] = getText(walks[index].mTitle);
        mChooser =
                new AlertDialog.Builder(this)
                        .setTitle(R.string.atlas_choose_walk)
                        .setSingleChoiceItems(names, mWalk.ordinal(), new ChooseWalk(this, walks))
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
    }

    private void showWalk(final AtlasWalk walk) {
        mWalk = walk;
        final FrameLayout stage = findViewById(R.id.atlas_stage);
        final View pair = getLayoutInflater().inflate(walk.mLayout, stage, false);
        if (walk == AtlasWalk.FIELD_LOG) AtlasFieldLog.install((RecyclerParallaxView) pair);
        else installNativeWalk((ParallaxView) pair, walk);
        showScene(getText(walk.mTitle), getText(walk.mHint), walk.mPresentation, pair);
    }

    private void installNativeWalk(final ParallaxView pair, final AtlasWalk walk) {
        final AbstractAdapterView<BaseAdapter, ?> back = pair.findViewById(R.id.atlas_background);
        final AbstractAdapterView<BaseAdapter, ?> front = pair.findViewById(R.id.atlas_foreground);
        if (walk == AtlasWalk.FIELD_CARDS)
            FieldNotesPattern.addTo(pair.findViewById(R.id.atlas_foreground));
        if (walk == AtlasWalk.CONTACT_SHEETS)
            addPrintPattern(pair.findViewById(R.id.atlas_background));
        back.setAdapter(new AtlasAdapter(this, walk, walk.mBackground));
        final AtlasAdapter captions = new AtlasAdapter(this, walk, walk.mForeground);
        if (walk == AtlasWalk.PASSAGE) captions.preparePassageCaptions(front);
        front.setAdapter(captions);
        pair.setOptions(walk.mOptions);
    }

    private void showScene(
            final CharSequence name,
            final CharSequence hint,
            final ParallaxOptions.Presentation presentation,
            final View pair) {
        final TextView title = findViewById(R.id.atlas_walk_title);
        title.setText(name);
        final TextView subtitle = findViewById(R.id.atlas_walk_hint);
        subtitle.setText(hint);
        final TextView mode = findViewById(R.id.atlas_mode);
        mode.setText(
                presentation == ParallaxOptions.Presentation.STRIP
                        ? R.string.atlas_strip
                        : R.string.atlas_isolated);
        unregisterPlaneStatusListener();
        cancelPendingPlaneStatus();
        final FrameLayout stage = findViewById(R.id.atlas_stage);
        final View previous = stage.getChildAt(0);
        if (previous != null) applyHardwarePlane(previous, false);
        stage.removeAllViews();
        applyMotion(pair);
        applyHardwarePlane(pair, mHardwarePlane);
        stage.addView(pair);
        syncPlaneStatusObservation(pair);
    }

    private void syncPlaneStatusObservation(final View pair) {
        unregisterPlaneStatusListener();
        cancelPendingPlaneStatus();
        if (!mHardwarePlane || pair == null) {
            mHasRenderedPlaneStatus = false;
            mLastDisplayedPlaneActive = false;
            mPlaneStatus.setVisibility(View.GONE);
            return;
        }
        mAttachListenerPair = pair;
        pair.addOnAttachStateChangeListener(mPlaneStatusAttach);
        if (pair.isAttachedToWindow()) {
            attachPlaneStatusPreDraw(pair);
        }
        mPlaneStatus.setVisibility(View.VISIBLE);
        mHasRenderedPlaneStatus = false;
        updatePlaneStatus(pair);
    }

    private void attachPlaneStatusPreDraw(final View pair) {
        removePlaneStatusPreDraw();
        final ViewTreeObserver tree = pair.getViewTreeObserver();
        if (tree.isAlive()) {
            mObservedPair = pair;
            mObservedTree = tree;
            tree.addOnPreDrawListener(mPlaneStatusPreDraw);
        }
    }

    private void removePlaneStatusPreDraw() {
        if (mObservedTree != null && mObservedTree.isAlive()) {
            mObservedTree.removeOnPreDrawListener(mPlaneStatusPreDraw);
        }
        if (mObservedPair != null) {
            final ViewTreeObserver pairTree = mObservedPair.getViewTreeObserver();
            if (pairTree != mObservedTree && pairTree.isAlive()) {
                pairTree.removeOnPreDrawListener(mPlaneStatusPreDraw);
            }
        }
        mObservedTree = null;
        mObservedPair = null;
    }

    private void unregisterPlaneStatusListener() {
        if (mObservedTree == null && mObservedPair == null && mAttachListenerPair == null) {
            return;
        }
        if (mAttachListenerPair != null) {
            mAttachListenerPair.removeOnAttachStateChangeListener(mPlaneStatusAttach);
            mAttachListenerPair = null;
        }
        removePlaneStatusPreDraw();
    }

    private void onPlaneViewAttached(final View view) {
        if (!mHardwarePlane || isFinishing() || isDestroyed() || view != mAttachListenerPair) {
            return;
        }
        attachPlaneStatusPreDraw(view);
        updatePlaneStatus(view);
    }

    private void onPlaneViewDetached(final View view) {
        if (view != mAttachListenerPair) {
            return;
        }
        unregisterPlaneStatusListener();
        cancelPendingPlaneStatus();
    }

    private void updatePlaneStatus(final View pair) {
        final boolean active = isHardwarePlaneActive(pair);
        if (pair.isInLayout() || mPlaneStatus.isInLayout()) {
            schedulePlaneStatus(active);
            return;
        }
        cancelPendingPlaneStatus();
        renderPlaneStatus(active);
    }

    private void onPlanePreDraw() {
        mPlanePreDrawDispatchCount++;
        if (!mHardwarePlane || isFinishing() || isDestroyed()) {
            return;
        }
        final View pair = currentPair();
        if (pair == null) {
            return;
        }
        schedulePlaneStatus(isHardwarePlaneActive(pair));
    }

    private void schedulePlaneStatus(final boolean active) {
        if (mHasRenderedPlaneStatus && active == mLastDisplayedPlaneActive) {
            return;
        }
        if (mPlaneStatusPending) {
            return;
        }
        mPlaneStatusPending = true;
        mPlaneStatus.post(mPlaneStatusRunnable);
    }

    private void cancelPendingPlaneStatus() {
        mPlaneStatusPending = false;
        if (mPlaneStatus != null) {
            mPlaneStatus.removeCallbacks(mPlaneStatusRunnable);
        }
    }

    private void runPendingPlaneStatus() {
        mPlaneStatusPending = false;
        if (!mHardwarePlane || isFinishing() || isDestroyed()) {
            return;
        }
        final View pair = currentPair();
        if (pair == null) {
            return;
        }
        renderPlaneStatus(isHardwarePlaneActive(pair));
    }

    private void renderPlaneStatus(final boolean active) {
        if (mHasRenderedPlaneStatus && active == mLastDisplayedPlaneActive) {
            return;
        }
        mHasRenderedPlaneStatus = true;
        mLastDisplayedPlaneActive = active;
        mPlaneStatus.setText(
                active
                        ? R.string.atlas_hardware_plane_active
                        : R.string.atlas_hardware_plane_fallback);
    }

    interface ActivePlaneProbe {
        boolean isHardwarePlaneActive(View pair);
    }

    void setActivePlaneProbeForTest(final ActivePlaneProbe probe) {
        mActivePlaneProbe = probe;
    }

    int planePreDrawDispatchCountForTest() {
        return mPlanePreDrawDispatchCount;
    }

    boolean isMotionReduced() {
        return mReduced;
    }

    boolean isPlaneStatusObserving() {
        return mObservedTree != null;
    }

    boolean hasPlaneStatusAttachListener() {
        return mAttachListenerPair != null;
    }

    boolean isPlaneStatusUpdatePending() {
        return mPlaneStatusPending;
    }

    private static void addPrintPattern(final GridPatternView<?> pattern) {
        pattern.addGridPatternGroupDefinition(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 3, 4),
                        new GridPatternItemDefinition(3, 0, 2, 2),
                        new GridPatternItemDefinition(3, 2, 2, 2)));
    }

    private static final class Navigate implements View.OnClickListener {
        private final ParallaxGalleryActivity mActivity;

        Navigate(final ParallaxGalleryActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onClick(final View view) {
            if (mActivity.mCustom == null) mActivity.chooseWalk();
            else mActivity.finish();
        }
    }

    private static final class ChooseWalk implements DialogInterface.OnClickListener {
        private final ParallaxGalleryActivity mActivity;
        private final AtlasWalk[] mWalks;

        ChooseWalk(final ParallaxGalleryActivity activity, final AtlasWalk[] walks) {
            mActivity = activity;
            mWalks = walks;
        }

        @Override
        public void onClick(final DialogInterface dialog, final int which) {
            final AtlasWalk walk = mWalks[which];
            if (mActivity.mWalk != walk) mActivity.showWalk(walk);
            dialog.dismiss();
        }
    }

    private static final class PlaneStatusAttach implements View.OnAttachStateChangeListener {
        private final ParallaxGalleryActivity mActivity;

        PlaneStatusAttach(final ParallaxGalleryActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onViewAttachedToWindow(final View view) {
            mActivity.onPlaneViewAttached(view);
        }

        @Override
        public void onViewDetachedFromWindow(final View view) {
            mActivity.onPlaneViewDetached(view);
        }
    }

    private static final class PlaneStatusPreDraw implements ViewTreeObserver.OnPreDrawListener {
        private final ParallaxGalleryActivity mActivity;

        PlaneStatusPreDraw(final ParallaxGalleryActivity activity) {
            mActivity = activity;
        }

        @Override
        public boolean onPreDraw() {
            mActivity.onPlanePreDraw();
            return true;
        }
    }

    private static final class PlaneStatusRunnable implements Runnable {
        private final ParallaxGalleryActivity mActivity;

        PlaneStatusRunnable(final ParallaxGalleryActivity activity) {
            mActivity = activity;
        }

        @Override
        public void run() {
            mActivity.runPendingPlaneStatus();
        }
    }
}
