// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import mobi.parchment.playground.CellSpacingOption;
import mobi.parchment.playground.OrientationOption;
import mobi.parchment.playground.PatternOption;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.RatioOption;
import mobi.parchment.playground.ViewKind;
import mobi.parchment.playground.ViewsPerCellOption;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.ParallaxOptions;

public final class AtlasSetupActivity extends Activity {
    private static final String FRONT = "foreground";
    private PlaygroundOptions mFront;

    static Intent intentFor(final Context context, final PlaygroundOptions foreground) {
        return new Intent(context, AtlasSetupActivity.class).putExtra(FRONT, foreground.toBundle());
    }

    @Override
    protected void onCreate(final Bundle savedState) {
        super.onCreate(savedState);
        setContentView(R.layout.activity_atlas_setup);
        if (getActionBar() != null) {
            getActionBar().setDisplayHomeAsUpEnabled(true);
        }
        final Intent intent = getIntent();
        mFront = PlaygroundOptions.fromBundle(intent == null ? null : intent.getBundleExtra(FRONT));
        final int direction =
                mFront.getOrientation() == OrientationOption.vertical
                        ? R.string.playground_vertical
                        : R.string.playground_horizontal;
        final TextView summary = findViewById(R.id.custom_foreground_summary);
        summary.setText(
                getString(
                        R.string.atlas_foreground_summary,
                        getString(mFront.getViewKind().getTitleResourceId()),
                        getString(direction)));

        final Spinner background = picker(R.id.custom_background, R.array.atlas_kinds);
        background.setSelection(ViewKind.gridPatternView.ordinal());
        picker(R.id.custom_members, R.array.atlas_members);
        picker(R.id.custom_pattern, R.array.atlas_patterns);
        picker(R.id.custom_ratio, R.array.atlas_ratios).setSelection(RatioOption.golden.ordinal());

        final Spinner presentation = picker(R.id.custom_presentation, R.array.atlas_presentations);
        picker(R.id.custom_alignment, R.array.atlas_alignments);
        final Spinner edges = picker(R.id.custom_edges, R.array.atlas_edges);
        picker(R.id.custom_underfill, R.array.atlas_gravities)
                .setSelection(ParallaxOptions.Gravity.CENTER.ordinal());
        picker(R.id.custom_curve, R.array.atlas_curves);
        picker(R.id.custom_interior, R.array.atlas_interiors);
        final Spinner seam = picker(R.id.custom_seam, R.array.atlas_seams);
        picker(R.id.custom_fallback, R.array.atlas_measurements);

        final PickerChanged dependent = new PickerChanged(this);
        background.setOnItemSelectedListener(dependent);
        presentation.setOnItemSelectedListener(dependent);
        seam.setOnItemSelectedListener(dependent);
        edges.setOnItemSelectedListener(dependent);

        final SeekBar handoff = findViewById(R.id.custom_handoff);
        final TextView value = findViewById(R.id.custom_handoff_value);
        final HandoffChanged label = new HandoffChanged(value);
        label.show(handoff.getProgress());
        handoff.setOnSeekBarChangeListener(label);
        refreshRows();
        findViewById(R.id.custom_preview_pair).setOnClickListener(new PreviewPair(this));
        TvMode.applyOverscanToActivityRoot(this);
    }

    private Spinner picker(final int id, final int entries) {
        final ArrayAdapter<CharSequence> adapter =
                ArrayAdapter.createFromResource(this, entries, R.layout.atlas_setup_option);
        final Spinner spinner = findViewById(id);
        spinner.setAdapter(adapter);
        return spinner;
    }

    private <T> T selected(final int id, final T[] choices) {
        final Spinner spinner = findViewById(id);
        return choices[spinner.getSelectedItemPosition()];
    }

    private void refreshRows() {
        final ViewKind background = selected(R.id.custom_background, ViewKind.values());
        final boolean patterned = background == ViewKind.gridPatternView;
        showRow(R.id.custom_members_row, background == ViewKind.gridView);
        showRow(R.id.custom_pattern_row, patterned);
        showRow(R.id.custom_ratio_row, patterned);
        final ParallaxOptions.Presentation presentation =
                selected(R.id.custom_presentation, ParallaxOptions.Presentation.values());
        final boolean strip = presentation == ParallaxOptions.Presentation.STRIP;
        final boolean circular = mFront.isCircularScroll();
        final ParallaxOptions.Seam seam = selected(R.id.custom_seam, ParallaxOptions.Seam.values());
        final boolean cutsBetweenScenes = !strip || (circular && seam == ParallaxOptions.Seam.CUT);
        showRow(R.id.custom_edge_row, strip && !circular);
        showRow(R.id.custom_underfill_row, strip);
        showRow(R.id.custom_seam_row, circular);
        showRow(R.id.custom_handoff_row, cutsBetweenScenes);
        final boolean measureGrid = needsGridEndpointMeasurements();
        showRow(R.id.custom_fallback_row, !measureGrid);
        showRow(R.id.custom_measure_grid_ends, measureGrid);
    }

