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
    private boolean mReduced;
    private AtlasWalk mWalk;
    private AtlasPair mCustom;
    private AlertDialog mChooser;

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
        motionLabel(menu.findItem(R.id.atlas_reduce_motion));
        return true;
    }

    private void motionLabel(final MenuItem item) {
        item.setTitle(mReduced ? R.string.system_motion : R.string.reduce_motion);
    }

    private void applyMotion(final View pair) {
        if (pair instanceof RecyclerParallaxView)
            ((RecyclerParallaxView) pair).setMotionEnabled(!mReduced);
        else ((ParallaxView) pair).setMotionEnabled(!mReduced);
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        if (item.getItemId() == R.id.atlas_reduce_motion) {
            mReduced = !mReduced;
            motionLabel(item);
            final FrameLayout stage = findViewById(R.id.atlas_stage);
            applyMotion(stage.getChildAt(0));
            return true;
        }
        return UpIsBack.handles(this, item) || super.onOptionsItemSelected(item);
    }

    @Override
    protected void onSaveInstanceState(final Bundle savedState) {
        super.onSaveInstanceState(savedState);
        savedState.putBoolean(REDUCED, mReduced);
        if (mWalk != null) savedState.putString(WALK, mWalk.name());
        savedState.putBoolean(CHOOSING_WALK, mChooser != null && mChooser.isShowing());
    }

    @Override
    protected void onDestroy() {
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
        final FrameLayout stage = findViewById(R.id.atlas_stage);
        stage.removeAllViews();
        applyMotion(pair);
        stage.addView(pair);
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
}
