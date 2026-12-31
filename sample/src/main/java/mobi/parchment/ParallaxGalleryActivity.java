// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.annotation.Nullable;
import java.util.Arrays;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.data.AtlasPair;
import mobi.parchment.data.AtlasWalk;
import mobi.parchment.host.BaseSampleActivity;
import mobi.parchment.host.CaptureHooks;
import mobi.parchment.host.TvMode;
import mobi.parchment.playground.OrientationOption;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.atlas.AtlasAdapter;
import mobi.parchment.ui.feature.atlas.AtlasDepthBackdropController;
import mobi.parchment.ui.feature.atlas.AtlasFieldLog;
import mobi.parchment.ui.feature.atlas.AtlasPairBuilder;
import mobi.parchment.ui.feature.atlas.FieldNotesPattern;
import mobi.parchment.ui.feature.atlas.HardwarePlaneStatusMonitor;
import mobi.parchment.ui.feature.atlas.HardwarePlaneStatusMonitor.ActivePlaneProbe;
import mobi.parchment.ui.widget.CropParallaxPolicy;
import mobi.parchment.ui.widget.DepthBackdropDrawable;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.ParallaxOptions;
import mobi.parchment.widget.adapterview.ParallaxView;
import mobi.parchment.widget.adapterview.RecyclerParallaxView;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;

public final class ParallaxGalleryActivity extends BaseSampleActivity {
    public static final String WALK = "walk";
    private static final String CHOOSING_WALK = "choosingWalk";
    public static final String CUSTOM = "customPair";
    private static final String REDUCED = "reduced";
    private static final String HARDWARE_PLANE = "hardwarePlane";
    private static final String DEPTH_BACKDROP = "depthBackdrop";
    private static final String CROP_PARALLAX = "cropParallax";
    private static final float CROP_MAX_TRAVEL_DP = 24f;
    private boolean mReduced;
    private boolean mHardwarePlane;
    private boolean mDepthBackdropEnabled;
    private boolean mCropParallaxEnabled;
    private AtlasWalk mWalk;
    private AtlasPair mCustom;
    private AlertDialog mChooser;
    private AlertDialog mTvOptionsDialog;
    private HardwarePlaneStatusMonitor mPlaneStatus;
    private AtlasDepthBackdropController mDepth;
    private CropParallaxPolicy mCropParallaxPolicy;
    private AdpfWorkloadHintSink mAdpfSink;
    private AbstractAdapterView<?, ?> mAdpfHost;
    private AbstractAdapterView<?, ?> mCropHost;
    @Nullable private CaptureHooks.Session mCaptureHarness;

    @Override
    protected void onCreate(final Bundle savedState) {
        super.onCreate(savedState);
        setContentView(R.layout.activity_atlas);
        mReduced = savedState != null && savedState.getBoolean(REDUCED);
        mHardwarePlane = savedState != null && savedState.getBoolean(HARDWARE_PLANE);
        mDepthBackdropEnabled = savedState != null && savedState.getBoolean(DEPTH_BACKDROP);
        mCropParallaxEnabled = savedState != null && savedState.getBoolean(CROP_PARALLAX);
        mAdpfSink = AdpfWorkloadHintSink.create();
        mPlaneStatus = new HardwarePlaneStatusMonitor(this, findViewById(R.id.atlas_plane_status));
        mDepth = new AtlasDepthBackdropController(findViewById(R.id.atlas_stage));
        final boolean tvMode = isTv();
        final Intent intent = getIntent();
        final Bundle custom = intent == null ? null : intent.getBundleExtra(CUSTOM);
        final Button navigate = findViewById(R.id.atlas_navigate);
        if (custom == null) {
            setTitle(R.string.atlas_name);
            final String walk =
                    savedState == null
                            ? (intent == null ? null : intent.getStringExtra(WALK))
                            : savedState.getString(WALK);
            showWalk(parseWalk(walk));
            navigate.setText(R.string.atlas_choose_walk);
            if (savedState != null && savedState.getBoolean(CHOOSING_WALK)) chooseWalk();
        } else {
            setTitle(R.string.atlas_pair_setup);
            mCustom = AtlasPair.fromBundle(custom);
            showScene(
                    getText(R.string.atlas_custom_preview),
                    AtlasPairBuilder.description(this, mCustom),
                    mCustom.mPresentation,
                    AtlasPairBuilder.create(this, mCustom));
            navigate.setText(R.string.atlas_edit_setup);
        }
        navigate.setOnClickListener(new Navigate(this));
        final View tvOptions = findViewById(R.id.atlas_tv_options);
        if (tvOptions != null) {
            tvOptions.setOnClickListener(new ShowAtlasTvOptions(this));
            if (tvMode) {
                tvOptions.setVisibility(View.VISIBLE);
            }
        }
        if (tvMode) {
            TvMode.applyTopAndHorizontalOverscanPadding(findViewById(R.id.sample_content));
            setTvHint(CaptureHooks.shouldHideChrome(this) ? 0 : R.string.tv_hint_atlas);
            final TextView modeHint = findViewById(R.id.atlas_mode);
            if (modeHint != null) {
                modeHint.setContentDescription(getString(R.string.tv_hint_atlas));
            }
        }
        mCaptureHarness =
                CaptureHooks.attachScroll(
                        this,
                        findViewById(R.id.atlas_stage),
                        resolveActiveAdapterPlane(currentPair()),
                        R.id.atlas_walk_title,
                        R.id.atlas_walk_hint,
                        R.id.atlas_plane_status,
                        R.id.atlas_mode,
                        R.id.atlas_navigate);
    }

