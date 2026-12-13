// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;
import mobi.parchment.sample.BuildConfig;
import mobi.parchment.sample.R;

public final class GuideActivity extends Activity implements View.OnClickListener {
    private static final String GUIDE = "guide";
    private static final String REPOSITORY = "https://github.com/TinkerNorth/parchment/blob/";
    private Guide mGuide;

    static Intent intentFor(final Context context, final Guide guide) {
        return new Intent(context, GuideActivity.class).putExtra(GUIDE, guide.name());
    }

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_guide);
        mGuide = Guide.valueOf(getIntent().getStringExtra(GUIDE));
        setTitle(mGuide.mTitle);
        getActionBar().setDisplayHomeAsUpEnabled(true);
        this.<TextView>findViewById(R.id.guide_summary).setText(mGuide.mDetail);
        this.<TextView>findViewById(R.id.guide_body).setText(mGuide.mBody);
        this.<TextView>findViewById(R.id.guide_source).setText(mGuide.mSource);
        final TextView command = findViewById(R.id.guide_command);
        if (mGuide.mCommand == null) {
            findViewById(R.id.guide_command_title).setVisibility(View.GONE);
            command.setVisibility(View.GONE);
        } else command.setText(mGuide.mCommand);
        final String revision = BuildConfig.SOURCE_REVISION;
        final View open = findViewById(R.id.guide_open);
        if (revision.isEmpty()) open.setVisibility(View.GONE);
        else open.setOnClickListener(this);
        this.<TextView>findViewById(R.id.guide_device)
                .setText(
                        revision.isEmpty()
                                ? getString(R.string.guide_local, Build.VERSION.SDK_INT)
                                : getString(
                                        R.string.guide_device,
                                        revision.substring(0, 8),
                                        Build.VERSION.SDK_INT));
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        return UpIsBack.handles(this, item) || super.onOptionsItemSelected(item);
    }

    @Override
    public void onClick(final View button) {
        final Uri source =
                Uri.parse(REPOSITORY + BuildConfig.SOURCE_REVISION + "/" + mGuide.mSource);
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, source));
        } catch (final ActivityNotFoundException unavailable) {
            this.<TextView>findViewById(R.id.guide_source).setText(source.toString());
            this.<TextView>findViewById(R.id.guide_open).setText(R.string.guide_offline);
            button.setEnabled(false);
        }
    }
}
