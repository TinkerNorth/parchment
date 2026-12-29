// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.sample.R;

public final class PlaygroundActivity extends Activity {

    private static final String PAGE = "page";
    private static final String EXPANDED = "expanded";
    private PlaygroundForm mForm;

    static Intent intentFor(final Context context) {
        return new Intent(context, PlaygroundActivity.class);
    }

    static Intent intentFor(final Context context, final SetupPage page) {
        return intentFor(context).putExtra(PAGE, page.name());
    }

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_playground);
        final Intent intent = getIntent();
        final SetupPage page = parsePage(intent == null ? null : intent.getStringExtra(PAGE));
        if (getActionBar() != null) {
            getActionBar().setDisplayHomeAsUpEnabled(true);
        }
        mForm = new PlaygroundForm(this);
        if (page == null) showDesigner();
        else showPage(page, savedInstanceState);
        if (savedInstanceState == null)
            mForm.show(page == null ? new PlaygroundOptions.Builder().build() : page.mOptions);
        findViewById(R.id.playground_show).setOnClickListener(new ShowDemo(mForm));
        findViewById(R.id.custom_parallax).setOnClickListener(new PairWithBackground(mForm));
        TvMode.applyOverscanToActivityRoot(this);
    }

    private static SetupPage parsePage(final String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return SetupPage.valueOf(raw);
        } catch (final IllegalArgumentException ignored) {
            return null;
        }
    }

    private void showDesigner() {
        setTitle(R.string.playground_title);
        findViewById(R.id.custom_hero).setClipToOutline(true);
        this.<CoastImage>findViewById(R.id.custom_hero_print).showCentered(R.drawable.atlas_stacks);
    }

    private void showPage(final SetupPage page, final Bundle state) {
        setTitle(page.mTitle);
        findViewById(R.id.custom_hero).setVisibility(View.GONE);
        page.bringForward(findViewById(R.id.setup_form), findViewById(R.id.setup_other));
        if (state != null && state.getBoolean(EXPANDED)) return;
        final View expand = findViewById(R.id.setup_expand);
        final View other = findViewById(R.id.setup_other);
        other.setVisibility(View.GONE);
        expand.setVisibility(View.VISIBLE);
        expand.setOnClickListener(new Expand(other));
    }

    @Override
    protected void onSaveInstanceState(final Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean(EXPANDED, findViewById(R.id.setup_other).getVisibility() == View.VISIBLE);
    }

    private static final class Expand implements View.OnClickListener {
        private final View mOther;

        Expand(final View other) {
            mOther = other;
        }

        @Override
        public void onClick(final View button) {
            mOther.setVisibility(View.VISIBLE);
            button.setVisibility(View.GONE);
        }
    }

    @Override
    protected void onRestoreInstanceState(final Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        mForm.refresh();
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        if (UpIsBack.handles(this, item)) {
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private static final class PairWithBackground implements View.OnClickListener {

        private final PlaygroundForm mForm;

        private PairWithBackground(final PlaygroundForm form) {
            mForm = form;
        }

        @Override
        public void onClick(final View view) {
            final Context context = view.getContext();
            context.startActivity(AtlasSetupActivity.intentFor(context, mForm.read()));
        }
    }

    private static final class ShowDemo implements View.OnClickListener {

        private final PlaygroundForm mForm;

        private ShowDemo(final PlaygroundForm form) {
            mForm = form;
        }

        @Override
        public void onClick(final View view) {
            final Context context = view.getContext();
            final PlaygroundOptions options = mForm.read();
            context.startActivity(DemoActivity.intentFor(context, options));
        }
    }
}
