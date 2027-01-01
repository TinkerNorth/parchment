// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.os.Bundle;
import android.view.KeyEvent;
import androidx.annotation.NonNull;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.host.BaseSampleActivity;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.editorial.EditorialIssueController;
import mobi.parchment.ui.feature.editorial.EditorialMillionAdapter;
import mobi.parchment.widget.adapterview.CollapsingChromeTracker;
import mobi.parchment.widget.adapterview.SectionAdapter;

public final class EditorialIssueActivity extends BaseSampleActivity {
    public static final int JUMP_750K_POSITION = EditorialIssueController.JUMP_750K_POSITION;

    private EditorialIssueController mController;

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_editorial_issue);
        setTitle(R.string.editorial_issue_title);
        final boolean tvMode = isTv();
        mController = new EditorialIssueController(this, poolWarmer(), tvMode, tvAudio(), state);
        if (tvMode) {
            setTvHint(R.string.tv_hint_editorial);
        }
    }

    @Override
    protected boolean onSampleKeyDown(final int keyCode, final KeyEvent event) {
        return mController != null && mController.handleKeyDown(keyCode, event);
    }

    @Override
    protected void onSaveInstanceState(@NonNull final Bundle outState) {
        super.onSaveInstanceState(outState);
        if (mController != null) {
            mController.saveState(outState);
        }
    }

    @Override
    protected void onDestroy() {
        if (mController != null) {
            mController.close();
        }
        super.onDestroy();
    }

    SectionAdapter issueAdapter() {
        return mController.issueAdapter();
    }

    EditorialMillionAdapter millionAdapter() {
        return mController.millionAdapter();
    }

    CollapsingChromeTracker chromeTracker() {
        return mController.chromeTracker();
    }

    boolean isMillionMode() {
        return mController.isMillionMode();
    }

    boolean hasPreface() {
        return mController.hasPreface();
    }

    AdpfWorkloadHintSink adpfSink() {
        return mController == null ? null : mController.adpfSink();
    }
}
