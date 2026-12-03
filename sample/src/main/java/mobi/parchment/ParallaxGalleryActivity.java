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
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.RadioGroup;
import android.widget.TextView;
import java.util.Arrays;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.ParallaxOptions;
import mobi.parchment.widget.adapterview.ParallaxView;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;

public final class ParallaxGalleryActivity extends Activity {
    private static final String WALK = "walk";
    private static final String ISOLATED = "isolated";
    private static final int CHOOSE_WALK = Menu.FIRST;
    private static final ParallaxOptions ONE_SCENE =
            new ParallaxOptions.Builder()
                    .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                    .build();

    private AtlasWalk mWalk;
    private ParallaxView mPair;
    private RadioGroup mPresentation;
    private AlertDialog mChooser;

    static Intent intentFor(final Context context, final AtlasWalk walk) {
        return new Intent(context, ParallaxGalleryActivity.class).putExtra(WALK, walk.name());
    }

    @Override
    protected void onCreate(final Bundle savedState) {
        super.onCreate(savedState);
        setContentView(R.layout.activity_atlas);
        setTitle(R.string.atlas_name);
        getActionBar().setDisplayHomeAsUpEnabled(true);
        mPresentation = findViewById(R.id.atlas_presentation);
        final boolean isolated = savedState != null && savedState.getBoolean(ISOLATED);
        mPresentation.check(isolated ? R.id.atlas_one_scene : R.id.atlas_strip);
        final String walk =
                savedState == null ? getIntent().getStringExtra(WALK) : savedState.getString(WALK);
        showWalk(walk == null ? AtlasWalk.PASSAGE : AtlasWalk.valueOf(walk));
        mPresentation.setOnCheckedChangeListener(new ChoosePresentation(this));
    }

    @Override
    public boolean onCreateOptionsMenu(final Menu menu) {
        final MenuItem walks = menu.add(Menu.NONE, CHOOSE_WALK, Menu.NONE, R.string.atlas_walks);
        walks.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        if (item.getItemId() == CHOOSE_WALK) {
            chooseWalk();
            return true;
        }
        return UpIsBack.handles(this, item) || super.onOptionsItemSelected(item);
    }

    @Override
    protected void onSaveInstanceState(final Bundle savedState) {
        super.onSaveInstanceState(savedState);
        savedState.putString(WALK, mWalk.name());
        savedState.putBoolean(ISOLATED, isIsolated());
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
        final TextView title = findViewById(R.id.atlas_walk_title);
        title.setText(walk.mTitle);
        final TextView hint = findViewById(R.id.atlas_walk_hint);
        hint.setText(walk.mHint);
        final FrameLayout stage = findViewById(R.id.atlas_stage);
        stage.removeAllViews();
        mPair = (ParallaxView) getLayoutInflater().inflate(walk.mLayout, stage, false);
        final AbstractAdapterView<BaseAdapter, ?> back = mPair.findViewById(R.id.atlas_background);
        final AbstractAdapterView<BaseAdapter, ?> front = mPair.findViewById(R.id.atlas_foreground);
        if (walk == AtlasWalk.FIELD_CARDS)
            addNotePattern(mPair.findViewById(R.id.atlas_foreground));
        if (walk == AtlasWalk.CONTACT_SHEETS)
            addPrintPattern(mPair.findViewById(R.id.atlas_background));
        back.setAdapter(new AtlasAdapter(this, walk, walk.mBackground));
        front.setAdapter(new AtlasAdapter(this, walk, walk.mForeground));
        setPresentation();
        stage.addView(mPair);
    }

    private static void addNotePattern(final GridPatternView<?> pattern) {
        pattern.addGridPatternGroupDefinition(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 3, 4),
                        new GridPatternItemDefinition(3, 2, 2, 4),
                        new GridPatternItemDefinition(5, 1, 2, 4)));
    }

    private static void addPrintPattern(final GridPatternView<?> pattern) {
        pattern.addGridPatternGroupDefinition(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 3, 4),
                        new GridPatternItemDefinition(3, 0, 2, 2),
                        new GridPatternItemDefinition(3, 2, 2, 2)));
    }

    private boolean isIsolated() {
        return mPresentation.getCheckedRadioButtonId() == R.id.atlas_one_scene;
    }

    private void setPresentation() {
        mPair.setOptions(isIsolated() ? ONE_SCENE : ParallaxOptions.DEFAULT);
    }

    private static final class ChoosePresentation implements RadioGroup.OnCheckedChangeListener {
        private final ParallaxGalleryActivity mActivity;

        ChoosePresentation(final ParallaxGalleryActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onCheckedChanged(final RadioGroup group, final int checkedId) {
            mActivity.setPresentation();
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
