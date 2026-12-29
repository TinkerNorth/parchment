// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.demo;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewStub;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.Nullable;
import java.util.Locale;
import java.util.Objects;
import mobi.parchment.playground.PatternOption;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.PlaygroundTheme;
import mobi.parchment.playground.Preset;
import mobi.parchment.playground.ViewKind;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastAdapter;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AsyncPoolWarmer;
import mobi.parchment.widget.adapterview.CarouselIndicatorView;
import mobi.parchment.widget.adapterview.GridPinchZoomController;
import mobi.parchment.widget.adapterview.MaskedCarouselView;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.listview.ListView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;

public final class DemoPresetBinder implements PrintNoteListener {
    public static final String EXTRA_CAROUSEL_PRESET = "carousel_preset";
    public static final String EXTRA_CAROUSEL_VERTICAL = "carousel_vertical";
    public static final String EXTRA_CAROUSEL_CIRCULAR = "carousel_circular";
    public static final String EXTRA_CAROUSEL_AUTOPLAY = "carousel_autoplay";
    public static final String EXTRA_CAROUSEL_INDICATOR = "carousel_indicator";
    public static final String EXTRA_CAROUSEL_PARALLAX = "carousel_parallax";
    public static final String EXTRA_SHORT_LOOP = "shortLoop";

    private static final String STATE_EXTRA_AUTUMN_PRINT = "extraAutumnPrint";
    private static final String STATE_READING_LINE = "quarterLine";
    private static final String STATE_SHELVES = "coastalShelves";
    private static final String STATE_FIELD_NOTES = "fieldNotes";
    private static final String STATE_MULTI_BROWSE = "carouselMultiBrowse";
    private static final String STATE_CAROUSEL_PRESET = "carouselPreset";
    private static final String STATE_CAROUSEL_AGSL_MASK = "carouselAgslMask";
    private static final String STATE_CAROUSEL_VERTICAL = "carouselVertical";
    private static final String STATE_CAROUSEL_CIRCULAR = "carouselCircular";
    private static final String STATE_CAROUSEL_AUTOPLAY = "carouselAutoplay";
    private static final String STATE_CAROUSEL_INDICATOR_STYLE = "carouselIndicatorStyle";
    private static final String STATE_CAROUSEL_TAP_FOCUS = "carouselTapFocus";
    private static final String STATE_CAROUSEL_PARALLAX = "carouselParallax";
    private static final String STATE_VIEWED_PRINTS = "viewedCoastalPrints";
    private static final String STATE_CONTACT_SHEET = "galleryContactSheet";

    private static final int[] MASONRY_PINCH_TIERS = {1, 2, 3, 4};

    private final Activity mHost;
    private final TextView mSelection;
    private SnapLine mSnapLine;
    private FieldNotes mFieldNotes;
    private ViewedPrints mViewedPrints;
    private UpcomingPrints mUpcomingPrints;
    private CoastalCarousel mCoastalCarousel;
    private GallerySections mGallerySections;
    private ChapterPrints mChapterPrints;
    private PixelScrollControls mPixelScrollControls;
    private CoastalShelves mCoastalShelves;
    private GridPinchZoomController mPinchZoom;
    @Nullable private View mCarouselControlsView;