    private static AtlasWalk parseWalk(@Nullable final String raw) {
        if (raw == null) {
            return AtlasWalk.PASSAGE;
        }
        try {
            return AtlasWalk.valueOf(raw);
        } catch (final IllegalArgumentException ignored) {
            return AtlasWalk.PASSAGE;
        }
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
        final MenuItem backdrop = menu.findItem(R.id.atlas_depth_backdrop);
        if (backdrop != null) backdrop.setChecked(mDepthBackdropEnabled);
        final MenuItem crop = menu.findItem(R.id.atlas_crop_parallax);
        if (crop != null) crop.setChecked(mCropParallaxEnabled);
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

    private View currentPair() {
        final FrameLayout stage = findViewById(R.id.atlas_stage);
        return stage.getChildAt(0);
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        final int id = item.getItemId();
        if (id == R.id.atlas_reduce_motion) {
            toggleReducedMotion();
            motionLabel(item);
            return true;
        }
        if (id == R.id.atlas_hardware_plane) {
            toggleHardwarePlane();
            item.setChecked(mHardwarePlane);
            return true;
        }
        if (id == R.id.atlas_depth_backdrop) {
            toggleDepthBackdrop();
            item.setChecked(mDepthBackdropEnabled);
            return true;
        }
        if (id == R.id.atlas_crop_parallax) {
            toggleCropParallax();
            item.setChecked(mCropParallaxEnabled);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onSaveInstanceState(final Bundle savedState) {
        super.onSaveInstanceState(savedState);
        savedState.putBoolean(REDUCED, mReduced);
        savedState.putBoolean(HARDWARE_PLANE, mHardwarePlane);
        savedState.putBoolean(DEPTH_BACKDROP, mDepthBackdropEnabled);
        savedState.putBoolean(CROP_PARALLAX, mCropParallaxEnabled);
        if (mWalk != null) savedState.putString(WALK, mWalk.name());
        savedState.putBoolean(CHOOSING_WALK, mChooser != null && mChooser.isShowing());
    }

    @Override
    protected boolean onSampleKeyDown(final int keyCode, final KeyEvent event) {
        final boolean repeating = event.getRepeatCount() > 0;
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_BUTTON_START) {
            if (!repeating) {
                showTvOptionsDialog();
            }
            return true;
        }
        if (mCustom == null && mWalk != null) {
            if (keyCode == KeyEvent.KEYCODE_BUTTON_L1 || keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN) {
                if (!repeating) {
                    stepWalk(-1);
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_BUTTON_R1 || keyCode == KeyEvent.KEYCODE_CHANNEL_UP) {
                if (!repeating) {
                    stepWalk(1);
                }
                return true;
            }
        }
        return false;
    }

    private void stepWalk(final int delta) {
        final AtlasWalk[] walks = AtlasWalk.values();
        final int next = (mWalk.ordinal() + delta + walks.length) % walks.length;
        showWalk(walks[next]);
        if (tvAudio() != null) {
            tvAudio().playFocusTick();
        }
    }

    void showTvOptionsDialog() {
        if (mTvOptionsDialog != null) {
            mTvOptionsDialog.dismiss();
        }
        final String on = getString(R.string.tv_state_on);
        final String off = getString(R.string.tv_state_off);
        final CharSequence[] items = {
            getString(R.string.atlas_choose_walk),
            getString(mReduced ? R.string.system_motion : R.string.reduce_motion),
            getString(R.string.atlas_hardware_plane) + ": " + (mHardwarePlane ? on : off),
            getString(R.string.atlas_depth_backdrop) + ": " + (mDepthBackdropEnabled ? on : off),
            getString(R.string.atlas_crop_parallax) + ": " + (mCropParallaxEnabled ? on : off)
        };
        mTvOptionsDialog =
                new AlertDialog.Builder(this)
                        .setTitle(R.string.tv_options_title)
                        .setItems(items, new AtlasTvOptionChoice(this))
                        .setNegativeButton(R.string.demo_close, null)
                        .show();
    }

    private void onAtlasTvOptionChosen(final int which) {
        if (which == 0) {
            if (mCustom == null) {
                chooseWalk();
            } else {
                finish();
            }
        } else if (which == 1) {
            toggleReducedMotion();
        } else if (which == 2) {
            toggleHardwarePlane();
        } else if (which == 3) {
            toggleDepthBackdrop();
        } else if (which == 4) {
            toggleCropParallax();
        }
    }

    private void toggleReducedMotion() {
        mReduced = !mReduced;
        mDepth.setReducedMotion(mReduced);
        if (mCropParallaxPolicy != null) {
            mCropParallaxPolicy.setReducedMotion(mReduced);
            if (mCropHost != null) {
                mCropHost.refreshItemMotion();
            }
        }
        final View pair = currentPair();
        if (pair != null) {
            applyMotion(pair);
            if (mHardwarePlane) {
                mPlaneStatus.update();
            }
        }
    }

    private void toggleHardwarePlane() {
        mHardwarePlane = !mHardwarePlane;
        final View pair = currentPair();
        if (pair != null) {
            applyHardwarePlane(pair, mHardwarePlane);
        }
        mPlaneStatus.observe(mHardwarePlane ? pair : null);
    }

    private void toggleDepthBackdrop() {
        mDepthBackdropEnabled = !mDepthBackdropEnabled;
        syncDepthBackdropAndBlur(currentPair());
    }

    private void toggleCropParallax() {
        mCropParallaxEnabled = !mCropParallaxEnabled;
        syncCropParallax(currentPair());
    }

    @Override
    protected void onDestroy() {
        if (mCaptureHarness != null) {
            mCaptureHarness.close();
            mCaptureHarness = null;
        }
        if (mTvOptionsDialog != null) {
            mTvOptionsDialog.dismiss();
            mTvOptionsDialog = null;
        }
        if (mDepth != null) {
            mDepth.clear();
        }
        clearCropParallax();
        detachAdpfHost();
        if (mAdpfSink != null) {
            mAdpfSink.close();
            mAdpfSink = null;
        }
        if (mPlaneStatus != null) {
            mPlaneStatus.clear();
        }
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
        mPlaneStatus.clear();
        mDepth.clear();
        clearCropParallax();
        detachAdpfHost();
        final FrameLayout stage = findViewById(R.id.atlas_stage);
        final View previous = stage.getChildAt(0);
        if (previous != null) applyHardwarePlane(previous, false);
        stage.removeAllViews();
        applyMotion(pair);
        applyHardwarePlane(pair, mHardwarePlane);
        stage.addView(pair);
        attachAdpfHost(pair);
        syncDepthBackdropAndBlur(pair);
        syncCropParallax(pair);
        mPlaneStatus.observe(mHardwarePlane ? pair : null);
    }

    private void attachAdpfHost(final View pair) {
        detachAdpfHost();
        if (mAdpfSink == null) {
            return;
        }
        final AbstractAdapterView<?, ?> host = resolveActiveAdapterPlane(pair);
        if (host == null) {
            return;
        }
        mAdpfHost = host;
        host.setWorkloadHintSink(mAdpfSink);
        host.setGpuWorkloadHintsEnabled(true);
    }

    private void detachAdpfHost() {
        if (mAdpfHost != null) {
            mAdpfHost.setWorkloadHintSink(null);
            mAdpfHost.setGpuWorkloadHintsEnabled(false);
            mAdpfHost = null;
        }
    }

    private void syncDepthBackdropAndBlur(final View pair) {
        if (!mDepthBackdropEnabled || pair == null) {
            mDepth.clear();
            return;
        }
        final boolean vertical = isVerticalPair(pair);
        mDepth.show(pair, vertical, mReduced);
    }

    private void syncCropParallax(final View pair) {
        clearCropParallax();
        if (!mCropParallaxEnabled || pair == null) {
            return;
        }
        final AbstractAdapterView<?, ?> host = resolveBackgroundAdapterPlane(pair);
        if (host == null) {
            return;
        }
        if (mCropParallaxPolicy == null) {
            final float maxTravelPx =
                    CROP_MAX_TRAVEL_DP * getResources().getDisplayMetrics().density;
            mCropParallaxPolicy = new CropParallaxPolicy(maxTravelPx);
        }
        mCropParallaxPolicy.setReducedMotion(mReduced);
        mCropHost = host;
        host.setItemMotionPolicy(mCropParallaxPolicy);
    }

    private void clearCropParallax() {
        if (mCropHost != null) {
            mCropHost.setItemMotionPolicy(null);
            mCropHost = null;
        }
    }

    private boolean isVerticalPair(final View pair) {
        if (mWalk != null) {
            return mWalk != AtlasWalk.PASSAGE;
        }
        if (mCustom != null) {
            return mCustom.mFront.getOrientation() == OrientationOption.vertical;
        }
        final View foreground = pair.findViewById(R.id.atlas_foreground);
        return foreground != null
                && (foreground.canScrollVertically(1) || foreground.canScrollVertically(-1));
    }

    private static AbstractAdapterView<?, ?> resolveActiveAdapterPlane(final View pair) {
        if (pair == null) {
            return null;
        }
        final View foreground = pair.findViewById(R.id.atlas_foreground);
        if (foreground instanceof AbstractAdapterView<?, ?>) {
            return (AbstractAdapterView<?, ?>) foreground;
        }
        return resolveBackgroundAdapterPlane(pair);
    }

    private static AbstractAdapterView<?, ?> resolveBackgroundAdapterPlane(final View pair) {
        if (pair == null) {
            return null;
        }
        final View background = pair.findViewById(R.id.atlas_background);
        if (background instanceof AbstractAdapterView<?, ?>) {
            return (AbstractAdapterView<?, ?>) background;
        }
        return null;
    }

    void setActivePlaneProbeForTest(final ActivePlaneProbe probe) {
        mPlaneStatus.setProbeForTest(probe);
    }

    int planePreDrawDispatchCountForTest() {
        return mPlaneStatus.dispatchCountForTest();
    }

    boolean isMotionReduced() {
        return mReduced;
    }

    boolean isPlaneStatusObserving() {
        return mPlaneStatus.isObserving();
    }

    boolean hasPlaneStatusAttachListener() {
        return mPlaneStatus.hasAttachListener();
    }

    boolean isPlaneStatusUpdatePending() {
        return mPlaneStatus.isPending();
    }

    DepthBackdropDrawable depthBackdropForTest() {
        return mDepth.backdrop();
    }

    CropParallaxPolicy cropParallaxPolicyForTest() {
        return mCropParallaxPolicy;
    }

    boolean isDepthBackdropEnabledForTest() {
        return mDepthBackdropEnabled;
    }

    boolean isCropParallaxEnabledForTest() {
        return mCropParallaxEnabled;
    }

    boolean isAdpfTornDownForTest() {
        return mAdpfSink == null && mAdpfHost == null;
    }

    View blurredBackgroundForTest() {
        return mDepth.blurredBackground();
    }

    private static void addPrintPattern(final GridPatternView<?> pattern) {
        pattern.addGridPatternGroupDefinition(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 3, 4),
                        new GridPatternItemDefinition(3, 0, 2, 2),
                        new GridPatternItemDefinition(3, 2, 2, 2)));
    }

    private static final class ShowAtlasTvOptions implements View.OnClickListener {
        private final ParallaxGalleryActivity mActivity;

        private ShowAtlasTvOptions(final ParallaxGalleryActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onClick(final View view) {
            mActivity.showTvOptionsDialog();
        }
    }

    private static final class AtlasTvOptionChoice implements DialogInterface.OnClickListener {
        private final ParallaxGalleryActivity mActivity;

        private AtlasTvOptionChoice(final ParallaxGalleryActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onClick(final DialogInterface dialog, final int which) {
            dialog.dismiss();
            mActivity.onAtlasTvOptionChosen(which);
        }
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
}
