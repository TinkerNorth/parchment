// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.ActionBar;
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
import java.util.regex.Pattern;
import mobi.parchment.sample.BuildConfig;
import mobi.parchment.sample.R;

public final class GuideActivity extends Activity implements View.OnClickListener {
    private static final String EXTRA_GUIDE = "guide";
    private static final String EXTRA_REVISION = "revision";
    private static final String STATE_OFFLINE = "offline";
    private static final String REPOSITORY = "https://github.com/TinkerNorth/parchment/blob/";
    private static final int SHORT_REVISION_LENGTH = 8;
    private static final Pattern COMMIT_REVISION = Pattern.compile("[0-9a-f]{40}");
    private static final Pattern RELEASE_TAG_REVISION = Pattern.compile("[0-9]+\\.[0-9]+\\.[0-9]+");

    private Guide mGuide;
    private String mRevision;
    private boolean mOffline;

    static Intent intentFor(final Context context, final Guide guide) {
        final Intent intent = new Intent(context, GuideActivity.class);
        intent.putExtra(EXTRA_GUIDE, guide.name());
        return intent;
    }

    static Intent intentFor(final Context context, final Guide guide, final String revision) {
        final Intent intent = intentFor(context, guide);
        intent.putExtra(EXTRA_REVISION, revision);
        return intent;
    }

    static String resolveRevision(final Intent intent) {
        if (intent == null) {
            return "";
        }
        final String candidate = selectRevisionCandidate(intent);
        return sanitizeRevision(candidate);
    }