    public DemoPresetBinder(
            final Activity host,
            final AbstractAdapterView<BaseAdapter, ?> view,
            final PlaygroundOptions options,
            @Nullable final Preset preset,
            @Nullable final Bundle savedInstanceState,
            @Nullable final AsyncPoolWarmer warmer) {
        mHost = host;
        mSelection = host.findViewById(R.id.demo_status);
        if (preset == Preset.snapping) {
            mSnapLine =
                    new SnapLine(
                            mHost.findViewById(R.id.parchment_view),
                            mHost.findViewById(R.id.demo_edit_chapter),
                            savedInstanceState != null
                                    && savedInstanceState.getBoolean(STATE_READING_LINE));
        }
        final BaseAdapter adapter = createAdapter(options, preset, savedInstanceState, warmer);
        final boolean showMotion = preset == null || preset == Preset.scrollListener;
        final boolean showItems = preset == Preset.viewPager;
        final DemoStatus status =
                new DemoStatus(
                        mSelection,
                        mHost.findViewById(R.id.demo_motion),
                        showMotion,
                        showItems,
                        adapter.getCount());
        if (preset == Preset.scrollListener) {
            view.addOnScrollListener(status);
            new VisiblePrintRange(
                    view,
                    mHost.findViewById(R.id.demo_visible_range),
                    mHost.findViewById(R.id.demo_edit_chapter));
        } else if (showMotion || showItems) view.setOnScrollListener(status);
        if (mCoastalShelves == null) {
            view.setOnItemSelectedListener(status);
            view.setOnItemClickListener(status);
        } else {
            final TextView summary = mSelection;
            summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            summary.setText(
                    mHost.getResources()
                            .getQuantityString(
                                    R.plurals.coastal_shelf_count,
                                    adapter.getCount(),
                                    adapter.getCount()));
        }
        view.setAdapter(adapter);
        if (preset == Preset.justifiedPrints) {
            mUpcomingPrints =
                    new UpcomingPrints(
                            view,
                            (CoastAdapter) adapter,
                            mHost.findViewById(R.id.demo_visible_range));
        }
        if (preset == Preset.pixelControls) {
            final ViewStub stub = mHost.findViewById(R.id.demo_pixel_controls);
            mPixelScrollControls =
                    new PixelScrollControls(
                            view, stub.inflate(), mHost.findViewById(R.id.demo_motion));
        }
        if (mChapterPrints != null) {
            final Button button = mHost.findViewById(R.id.demo_edit_chapter);
            final ChapterEditor editor = new ChapterEditor(mChapterPrints, view, status);
            editor.bind(button);
            final ViewStub stub = mHost.findViewById(R.id.demo_chapter_scrubber);
            mChapterPrints.bindScrubber(stub.inflate().findViewById(R.id.chapter_seek));
        }

        if (preset == Preset.masonryPrints) {
            mViewedPrints =
                    new ViewedPrints(
                            view,
                            mHost.findViewById(R.id.demo_motion),
                            savedInstanceState == null
                                    ? null
                                    : savedInstanceState.getLongArray(STATE_VIEWED_PRINTS));
            mPinchZoom =
                    GridPinchZoomController.attach(
                            (MasonryGridView<?>) view, MASONRY_PINCH_TIERS, null);
            mPinchZoom.installAccessibilityActions();
        }
    }

    @Override
    public void onPrintSelected(final String label) {
        mSelection.setText(label);
    }

    @Nullable
    public CoastalCarousel carousel() {
        return mCoastalCarousel;
    }

    @Nullable
    public View carouselControls() {
        return mCarouselControlsView;
    }

    @Nullable
    public ChapterPrints chapters() {
        return mChapterPrints;
    }

    @Nullable
    public CoastalShelves shelves() {
        return mCoastalShelves;
    }

    @Nullable
    public GridPinchZoomController pinchZoom() {
        return mPinchZoom;
    }

    public void save(final Bundle outState) {
        if (mFieldNotes != null) outState.putBundle(STATE_FIELD_NOTES, mFieldNotes.saveState());
        if (mGallerySections != null)
            outState.putBoolean(STATE_CONTACT_SHEET, mGallerySections.usesContactSheet());
        if (mSnapLine != null) outState.putBoolean(STATE_READING_LINE, mSnapLine.mQuarter);
        if (mCoastalCarousel != null) {
            outState.putBoolean(STATE_MULTI_BROWSE, mCoastalCarousel.multiBrowse());
            outState.putString(STATE_CAROUSEL_PRESET, mCoastalCarousel.preset().name());
            outState.putBoolean(STATE_CAROUSEL_AGSL_MASK, mCoastalCarousel.agslMaskEnabled());
            outState.putBoolean(STATE_CAROUSEL_VERTICAL, mCoastalCarousel.isVertical());
            outState.putBoolean(STATE_CAROUSEL_CIRCULAR, mCoastalCarousel.isCircularScroll());
            outState.putBoolean(STATE_CAROUSEL_AUTOPLAY, mCoastalCarousel.isAutoPlayEnabled());
            outState.putString(
                    STATE_CAROUSEL_INDICATOR_STYLE, mCoastalCarousel.indicatorStyle().name());
            outState.putBoolean(STATE_CAROUSEL_TAP_FOCUS, mCoastalCarousel.isTapToFocusEnabled());
            outState.putBoolean(STATE_CAROUSEL_PARALLAX, mCoastalCarousel.isParallaxEnabled());
        }
        if (mViewedPrints != null) outState.putLongArray(STATE_VIEWED_PRINTS, mViewedPrints.save());
        if (mCoastalShelves != null) outState.putBundle(STATE_SHELVES, mCoastalShelves.saveState());
        if (mChapterPrints != null) {
            outState.putBoolean(STATE_EXTRA_AUTUMN_PRINT, mChapterPrints.hasExtraPrint());
        }
    }

    public void clearLoads() {
        if (mUpcomingPrints != null) {
            mUpcomingPrints.clearLoads();
        }
    }

