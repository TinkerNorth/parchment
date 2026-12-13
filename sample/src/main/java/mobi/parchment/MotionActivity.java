// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.Activity;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import mobi.parchment.recyclerview.AndroidXNestedFling;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.gridview.GridView;

public final class MotionActivity extends Activity
        implements RadioGroup.OnCheckedChangeListener,
                CompoundButton.OnCheckedChangeListener,
                View.OnClickListener {
    private static final float SHORT_FLING_FRICTION = 4f * ViewConfiguration.getScrollFriction();

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_motion);
        getActionBar().setDisplayHomeAsUpEnabled(true);
        final GridView<CoastAdapter> prints = findViewById(R.id.parchment_view);
        prints.setAdapter(new CoastAdapter(getResources(), R.layout.list_item_vertical_picture));
        AndroidXNestedFling.install(prints);
        final RadioGroup edges = findViewById(R.id.motion_edges);
        edges.setOnCheckedChangeListener(this);
        final CheckBox shorter = findViewById(R.id.motion_short);
        shorter.setOnCheckedChangeListener(this);
        findViewById(R.id.motion_end).setOnClickListener(this);
        findViewById(R.id.motion_top).setOnClickListener(this);
        onCheckedChanged(edges, edges.getCheckedRadioButtonId());
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        return UpIsBack.handles(this, item) || super.onOptionsItemSelected(item);
    }

    @Override
    public void onCheckedChanged(final CompoundButton box, final boolean shorter) {
        final GridView<?> prints = findViewById(R.id.parchment_view);
        prints.setFlingFriction(
                shorter ? SHORT_FLING_FRICTION : ViewConfiguration.getScrollFriction());
    }

    @Override
    public void onCheckedChanged(final RadioGroup group, final int mode) {
        final GridView<?> prints = findViewById(R.id.parchment_view);
        final boolean handoff = mode == R.id.motion_handoff;
        final boolean effect = mode == R.id.motion_effect;
        prints.setNestedScrollingEnabled(handoff);
        prints.setOverScrollMode(
                effect ? View.OVER_SCROLL_IF_CONTENT_SCROLLS : View.OVER_SCROLL_NEVER);
        findViewById(R.id.motion_note).setVisibility(handoff ? View.VISIBLE : View.GONE);
        final TextView hint = findViewById(R.id.motion_hint);
        if (handoff) hint.setText(R.string.motion_handoff_hint);
        else hint.setText(effect ? R.string.motion_effect_hint : R.string.motion_stop_hint);
    }

    @Override
    public void onClick(final View button) {
        final GridView<?> prints = findViewById(R.id.parchment_view);
        findViewById(R.id.motion_page).scrollTo(0, 0);
        prints.scrollToPosition(button.getId() == R.id.motion_top ? 0 : prints.getCount() - 1);
    }
}