    static String formatRevisionLabel(final String revision) {
        if (revision == null) {
            return "";
        }
        final boolean isCommitSha = COMMIT_REVISION.matcher(revision).matches();
        if (isCommitSha) {
            return revision.substring(0, SHORT_REVISION_LENGTH);
        }
        return revision;
    }

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        final Intent intent = getIntent();
        final Guide guide = resolveGuide(intent);
        if (guide == null) {
            finish();
            return;
        }
        mGuide = guide;
        mRevision = resolveRevision(intent);
        setContentView(R.layout.activity_guide);
        setTitle(mGuide.mTitle);
        enableUpNavigation();
        bindGuideContent();
        bindCommandSection();
        bindDeviceCaption();
        bindRepositoryAction(state);
        if (TvMode.isTelevision(this)) {
            adaptForTelevision();
        }
    }

    private void adaptForTelevision() {
        final View scroll = findViewById(R.id.guide_scroll);
        if (scroll != null) {
            TvMode.applyOverscanPadding(scroll);
        }
        final TextView sourceView = findViewById(R.id.guide_source);
        sourceView.setTextIsSelectable(false);
        sourceView.setFocusable(false);
        final TextView commandView = findViewById(R.id.guide_command);
        commandView.setTextIsSelectable(false);
        commandView.setFocusable(false);
        if (!mRevision.isEmpty()) {
            final TextView deviceView = findViewById(R.id.guide_device);
            deviceView.setText(
                    getString(
                            R.string.tv_guide_device_note,
                            deviceView.getText(),
                            getString(R.string.tv_guide_browser_note)));
        }
    }

    @Override
    protected void onSaveInstanceState(final Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_OFFLINE, mOffline);
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        final boolean handledByUp = UpIsBack.handles(this, item);
        if (handledByUp) {
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onClick(final View button) {
        final boolean cannotOpenRepository = mGuide == null || mRevision.isEmpty();
        if (cannotOpenRepository) {
            return;
        }
        final String sourceUrl = buildSourceUrl();
        final Uri sourceUri = Uri.parse(sourceUrl);
        final Intent viewIntent = new Intent(Intent.ACTION_VIEW, sourceUri);
        try {
            startActivity(viewIntent);
        } catch (final ActivityNotFoundException unavailable) {
            showOfflineFallback(sourceUrl);
        }
    }

    private static Guide resolveGuide(final Intent intent) {
        if (intent == null) {
            return null;
        }
        final String guideName = intent.getStringExtra(EXTRA_GUIDE);
        return Guide.findByName(guideName);
    }

    private static String selectRevisionCandidate(final Intent intent) {
        final boolean hasRevisionOverride = intent.hasExtra(EXTRA_REVISION);
        if (hasRevisionOverride) {
            return intent.getStringExtra(EXTRA_REVISION);
        }
        return BuildConfig.SOURCE_REVISION;
    }

    private static String sanitizeRevision(final String candidate) {
        if (candidate == null) {
            return "";
        }
        final boolean isCommitSha = COMMIT_REVISION.matcher(candidate).matches();
        if (isCommitSha) {
            return candidate;
        }
        final boolean isReleaseTag = RELEASE_TAG_REVISION.matcher(candidate).matches();
        if (isReleaseTag) {
            return candidate;
        }
        return "";
    }

    private void enableUpNavigation() {
        final ActionBar actionBar = getActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
        }
    }

    private void bindGuideContent() {
        final TextView summaryView = findViewById(R.id.guide_summary);
        summaryView.setText(mGuide.mDetail);
        final TextView bodyView = findViewById(R.id.guide_body);
        bodyView.setText(mGuide.mBody);
        final TextView sourceView = findViewById(R.id.guide_source);
        sourceView.setText(mGuide.mSource);
    }

    private void bindCommandSection() {
        final TextView commandView = findViewById(R.id.guide_command);
        if (mGuide.mCommand == null) {
            hideCommandSection(commandView);
        } else {
            showCommandSection(commandView);
        }
    }

    private void hideCommandSection(final TextView commandView) {
        final View commandTitle = findViewById(R.id.guide_command_title);
        commandTitle.setVisibility(View.GONE);
        commandView.setVisibility(View.GONE);
    }

    private void showCommandSection(final TextView commandView) {
        commandView.setText(mGuide.mCommand);
    }

    private void bindDeviceCaption() {
        final TextView deviceView = findViewById(R.id.guide_device);
        if (mRevision.isEmpty()) {
            showLocalBuildCaption(deviceView);
        } else {
            showPinnedBuildCaption(deviceView);
        }
    }

    private void showLocalBuildCaption(final TextView deviceView) {
        final String caption = getString(R.string.guide_local, Build.VERSION.SDK_INT);
        deviceView.setText(caption);
    }

    private void showPinnedBuildCaption(final TextView deviceView) {
        final String label = formatRevisionLabel(mRevision);
        final String caption = getString(R.string.guide_device, label, Build.VERSION.SDK_INT);
        deviceView.setText(caption);
    }

    private void bindRepositoryAction(final Bundle state) {
        if (mRevision.isEmpty()) {
            hideRepositoryAction();
        } else {
            enableRepositoryAction(state);
        }
    }

    private void hideRepositoryAction() {
        final View openButton = findViewById(R.id.guide_open);
        openButton.setVisibility(View.GONE);
    }

    private void enableRepositoryAction(final Bundle state) {
        final View openButton = findViewById(R.id.guide_open);
        openButton.setOnClickListener(this);
        final boolean hasSavedState = state != null;
        final boolean wasOffline = hasSavedState && state.getBoolean(STATE_OFFLINE, false);
        if (wasOffline) {
            final String sourceUrl = buildSourceUrl();
            showOfflineFallback(sourceUrl);
        }
    }

    private String buildSourceUrl() {
        return REPOSITORY + mRevision + "/" + mGuide.mSource;
    }

    private void showOfflineFallback(final String sourceUrl) {
        mOffline = true;
        final TextView sourceView = findViewById(R.id.guide_source);
        sourceView.setText(sourceUrl);
        final TextView openView = findViewById(R.id.guide_open);
        openView.setText(R.string.guide_offline);
        openView.setEnabled(false);
    }
}