    public void close() {
        if (mPinchZoom != null) {
            mPinchZoom.close();
            mPinchZoom = null;
        }
        if (mPixelScrollControls != null) {
            mPixelScrollControls.close();
            mPixelScrollControls = null;
        }
        if (mChapterPrints != null) {
            mChapterPrints.close();
            mChapterPrints = null;
        }
        if (mCoastalCarousel != null) {
            mCoastalCarousel.close();
        }
        if (mViewedPrints != null) mViewedPrints.close();
        if (mUpcomingPrints != null) mUpcomingPrints.close();
    }

    public static AbstractAdapterView<BaseAdapter, ?> inflate(
            final Activity host, final PlaygroundOptions options, final Preset preset) {
        final ViewGroup container = host.findViewById(R.id.demo_container);
        final Context themedContext = PlaygroundTheme.contextFor(host, options);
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
            final PlaygroundOptions options,
            final Preset preset,
            final Bundle state,
            @Nullable final AsyncPoolWarmer warmer) {
        if (preset == Preset.editableFieldNotes) {
            mFieldNotes =
                    FieldNotes.forCoast(
                            mHost.getResources(),
                            state == null ? null : state.getBundle(STATE_FIELD_NOTES));
            return mFieldNotes;
        }
        final Intent intent = mHost.getIntent();
        final boolean shortLoop = intent != null && intent.getBooleanExtra(EXTRA_SHORT_LOOP, false);
        if (preset == Preset.coastalCarousel) {
            final ViewStub stub = mHost.findViewById(R.id.demo_carousel_controls);
            final LinearLayout controls = (LinearLayout) stub.inflate();
            mCarouselControlsView = controls;
            final boolean agslEnabled =
                    state == null || state.getBoolean(STATE_CAROUSEL_AGSL_MASK, true);
            final MaskedCarouselView.Preset initialPreset = restoreCarouselPreset(state, intent);
            final CarouselIndicatorView.Style indicatorStyle = restoreIndicatorStyle(state, intent);
            final boolean vertical =
                    state != null
                            ? state.getBoolean(STATE_CAROUSEL_VERTICAL)
                            : intent != null
                                    && intent.getBooleanExtra(EXTRA_CAROUSEL_VERTICAL, false);
            final boolean circular =
                    state != null
                            ? state.getBoolean(STATE_CAROUSEL_CIRCULAR)
                            : intent != null
                                    && intent.getBooleanExtra(EXTRA_CAROUSEL_CIRCULAR, false);
            final boolean autoPlay =
                    state != null
                            ? state.getBoolean(STATE_CAROUSEL_AUTOPLAY)
                            : intent != null
                                    && intent.getBooleanExtra(EXTRA_CAROUSEL_AUTOPLAY, false);
            final boolean parallax =
                    state != null
                            ? state.getBoolean(STATE_CAROUSEL_PARALLAX)
                            : intent != null
                                    && intent.getBooleanExtra(EXTRA_CAROUSEL_PARALLAX, false);
            mCoastalCarousel =
                    new CoastalCarousel(
                            mHost.findViewById(R.id.parchment_view),
                            mHost.findViewById(R.id.carousel_indicator),
                            mHost.findViewById(R.id.demo_edit_chapter),
                            mHost.findViewById(R.id.demo_status),
                            controls.findViewById(R.id.carousel_agsl_mask),
                            controls.findViewById(R.id.carousel_mask_status),
                            initialPreset,
                            agslEnabled,
                            vertical,
                            circular,
                            autoPlay,
                            indicatorStyle,
                            state != null && state.getBoolean(STATE_CAROUSEL_TAP_FOCUS),
                            parallax,
                            shortLoop);
            return mCoastalCarousel.adapter();
        }
        if (preset == Preset.coastalShelves) {
            final Context themedContext = mHost.findViewById(R.id.parchment_view).getContext();
            mCoastalShelves =
                    new CoastalShelves(
                            Objects.requireNonNull(warmer),
                            themedContext,
                            this,
                            state == null ? null : state.getBundle(STATE_SHELVES));
            return mCoastalShelves;
        }
        if (preset != null && preset.usesPhotoRatios()) {
            return new CoastAdapter(
                    mHost.getResources(), R.layout.list_item_gridpatternview_picture, shortLoop);
        }
        final int layout =
                options.getViewKind().getCell(options.getOrientation()).getLayoutResourceId();
        final CoastAdapter prints = new CoastAdapter(mHost.getResources(), layout, shortLoop);
        if (preset == Preset.pinnedGalleryTitles || preset == Preset.chapterFieldGuide) {
            return GalleryChapters.attach(
                    preset, prints, mHost.findViewById(R.id.parchment_view), this);
        }
        if (preset == Preset.gallerySections) {
            mGallerySections =
                    new GallerySections(
                            prints,
                            mHost.findViewById(R.id.parchment_view),
                            mHost.findViewById(R.id.demo_edit_chapter),
                            state != null && state.getBoolean(STATE_CONTACT_SHEET));
            return mGallerySections.adapter();
        }
        if (preset == Preset.chapterMosaics) {
            final GridPatternView<?> grid = mHost.findViewById(R.id.parchment_view);
            mChapterPrints =
                    new ChapterPrints(
                            prints,
                            grid,
                            state != null && state.getBoolean(STATE_EXTRA_AUTUMN_PRINT));
            return mChapterPrints;
        }
        if (preset != Preset.featuredPrints) return prints;
        final FeaturedPrints featured =
                new FeaturedPrints(prints, mHost.getText(R.string.featured_prints_heading));
        final GridView<?> grid = mHost.findViewById(R.id.parchment_view);
        grid.setSpanSizeLookup(featured);
        return featured;
    }