    private boolean needsGridEndpointMeasurements() {
        final boolean standardGrid = mFront.getViewKind() == ViewKind.gridView;
        final boolean finite = !mFront.isCircularScroll();
        final boolean strip =
                selected(R.id.custom_presentation, ParallaxOptions.Presentation.values())
                        == ParallaxOptions.Presentation.STRIP;
        final boolean alignsEnds =
                selected(R.id.custom_edges, ParallaxOptions.Edges.values())
                        == ParallaxOptions.Edges.ENDS_TOGETHER;
        return standardGrid && finite && strip && alignsEnds;
    }

    private ParallaxOptions.Fallback effectiveFallback() {
        if (needsGridEndpointMeasurements()) {
            return ParallaxOptions.Fallback.MEASURE;
        }
        return selected(R.id.custom_fallback, ParallaxOptions.Fallback.values());
    }

    private void showRow(final int row, final boolean show) {
        findViewById(row).setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private PlaygroundOptions readBackground() {
        return new PlaygroundOptions.Builder()
                .viewKind(selected(R.id.custom_background, ViewKind.values()))
                .orientation(mFront.getOrientation())
                .cellSpacing(CellSpacingOption.small)
                .viewsPerCell(selected(R.id.custom_members, ViewsPerCellOption.values()))
                .pattern(selected(R.id.custom_pattern, PatternOption.values()))
                .ratio(selected(R.id.custom_ratio, RatioOption.values()))
                .build();
    }

    private AtlasPair read() {
        final SeekBar handoff = findViewById(R.id.custom_handoff);
        final double fraction = (double) handoff.getProgress() / handoff.getMax();
        return new AtlasPair(
                mFront,
                readBackground(),
                selected(R.id.custom_presentation, ParallaxOptions.Presentation.values()),
                selected(R.id.custom_alignment, ParallaxOptions.Alignment.values()),
                selected(R.id.custom_curve, ParallaxOptions.Curve.values()),
                selected(R.id.custom_edges, ParallaxOptions.Edges.values()),
                selected(R.id.custom_interior, ParallaxOptions.Interior.values()),
                selected(R.id.custom_underfill, ParallaxOptions.Gravity.values()),
                selected(R.id.custom_seam, ParallaxOptions.Seam.values()),
                fraction,
                effectiveFallback());
    }

    @Override
    protected void onRestoreInstanceState(final Bundle savedState) {
        super.onRestoreInstanceState(savedState);
        refreshRows();
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        return UpIsBack.handles(this, item) || super.onOptionsItemSelected(item);
    }

    private static final class PreviewPair implements View.OnClickListener {
        private final AtlasSetupActivity mActivity;

        PreviewPair(final AtlasSetupActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onClick(final View view) {
            mActivity.startActivity(ParallaxGalleryActivity.intentFor(mActivity, mActivity.read()));
        }
    }

    private static final class PickerChanged implements AdapterView.OnItemSelectedListener {
        private final AtlasSetupActivity mActivity;

        PickerChanged(final AtlasSetupActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onItemSelected(
                final AdapterView<?> parent, final View view, final int position, final long id) {
            mActivity.refreshRows();
        }

        @Override
        public void onNothingSelected(final AdapterView<?> parent) {}
    }

    private static final class HandoffChanged implements SeekBar.OnSeekBarChangeListener {
        private final TextView mLabel;

        HandoffChanged(final TextView label) {
            mLabel = label;
        }

        void show(final int percent) {
            mLabel.setText(mLabel.getResources().getString(R.string.atlas_handoff_label, percent));
        }

        @Override
        public void onProgressChanged(
                final SeekBar bar, final int progress, final boolean fromUser) {
            show(progress);
        }

        @Override
        public void onStartTrackingTouch(final SeekBar bar) {}

        @Override
        public void onStopTrackingTouch(final SeekBar bar) {}
    }
}
