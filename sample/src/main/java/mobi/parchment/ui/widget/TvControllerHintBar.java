// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.Nullable;
import mobi.parchment.host.SampleColors;
import mobi.parchment.sample.R;

/** Remote control legend with a focusable sound preference button. */
public final class TvControllerHintBar extends LinearLayout {
    public interface OnSoundToggleListener {
        void onSoundToggle();
    }

    private TextView mHint;
    private Button mSoundToggle;

    public TvControllerHintBar(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        mHint = findViewById(R.id.tv_hint_text);
        mSoundToggle = findViewById(R.id.tv_sound_toggle);
    }

    public void setHintText(@Nullable final CharSequence hint) {
        setVisibility(hint == null ? GONE : VISIBLE);
        mHint.setText(hint);
    }

    public void setOnSoundToggleListener(@Nullable final OnSoundToggleListener listener) {
        mSoundToggle.setOnClickListener(listener == null ? null : new ToggleClick(listener));
    }

    public void renderSound(final boolean enabled) {
        final int title = enabled ? R.string.tv_sound_on : R.string.tv_sound_off;
        final int ink = enabled ? R.color.suite_gold : R.color.suite_muted;
        mSoundToggle.setText(title);
        mSoundToggle.setTextColor(SampleColors.resolve(getResources(), ink));
    }

    private static final class ToggleClick implements View.OnClickListener {
        private final OnSoundToggleListener mListener;

        private ToggleClick(final OnSoundToggleListener listener) {
            mListener = listener;
        }

        @Override
        public void onClick(final View view) {
            mListener.onSoundToggle();
        }
    }
}
