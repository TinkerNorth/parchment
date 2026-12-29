// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.demo;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.PlaygroundXml;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.ScrollCompletion;

public final class DemoDialogsController {
    private static final String STATE_IS_XML_SHOWN = "isXmlShown";
    private static final String STATE_IS_SCROLL_TO_SHOWN = "isScrollToShown";
    private static final String STATE_SCROLL_TO_POSITION = "scrollToPosition";

    private final Activity mActivity;
    private final CoastalCarousel mCoastalCarousel;
    private final boolean mShelves;
    private final Dialog mXmlDialog;
    private final Dialog mScrollToDialog;
    private final EditText mScrollToPositionView;

    public DemoDialogsController(
            final Activity activity,
            final AbstractAdapterView<BaseAdapter, ?> view,
            final PlaygroundOptions options,
            final Preset preset,
            final CoastalCarousel carousel,
            final boolean shelves,
            final Bundle savedInstanceState) {
        mActivity = activity;
        mCoastalCarousel = carousel;
        mShelves = shelves;
        mXmlDialog = createXmlDialog(options, preset);
        mActivity.findViewById(R.id.demo_show_xml).setOnClickListener(new ShowDialog(mXmlDialog));
        if (wasShown(savedInstanceState, STATE_IS_XML_SHOWN)) {
            mXmlDialog.show();
        }
        final ViewGroup contentRoot = mActivity.findViewById(android.R.id.content);
        final View scrollToContent =
                mActivity
                        .getLayoutInflater()
                        .inflate(R.layout.dialog_scroll_to, contentRoot, false);
        mScrollToPositionView = scrollToContent.findViewById(R.id.demo_scroll_to_position);
        final int lastPosition = view.getCount() - 1;
        mScrollToDialog = createScrollToDialog(view, scrollToContent, mScrollToPositionView);
        final String offeredPosition = savedScrollToPosition(savedInstanceState, lastPosition);
        mScrollToPositionView.setText(offeredPosition);
        if (wasShown(savedInstanceState, STATE_IS_SCROLL_TO_SHOWN)) {
            mScrollToDialog.show();
        }
    }

    public boolean isShowing() {
        return mXmlDialog.isShowing() || mScrollToDialog.isShowing();
    }

    public Dialog scrollToDialog() {
        return mScrollToDialog;
    }

    public void close() {
        mXmlDialog.dismiss();
        mScrollToDialog.dismiss();
    }

    public void save(final Bundle outState) {
        outState.putBoolean(STATE_IS_XML_SHOWN, mXmlDialog.isShowing());
        outState.putBoolean(STATE_IS_SCROLL_TO_SHOWN, mScrollToDialog.isShowing());
        outState.putString(STATE_SCROLL_TO_POSITION, offeredScrollToPosition());
    }

    private Dialog createXmlDialog(final PlaygroundOptions options, final Preset preset) {
        final String layout = PlaygroundXml.of(options, mActivity.getResources(), preset);
        String xml =
                preset == Preset.featuredPrints
                        ? layout
                                + "\n"
                                + "<!-- DemoActivity installs FeaturedPrints with"
                                + " grid.setSpanSizeLookup(featured). -->"
                        : layout;
        if (preset == Preset.chapterMosaics) {
            xml +=
                    "\n"
                        + "<!-- grid.setPatternChapterStarts(firstWinterPrint) restarts the mosaic"
                        + " at Winter. -->";
        }
        final CharSequence title = mActivity.getTitle();
        final ViewGroup contentRoot = mActivity.findViewById(android.R.id.content);
        final View content =
                mActivity.getLayoutInflater().inflate(R.layout.dialog_xml, contentRoot, false);
        final TextView xmlView = content.findViewById(R.id.demo_xml);
        if (mCoastalCarousel == null) xmlView.setText(xml);
        else mCoastalCarousel.bindXml(xmlView);
        return new AlertDialog.Builder(mActivity)
                .setTitle(R.string.demo_layout_xml)
                .setView(content)
                .setPositiveButton(R.string.demo_copy, new CopyXml(mActivity, title, xmlView))
                .setNegativeButton(R.string.demo_close, null)
                .create();
    }

    private Dialog createScrollToDialog(
            final AbstractAdapterView<BaseAdapter, ?> view,
            final View content,
            final EditText positionView) {
        final AlertDialog dialog =
                new AlertDialog.Builder(mActivity)
                        .setTitle(!mShelves ? R.string.demo_scroll_to : R.string.coastal_go_to)
                        .setView(content)
                        .setPositiveButton(R.string.demo_scroll, null)
                        .setNeutralButton(R.string.demo_reveal, null)
                        .setNegativeButton(R.string.demo_close, null)
                        .create();
        dialog.setOnShowListener(
                new GoToPlate(
                        dialog,
                        view,
                        positionView,
                        mActivity.findViewById(R.id.demo_scroll_result)));
        return dialog;
    }

