// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import mobi.parchment.sample.R;

/**
 * Compact translucent 10-foot bottom legend bar shown in Android TV mode with contextual remote /
 * gamepad hints and a focusable Sound On/Off toggle chip.
 */
public final class TvControllerHintBar extends LinearLayout {
    private static final float HINT_TEXT_SP = 14f;
    private static final int VERTICAL_PAD_DP = 4;
    private static final int CHIP_PAD_H_DP = 12;
    private static final int CHIP_PAD_V_DP = 4;
    private static final int CHIP_MIN_HEIGHT_DP = 36;
    private static final int ELEVATION_DP = 4;

    private final TextView mHintText;
    private final Button mSoundToggle;
    @Nullable private TvAudioFeedback mAudioFeedback;

    public TvControllerHintBar(@NonNull final Context context) {
        this(context, null);
    }

    public TvControllerHintBar(@NonNull final Context context, @Nullable final AttributeSet attrs) {
        super(context, attrs);
        setId(R.id.tv_hint_bar);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setBackground(context.getDrawable(R.drawable.tv_hint_bar_background));
        setElevation(TvMode.dpPx(context, ELEVATION_DP));
        final int padH = Math.max(TvMode.dpPx(context, 16), TvMode.overscanHorizontalPx(context));
        final int padV = TvMode.dpPx(context, VERTICAL_PAD_DP);
        setPadding(padH, padV, padH, padV);

        mHintText = new TextView(context);
        mHintText.setId(R.id.tv_hint_text);
        mHintText.setTextColor(resolveColor(context, R.color.suite_muted));
        mHintText.setTextSize(TypedValue.COMPLEX_UNIT_SP, HINT_TEXT_SP);
        mHintText.setTypeface(Typeface.MONOSPACE);
        mHintText.setMaxLines(1);
        mHintText.setEllipsize(TextUtils.TruncateAt.END);
        final LayoutParams hintParams = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        hintParams.setMarginEnd(TvMode.dpPx(context, 12));
        addView(mHintText, hintParams);

        mSoundToggle = new Button(context);
        mSoundToggle.setId(R.id.tv_sound_toggle);
        mSoundToggle.setAllCaps(false);
        mSoundToggle.setFocusable(true);
        mSoundToggle.setBackground(context.getDrawable(R.drawable.suite_card));
        mSoundToggle.setTextColor(resolveColor(context, R.color.suite_accent));
        mSoundToggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, HINT_TEXT_SP);
        mSoundToggle.setMinHeight(TvMode.dpPx(context, CHIP_MIN_HEIGHT_DP));
        mSoundToggle.setMinimumHeight(TvMode.dpPx(context, CHIP_MIN_HEIGHT_DP));
        final int chipH = TvMode.dpPx(context, CHIP_PAD_H_DP);
        final int chipV = TvMode.dpPx(context, CHIP_PAD_V_DP);
        mSoundToggle.setPadding(chipH, chipV, chipH, chipV);
        mSoundToggle.setContentDescription(context.getString(R.string.tv_sound_toggle_action));
        mSoundToggle.setOnClickListener(new SoundToggleClick(this));
        addView(
                mSoundToggle,
                new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        refreshSoundChip();
    }

    /** Attaches a {@link TvControllerHintBar} to {@code host} when running in TV mode. */
    @Nullable
    public static TvControllerHintBar attachIfTv(
            @NonNull final LinearLayout host,
            @StringRes final int hintRes,
            @Nullable final TvAudioFeedback audio) {
        if (!TvMode.isTelevision(host.getContext())) {
            return null;
        }
        final TvControllerHintBar bar = new TvControllerHintBar(host.getContext());
        bar.setHintText(hintRes);
        bar.bindAudioFeedback(audio);
        host.addView(
                bar,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return bar;
    }

    public void setHintText(@StringRes final int hintRes) {
        mHintText.setText(hintRes);
    }

    public void setHintText(@NonNull final CharSequence hint) {
        mHintText.setText(hint);
    }

    public void bindAudioFeedback(@Nullable final TvAudioFeedback audio) {
        mAudioFeedback = audio;
        refreshSoundChip();
    }

    public void refreshSoundChip() {
        if (mAudioFeedback == null) {
            mSoundToggle.setVisibility(View.GONE);
            return;
        }
        mSoundToggle.setVisibility(View.VISIBLE);
        final boolean on = mAudioFeedback.isUserEnabled();
        mSoundToggle.setText(on ? R.string.tv_sound_on : R.string.tv_sound_off);
        mSoundToggle.setTextColor(
                resolveColor(getContext(), on ? R.color.suite_gold : R.color.suite_muted));
    }

    private void onSoundToggleClicked() {
        if (mAudioFeedback == null) {
            return;
        }
        final boolean nowOn = mAudioFeedback.toggleUserEnabled();
        refreshSoundChip();
        if (nowOn) {
            mAudioFeedback.playSelectChime();
        }
    }

    private static int resolveColor(final Context context, final int colorRes) {
        final TypedValue value = new TypedValue();
        context.getResources().getValue(colorRes, value, true);
        return value.data;
    }

    private static final class SoundToggleClick implements View.OnClickListener {
        private final TvControllerHintBar mBar;

        private SoundToggleClick(final TvControllerHintBar bar) {
            mBar = bar;
        }

        @Override
        public void onClick(final View view) {
            mBar.onSoundToggleClicked();
        }
    }
}
