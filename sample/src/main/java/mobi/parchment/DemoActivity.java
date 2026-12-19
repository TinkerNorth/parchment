// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewStub;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import mobi.parchment.playground.OrientationOption;
import mobi.parchment.playground.PatternOption;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.PlaygroundTheme;
import mobi.parchment.playground.PlaygroundXml;
import mobi.parchment.playground.Preset;
import mobi.parchment.playground.ViewKind;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.ScrollCompletion;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class DemoActivity extends Activity {

    private static final String EXTRA_PRESET = "preset";
    private static final String EXTRA_OPTIONS = "options";
    private static final String STATE_IS_XML_SHOWN = "isXmlShown";
    private static final String STATE_IS_SCROLL_TO_SHOWN = "isScrollToShown";
    private static final String STATE_SCROLL_TO_POSITION = "scrollToPosition";

    private static final String STATE_EXTRA_AUTUMN_PRINT = "extraAutumnPrint";
    private static final String STATE_READING_LINE = "quarterLine";
    private SnapLine mSnapLine;
    private static final String STATE_SHELVES = "coastalShelves";
    private static final String STATE_FIELD_NOTES = "fieldNotes";
    private FieldNotes mFieldNotes;
    private static final String STATE_MULTI_BROWSE = "carouselMultiBrowse";
    private static final String STATE_CAROUSEL_AGSL_MASK = "carouselAgslMask";
    private static final String STATE_VIEWED_PRINTS = "viewedCoastalPrints";
    private ViewedPrints mViewedPrints;
    private UpcomingPrints mUpcomingPrints;
    private CoastalCarousel mCoastalCarousel;
    private static final String STATE_CONTACT_SHEET = "galleryContactSheet";
    private GallerySections mGallerySections;
    private ChapterPrints mChapterPrints;
    private CoastalShelves mCoastalShelves;
    private Dialog mXmlDialog;
    private Dialog mScrollToDialog;
    private EditText mScrollToPositionView;

    public static Intent intentFor(final Context context, final PlaygroundOptions options) {
        final Intent intent = new Intent(context, DemoActivity.class);
        intent.putExtra(EXTRA_OPTIONS, options.toBundle());
        return intent;
    }

    public static Intent intentFor(final Context context, final Preset preset) {
        return new Intent(context, DemoActivity.class).putExtra(EXTRA_PRESET, preset.name());
    }

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_demo);
        final String name = getIntent().getStringExtra(EXTRA_PRESET);
        final Preset preset = name == null ? null : Preset.valueOf(name);
        final PlaygroundOptions options =
                preset == null
                        ? PlaygroundOptions.fromBundle(getIntent().getBundleExtra(EXTRA_OPTIONS))
                        : preset.getOptions();
        final ViewKind viewKind = options.getViewKind();
        setTitle(preset == null ? R.string.demo_custom : preset.getTitleResourceId());
        getActionBar().setDisplayHomeAsUpEnabled(true);
        final TextView description = findViewById(R.id.demo_description);
        if (preset == null) {
            final int direction =
                    options.getOrientation() == OrientationOption.vertical
                            ? R.string.demo_swipe_up
                            : R.string.demo_swipe_sideways;
            description.setText(getString(direction, getString(viewKind.getTitleResourceId())));
        } else {
            description.setText(preset.getDescriptionResourceId());
        }

        final AbstractAdapterView<BaseAdapter, ?> view = inflate(options, preset);
        if (preset == Preset.snapping) {
            mSnapLine =
                    new SnapLine(
                            findViewById(R.id.parchment_view),
                            findViewById(R.id.demo_edit_chapter),
                            wasShown(savedInstanceState, STATE_READING_LINE));
        }
        final BaseAdapter adapter = createAdapter(options, preset, savedInstanceState);
        final boolean showMotion = preset == null || preset == Preset.scrollListener;
        final boolean showItems = preset == Preset.viewPager;
        final DemoStatus status =
                new DemoStatus(
                        findViewById(R.id.demo_status),
                        findViewById(R.id.demo_motion),
                        showMotion,
                        showItems,
                        adapter.getCount());
        if (preset == Preset.scrollListener) {
            view.addOnScrollListener(status);
            new VisiblePrintRange(
                    view,
                    findViewById(R.id.demo_visible_range),
                    findViewById(R.id.demo_edit_chapter));
        } else if (showMotion || showItems) view.setOnScrollListener(status);
        if (mCoastalShelves == null) {
            view.setOnItemSelectedListener(status);
            view.setOnItemClickListener(status);
        } else {
            final TextView summary = findViewById(R.id.demo_status);
            summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            summary.setText(
                    getResources()
                            .getQuantityString(
                                    R.plurals.coastal_shelf_count,
                                    adapter.getCount(),
                                    adapter.getCount()));
        }
        view.setAdapter(adapter);
        if (preset == Preset.justifiedPrints) {
            mUpcomingPrints =
                    new UpcomingPrints(
                            view, (CoastAdapter) adapter, findViewById(R.id.demo_visible_range));
        }
        if (preset == Preset.pixelControls) {
            final ViewStub stub = findViewById(R.id.demo_pixel_controls);
            new PixelScrollControls(view, stub.inflate(), findViewById(R.id.demo_motion));
        }
        if (mChapterPrints != null) {
            mChapterPrints.bindEditor(findViewById(R.id.demo_edit_chapter), status);
            final ViewStub stub = findViewById(R.id.demo_chapter_scrubber);
            mChapterPrints.bindScrubber(stub.inflate().findViewById(R.id.chapter_seek));
        }

        if (preset == Preset.masonryPrints) {
            mViewedPrints =
                    new ViewedPrints(
                            view,
                            findViewById(R.id.demo_motion),
                            savedInstanceState == null
                                    ? null
                                    : savedInstanceState.getLongArray(STATE_VIEWED_PRINTS));
        }

        mXmlDialog = createXmlDialog(options, preset);
        findViewById(R.id.demo_show_xml).setOnClickListener(new ShowDialog(mXmlDialog));
        if (wasShown(savedInstanceState, STATE_IS_XML_SHOWN)) {
            mXmlDialog.show();
        }

        final ViewGroup contentRoot = findViewById(android.R.id.content);
        final View scrollToContent =
                getLayoutInflater().inflate(R.layout.dialog_scroll_to, contentRoot, false);
        mScrollToPositionView = scrollToContent.findViewById(R.id.demo_scroll_to_position);
        final int lastPosition = adapter.getCount() - 1;
        mScrollToDialog = createScrollToDialog(view, scrollToContent, mScrollToPositionView);
        final String offeredPosition = savedScrollToPosition(savedInstanceState, lastPosition);
        mScrollToPositionView.setText(offeredPosition);
        if (wasShown(savedInstanceState, STATE_IS_SCROLL_TO_SHOWN)) {
            mScrollToDialog.show();
        }
    }

    private static final class SnapLine implements View.OnClickListener {
        private static final SnapAlignment QUARTER = new SnapAlignment(.25, .5);
        private final ListView<?> mGallery;
        private final Button mSwitch;
        private boolean mQuarter;

        SnapLine(final ListView<?> gallery, final Button control, final boolean quarter) {
            mGallery = gallery;
            mSwitch = control;
            mSwitch.setOnClickListener(this);
            mSwitch.setVisibility(View.VISIBLE);
            show(quarter);
        }

        @Override
        public void onClick(final View button) {
            show(!mQuarter);
        }

        private void show(final boolean quarter) {
            mQuarter = quarter;
            mGallery.setSnapAlignment(quarter ? QUARTER : null);
            mSwitch.setText(quarter ? R.string.snap_use_center : R.string.snap_use_quarter);
        }
    }

    @Override
    public boolean onCreateOptionsMenu(final Menu menu) {
        getMenuInflater().inflate(R.menu.demo, menu);
        menu.findItem(R.id.demo_winter_opening).setVisible(mChapterPrints != null);
        if (mCoastalShelves != null)
            menu.findItem(R.id.demo_scroll_to).setTitle(R.string.coastal_go_to);
        return true;
    }

    @Override
    protected void onSaveInstanceState(final Bundle outState) {
        super.onSaveInstanceState(outState);
        if (mFieldNotes != null) outState.putBundle(STATE_FIELD_NOTES, mFieldNotes.saveState());
        if (mGallerySections != null)
            outState.putBoolean(STATE_CONTACT_SHEET, mGallerySections.usesContactSheet());
        if (mSnapLine != null) outState.putBoolean(STATE_READING_LINE, mSnapLine.mQuarter);
        if (mCoastalCarousel != null) {
            outState.putBoolean(STATE_MULTI_BROWSE, mCoastalCarousel.multiBrowse());
            outState.putBoolean(STATE_CAROUSEL_AGSL_MASK, mCoastalCarousel.agslMaskEnabled());
        }
        if (mViewedPrints != null) outState.putLongArray(STATE_VIEWED_PRINTS, mViewedPrints.save());
        if (mCoastalShelves != null) outState.putBundle(STATE_SHELVES, mCoastalShelves.saveState());
        if (mChapterPrints != null) {
            outState.putBoolean(STATE_EXTRA_AUTUMN_PRINT, mChapterPrints.hasExtraPrint());
        }
        outState.putBoolean(STATE_IS_XML_SHOWN, mXmlDialog.isShowing());
        outState.putBoolean(STATE_IS_SCROLL_TO_SHOWN, mScrollToDialog.isShowing());
        outState.putString(STATE_SCROLL_TO_POSITION, offeredScrollToPosition());
    }

    @Override
    protected void onDestroy() {
        if (mCoastalShelves != null) mCoastalShelves.close();
        if (mViewedPrints != null) mViewedPrints.close();
        if (mUpcomingPrints != null) mUpcomingPrints.close();
        mXmlDialog.dismiss();
        mScrollToDialog.dismiss();
        super.onDestroy();
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        if (UpIsBack.handles(this, item)) {
            return true;
        }
        if (item.getItemId() == R.id.demo_winter_opening && mChapterPrints != null) {
            mChapterPrints.returnToWinterOpening();
            return true;
        }
        final boolean isScrollTo = item.getItemId() == R.id.demo_scroll_to;
        if (isScrollTo) {
            mScrollToDialog.show();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private AbstractAdapterView<BaseAdapter, ?> inflate(
            final PlaygroundOptions options, final Preset preset) {
        final ViewGroup container = findViewById(R.id.demo_container);
        final Context themedContext = PlaygroundTheme.contextFor(this, options);
        if (preset == Preset.circularScroll)
            themedContext.getTheme().applyStyle(R.style.Playground_AlignedLoop, true);
        final LayoutInflater inflater = LayoutInflater.from(themedContext);
        final ViewKind viewKind = options.getViewKind();
        final int layout =
                preset == null ? viewKind.getLayoutResourceId() : preset.getLayoutResourceId();
        inflater.inflate(layout, container, true);
        if (viewKind == ViewKind.gridPatternView && preset != Preset.gallerySections) {
            addPattern(container, options.getPattern());
        }
        return container.findViewById(R.id.parchment_view);
    }

    private static void addPattern(final ViewGroup container, final PatternOption pattern) {
        final GridPatternView<BaseAdapter> gridPatternView =
                container.findViewById(R.id.parchment_view);
        pattern.addTo(gridPatternView);
    }

    private BaseAdapter createAdapter(
            final PlaygroundOptions options, final Preset preset, final Bundle state) {
        if (preset == Preset.editableFieldNotes) {
            mFieldNotes =
                    FieldNotes.forCoast(
                            getResources(),
                            state == null ? null : state.getBundle(STATE_FIELD_NOTES));
            return mFieldNotes;
        }
        if (preset == Preset.coastalCarousel) {
            final ViewStub stub = findViewById(R.id.demo_carousel_controls);
            final LinearLayout controls = (LinearLayout) stub.inflate();
            final boolean agslEnabled =
                    state == null || state.getBoolean(STATE_CAROUSEL_AGSL_MASK, true);
            mCoastalCarousel =
                    new CoastalCarousel(
                            findViewById(R.id.parchment_view),
                            findViewById(R.id.demo_edit_chapter),
                            findViewById(R.id.demo_status),
                            controls,
                            controls.findViewById(R.id.carousel_agsl_mask),
                            controls.findViewById(R.id.carousel_mask_status),
                            state != null && state.getBoolean(STATE_MULTI_BROWSE),
                            agslEnabled);
            return mCoastalCarousel;
        }
        if (preset == Preset.coastalShelves) {
            mCoastalShelves =
                    new CoastalShelves(
                            getResources(),
                            findViewById(R.id.demo_status),
                            state == null ? null : state.getBundle(STATE_SHELVES));
            return mCoastalShelves;
        }
        if (preset != null && preset.usesPhotoRatios()) {
            return new CoastAdapter(getResources(), R.layout.list_item_gridpatternview_picture);
        }
        final int layout =
                options.getViewKind().getCell(options.getOrientation()).getLayoutResourceId();
        final CoastAdapter prints = new CoastAdapter(getResources(), layout);
        if (preset == Preset.pinnedGalleryTitles || preset == Preset.chapterFieldGuide) {
            return GalleryChapters.attach(
                    preset,
                    prints,
                    findViewById(R.id.parchment_view),
                    findViewById(R.id.demo_status));
        }
        if (preset == Preset.gallerySections) {
            mGallerySections =
                    new GallerySections(
                            prints,
                            findViewById(R.id.parchment_view),
                            findViewById(R.id.demo_edit_chapter),
                            state != null && state.getBoolean(STATE_CONTACT_SHEET));
            return mGallerySections.adapter();
        }
        if (preset == Preset.chapterMosaics) {
            final GridPatternView<?> grid = findViewById(R.id.parchment_view);
            mChapterPrints =
                    new ChapterPrints(
                            prints,
                            grid,
                            state != null && state.getBoolean(STATE_EXTRA_AUTUMN_PRINT));
            return mChapterPrints;
        }
        if (preset != Preset.featuredPrints) return prints;
        final FeaturedPrints featured =
                new FeaturedPrints(prints, getText(R.string.featured_prints_heading));
        final GridView<?> grid = findViewById(R.id.parchment_view);
        grid.setSpanSizeLookup(featured);
        return featured;
    }

    private Dialog createXmlDialog(final PlaygroundOptions options, final Preset preset) {
        final String layout = PlaygroundXml.of(options, getResources(), preset);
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
        final CharSequence title = getTitle();
        final ViewGroup contentRoot = findViewById(android.R.id.content);
        final View content = getLayoutInflater().inflate(R.layout.dialog_xml, contentRoot, false);
        final TextView xmlView = content.findViewById(R.id.demo_xml);
        if (mCoastalCarousel == null) xmlView.setText(xml);
        else mCoastalCarousel.bindXml(xmlView);
        return new AlertDialog.Builder(this)
                .setTitle(R.string.demo_layout_xml)
                .setView(content)
                .setPositiveButton(R.string.demo_copy, new CopyXml(this, title, xmlView))
                .setNegativeButton(R.string.demo_close, null)
                .create();
    }

    private Dialog createScrollToDialog(
            final AbstractAdapterView<BaseAdapter, ?> view,
            final View content,
            final EditText positionView) {
        final AlertDialog dialog =
                new AlertDialog.Builder(this)
                        .setTitle(
                                mCoastalShelves == null
                                        ? R.string.demo_scroll_to
                                        : R.string.coastal_go_to)
                        .setView(content)
                        .setPositiveButton(R.string.demo_scroll, null)
                        .setNeutralButton(R.string.demo_reveal, null)
                        .setNegativeButton(R.string.demo_close, null)
                        .create();
        dialog.setOnShowListener(
                new GoToPlate(dialog, view, positionView, findViewById(R.id.demo_scroll_result)));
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