    private String offeredScrollToPosition() {
        final CharSequence positionText = mScrollToPositionView.getText();
        return positionText.toString();
    }

    private static String savedScrollToPosition(
            final Bundle savedInstanceState, final int lastPosition) {
        final String lastPositionText = Integer.toString(lastPosition);
        if (savedInstanceState == null) {
            return lastPositionText;
        }
        return savedInstanceState.getString(STATE_SCROLL_TO_POSITION, lastPositionText);
    }

    private static boolean wasShown(final Bundle savedInstanceState, final String key) {
        if (savedInstanceState == null) {
            return false;
        }
        return savedInstanceState.getBoolean(key);
    }

    private static final class ShowDialog implements View.OnClickListener {
        private final Dialog mDialog;

        private ShowDialog(final Dialog dialog) {
            mDialog = dialog;
        }

        @Override
        public void onClick(final View view) {
            mDialog.show();
        }
    }

    private static final class GoToPlate
            implements DialogInterface.OnShowListener, View.OnClickListener {
        private final AlertDialog mDialog;
        private final AbstractAdapterView<BaseAdapter, ?> mView;
        private final EditText mInput;
        private final TextView mResult;

        private GoToPlate(
                final AlertDialog dialog,
                final AbstractAdapterView<BaseAdapter, ?> view,
                final EditText input,
                final TextView result) {
            mResult = result;
            mDialog = dialog;
            mView = view;
            mInput = input;
        }

        @Override
        public void onShow(final DialogInterface shown) {
            final TextView range = mDialog.findViewById(R.id.demo_position_range);
            range.setText(
                    mInput.getResources()
                            .getString(R.string.demo_position_range, mView.getCount() - 1));
            mDialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(this);
            mDialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener(this);
        }

        @Override
        public void onClick(final View button) {
            final int position = parsedPosition();
            final int lastPosition = mView.getCount() - 1;
            if (position < 0 || position > lastPosition) {
                mInput.setError(
                        mInput.getResources()
                                .getString(R.string.demo_position_range, lastPosition));
                return;
            }
            if (button == mDialog.getButton(DialogInterface.BUTTON_NEUTRAL)) {
                mView.scrollToPosition(position);
            } else {
                final PrintReceipt receipt = new PrintReceipt(mResult, position);
                if (mView.smoothScrollToPosition(position, receipt)) receipt.started();
            }
            mDialog.dismiss();
        }

        private int parsedPosition() {
            try {
                return Integer.parseInt(mInput.getText().toString().trim());
            } catch (final NumberFormatException invalid) {
                return -1;
            }
        }
    }

    private static final class PrintReceipt implements ScrollCompletion {
        private final TextView mResult;
        private final int mPosition;

        PrintReceipt(final TextView result, final int position) {
            mResult = result;
            mPosition = position;
        }

        void started() {
            mResult.setTag(this);
            mResult.setVisibility(View.VISIBLE);
            show(R.string.demo_seek_moving);
        }

        @Override
        public void onFinished(final Outcome outcome) {
            if (mResult.getTag() != this) return;
            mResult.setTag(null);
            switch (outcome) {
                case COMPLETED:
                    show(R.string.demo_seek_completed);
                    break;
                case INTERRUPTED:
                    show(R.string.demo_seek_interrupted);
                    break;
                case REPLACED:
                    show(R.string.demo_seek_replaced);
                    break;
                case TARGET_REMOVED:
                    show(R.string.demo_seek_removed);
                    break;
            }
        }

        private void show(final int message) {
            mResult.setText(mResult.getResources().getString(message, mPosition));
        }
    }

    private static final class CopyXml implements DialogInterface.OnClickListener {

        private final Context mContext;
        private final CharSequence mLabel;
        private final TextView mXml;

        private CopyXml(final Context context, final CharSequence label, final TextView xml) {
            mContext = context;
            mLabel = label;
            mXml = xml;
        }

        @Override
        public void onClick(final DialogInterface dialog, final int which) {
            final ClipboardManager clipboard =
                    (ClipboardManager) mContext.getSystemService(Context.CLIPBOARD_SERVICE);
            final ClipData clip = ClipData.newPlainText(mLabel, mXml.getText());
            clipboard.setPrimaryClip(clip);
            if (!systemConfirmsCopy()) {
                confirm();
            }
        }

        private static boolean systemConfirmsCopy() {
            return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU;
        }

        private void confirm() {
            Toast.makeText(mContext, R.string.demo_copied, Toast.LENGTH_SHORT).show();
        }
    }
}