    private static final class ChapterEditor implements View.OnClickListener {
        private final ChapterPrints mPrints;
        private final AbstractAdapterView<?, ?> mView;
        private final DemoStatus mStatus;

        private ChapterEditor(
                final ChapterPrints prints,
                final AbstractAdapterView<?, ?> view,
                final DemoStatus status) {
            mPrints = prints;
            mView = view;
            mStatus = status;
        }

        private void bind(final Button button) {
            button.setOnClickListener(this);
            showAction(button);
            button.setVisibility(View.VISIBLE);
        }

        @Override
        public void onClick(final View view) {
            mPrints.toggleExtraPrint();
            showAction((Button) view);
            mStatus.refreshAfterEdit(mPrints.getCount(), mView.getSelectedItemPosition());
        }

        private void showAction(final Button button) {
            final int action =
                    mPrints.hasExtraPrint()
                            ? R.string.chapter_remove_print
                            : R.string.chapter_add_print;
            button.setText(action);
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

    private static MaskedCarouselView.Preset restoreCarouselPreset(
            @Nullable final Bundle state, @Nullable final Intent intent) {
        if (state != null) {
            final String saved = state.getString(STATE_CAROUSEL_PRESET);
            if (saved != null) {
                return parseCarouselPreset(saved);
            }
            return state.getBoolean(STATE_MULTI_BROWSE)
                    ? MaskedCarouselView.Preset.MULTI_BROWSE
                    : MaskedCarouselView.Preset.HERO;
        }
        return parseCarouselPreset(
                intent == null ? null : intent.getStringExtra(EXTRA_CAROUSEL_PRESET));
    }

    private static MaskedCarouselView.Preset parseCarouselPreset(@Nullable final String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return MaskedCarouselView.Preset.HERO;
        }
        final String trimmed = raw.trim();
        try {
            return MaskedCarouselView.Preset.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (final IllegalArgumentException ignored) {
            // Fall through to normalized alias matching.
        }
        final String normalized =
                trimmed.toLowerCase(Locale.ROOT).replace("_", "").replace("-", "").replace(" ", "");
        switch (normalized) {
            case "multibrowse":
                return MaskedCarouselView.Preset.MULTI_BROWSE;
            case "centeredhero":
                return MaskedCarouselView.Preset.CENTERED_HERO;
            case "uncontained":
                return MaskedCarouselView.Preset.UNCONTAINED;
            case "fullscreen":
                return MaskedCarouselView.Preset.FULL_SCREEN;
            case "hero":
            default:
                return MaskedCarouselView.Preset.HERO;
        }
    }

    private static CarouselIndicatorView.Style restoreIndicatorStyle(
            @Nullable final Bundle state, @Nullable final Intent intent) {
        if (state != null) {
            return parseIndicatorStyle(state.getString(STATE_CAROUSEL_INDICATOR_STYLE));
        }
        return parseIndicatorStyle(
                intent == null ? null : intent.getStringExtra(EXTRA_CAROUSEL_INDICATOR));
    }

    private static CarouselIndicatorView.Style parseIndicatorStyle(@Nullable final String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return CarouselIndicatorView.Style.WORM;
        }
        final String trimmed = raw.trim();
        try {
            return CarouselIndicatorView.Style.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (final IllegalArgumentException ignored) {
            // Fall through to normalized alias matching.
        }
        final String normalized =
                trimmed.toLowerCase(Locale.ROOT).replace("_", "").replace("-", "").replace(" ", "");
        switch (normalized) {
            case "expandingpill":
            case "pill":
                return CarouselIndicatorView.Style.EXPANDING_PILL;
            case "scrollingdots":
            case "dots":
                return CarouselIndicatorView.Style.SCROLLING_DOTS;
            case "segmentedbar":
            case "segmented":
            case "bars":
                return CarouselIndicatorView.Style.SEGMENTED_BAR;
            case "worm":
            default:
                return CarouselIndicatorView.Style.WORM;
        }
    }
}
