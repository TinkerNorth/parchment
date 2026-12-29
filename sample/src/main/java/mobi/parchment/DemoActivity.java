// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.ActionBar;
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
import android.view.KeyEvent;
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
import androidx.annotation.Nullable;
import com.bumptech.glide.Glide;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.playground.OrientationOption;
import mobi.parchment.playground.PatternOption;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.PlaygroundTheme;
import mobi.parchment.playground.PlaygroundXml;
import mobi.parchment.playground.Preset;
import mobi.parchment.playground.ViewKind;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.CarouselIndicatorView;
import mobi.parchment.widget.adapterview.GridPinchZoomController;
import mobi.parchment.widget.adapterview.MaskedCarouselView;
import mobi.parchment.widget.adapterview.ScrollCompletion;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.listview.ListView;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;

public final class DemoActivity extends Activity {

    public static final String EXTRA_CAROUSEL_PRESET = "carousel_preset";
    public static final String EXTRA_CAROUSEL_VERTICAL = "carousel_vertical";
    public static final String EXTRA_CAROUSEL_CIRCULAR = "carousel_circular";
    public static final String EXTRA_CAROUSEL_AUTOPLAY = "carousel_autoplay";
    public static final String EXTRA_CAROUSEL_INDICATOR = "carousel_indicator";
    public static final String EXTRA_CAROUSEL_PARALLAX = "carousel_parallax";
    public static final String EXTRA_SHORT_LOOP = "shortLoop";

    private static final String EXTRA_PRESET = "preset";
    private static final String EXTRA_OPTIONS = "options";
    private static final String STATE_IS_XML_SHOWN = "isXmlShown";
    private static final String STATE_IS_SCROLL_TO_SHOWN = "isScrollToShown";
    private static final String STATE_SCROLL_TO_POSITION = "scrollToPosition";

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

    private static final int ITEM_VIEW_CACHE_SIZE = 4;
    private static final int[] MASONRY_PINCH_TIERS = {1, 2, 3, 4};

    private SnapLine mSnapLine;
    private FieldNotes mFieldNotes;
    private ViewedPrints mViewedPrints;
    private UpcomingPrints mUpcomingPrints;
    private CoastalCarousel mCoastalCarousel;
    private GallerySections mGallerySections;
    private ChapterPrints mChapterPrints;
    private PixelScrollControls mPixelScrollControls;
    private CoastalShelves mCoastalShelves;
    private AbstractAdapterView<BaseAdapter, ?> mCollectionView;
    private AdpfWorkloadHintSink mAdpfSink;
    private GridPinchZoomController mPinchZoom;
    @Nullable private CaptureHooks.Session mCaptureHarness;
    @Nullable private View mCarouselControlsView;
    private Dialog mCarouselPresetDialog;
    private Dialog mTvOptionsDialog;
    private Dialog mXmlDialog;
    private Dialog mScrollToDialog;
    private EditText mScrollToPositionView;
    @Nullable private TvAudioFeedback mAudio;
    @Nullable private TvControllerHintBar mHintBar;
    private boolean mTvMode;
    private int mHandledKeyCode = KeyEvent.KEYCODE_UNKNOWN;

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
        final Intent intent = getIntent();
        final String name = intent == null ? null : intent.getStringExtra(EXTRA_PRESET);
        final Preset preset = parsePreset(name);
        final Bundle optionsBundle = intent == null ? null : intent.getBundleExtra(EXTRA_OPTIONS);
        final PlaygroundOptions options =
                preset == null ? PlaygroundOptions.fromBundle(optionsBundle) : preset.getOptions();
        final ViewKind viewKind = options.getViewKind();
        setTitle(preset == null ? R.string.demo_custom : preset.getTitleResourceId());
        mTvMode = TvMode.isTelevision(this);
        final ActionBar actionBar = getActionBar();
        if (actionBar != null) {
            if (mTvMode) {
                actionBar.hide();
            } else {
                actionBar.setDisplayHomeAsUpEnabled(true);
            }
        }
        mAudio = mTvMode ? new TvAudioFeedback(this) : null;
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
        mCollectionView = view;
        mAdpfSink = AdpfWorkloadHintSink.create();
        view.setWorkloadHintSink(mAdpfSink);
        if (preset == Preset.coastalCarousel) {
            view.setGpuWorkloadHintsEnabled(true);
        }
        view.setItemViewCacheSize(ITEM_VIEW_CACHE_SIZE);
        view.setItemPrefetchEnabled(true);
        view.setTouchPredictionEnabled(true);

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
            mPixelScrollControls =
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
            mPinchZoom =
                    GridPinchZoomController.attach(
                            (MasonryGridView<?>) view, MASONRY_PINCH_TIERS, null);
            mPinchZoom.installAccessibilityActions();
        }

        mXmlDialog = createXmlDialog(options, preset);
        findViewById(R.id.demo_show_xml).setOnClickListener(new ShowDialog(mXmlDialog));
        if (wasShown(savedInstanceState, STATE_IS_XML_SHOWN)) {
            mXmlDialog.show();
        }
        final View tvOptionsButton = findViewById(R.id.demo_tv_options);
        tvOptionsButton.setOnClickListener(new ShowTvOptionsClick(this));
        if (mTvMode) {
            tvOptionsButton.setVisibility(View.VISIBLE);
            final int overscanH = TvMode.overscanHorizontalPx(this);
            TvMode.applyTopAndHorizontalOverscanPadding(description);
            final View editChapter = findViewById(R.id.demo_edit_chapter);
            if (editChapter.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                final ViewGroup.MarginLayoutParams lp =
                        (ViewGroup.MarginLayoutParams) editChapter.getLayoutParams();
                lp.setMarginStart(Math.max(lp.getMarginStart(), overscanH));
                lp.setMarginEnd(Math.max(lp.getMarginEnd(), overscanH));
                editChapter.setLayoutParams(lp);
            }
            if (mCarouselControlsView != null) {
                TvMode.applyHorizontalOverscanPadding(mCarouselControlsView);
            }
            TvMode.applyHorizontalOverscanPadding(view);
            final View carouselIndicator = findViewById(R.id.carousel_indicator);
            if (carouselIndicator != null
                    && carouselIndicator.getLayoutParams()
                            instanceof ViewGroup.MarginLayoutParams) {
                final ViewGroup.MarginLayoutParams lp =
                        (ViewGroup.MarginLayoutParams) carouselIndicator.getLayoutParams();
                lp.setMarginStart(Math.max(lp.getMarginStart(), overscanH));
                lp.setMarginEnd(Math.max(lp.getMarginEnd(), overscanH));
                carouselIndicator.setLayoutParams(lp);
            }
            TvMode.applyHorizontalOverscanPadding(findViewById(R.id.demo_bottom_bar));
            TvFocusHelper.disableClippingForFocus(view);
            if (mAudio != null) {
                mAudio.manageNavigationAudio(view);
            }
            if (!CaptureHooks.shouldHideChrome(this)) {
                final LinearLayout root = findViewById(R.id.demo_root);
                mHintBar =
                        TvControllerHintBar.attachIfTv(
                                root,
                                mCoastalShelves != null
                                        ? R.string.tv_hint_shelves
                                        : R.string.tv_hint_demo,
                                mAudio);
            }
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
        if (mTvMode && !mXmlDialog.isShowing() && !mScrollToDialog.isShowing()) {
            TvFocusHelper.requestInitialContentFocus(view);
        }
        if (CaptureHooks.shouldHideChrome(this) && mCarouselControlsView != null) {
            mCarouselControlsView.setVisibility(View.GONE);
        }
        mCaptureHarness =
                CaptureHooks.attachScroll(
                        this,
                        findViewById(R.id.demo_container),
                        view,
                        R.id.demo_description,
                        R.id.demo_edit_chapter,
                        R.id.demo_bottom_bar);
    }

    @Nullable
    CoastalCarousel coastalCarousel() {
        return mCoastalCarousel;
    }

    @Nullable
    CoastalShelves coastalShelves() {
        return mCoastalShelves;
    }

    @Nullable
    GridPinchZoomController pinchZoomController() {
        return mPinchZoom;
    }

    @Nullable
    TvAudioFeedback audioForTest() {
        return mAudio;
    }

    @Nullable
    AdpfWorkloadHintSink adpfSink() {
        return mAdpfSink;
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
        if (mCoastalShelves != null) {
            menu.findItem(R.id.demo_scroll_to).setTitle(R.string.coastal_go_to);
        }
        syncCarouselMenu(menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(final Menu menu) {
        syncCarouselMenu(menu);
        return super.onPrepareOptionsMenu(menu);
    }

    private void syncCarouselMenu(final Menu menu) {
        final boolean isCarousel = mCoastalCarousel != null;
        menu.findItem(R.id.demo_carousel_preset).setVisible(isCarousel);
        final MenuItem vertical = menu.findItem(R.id.demo_carousel_vertical);
        final MenuItem circular = menu.findItem(R.id.demo_carousel_circular);
        final MenuItem autoPlay = menu.findItem(R.id.demo_carousel_autoplay);
        final MenuItem indicatorStyle = menu.findItem(R.id.demo_carousel_indicator_style);
        final MenuItem tapFocus = menu.findItem(R.id.demo_carousel_tap_focus);
        final MenuItem parallax = menu.findItem(R.id.demo_carousel_parallax);
        vertical.setVisible(isCarousel);
        circular.setVisible(isCarousel);
        autoPlay.setVisible(isCarousel);
        indicatorStyle.setVisible(isCarousel);
        tapFocus.setVisible(isCarousel);
        parallax.setVisible(isCarousel);
        if (isCarousel) {
            vertical.setChecked(mCoastalCarousel.isVertical());
            circular.setChecked(mCoastalCarousel.isCircularScroll());
            autoPlay.setChecked(mCoastalCarousel.isAutoPlayEnabled());
            tapFocus.setChecked(mCoastalCarousel.isTapToFocusEnabled());
            parallax.setChecked(mCoastalCarousel.isParallaxEnabled());
        }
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
        outState.putBoolean(STATE_IS_XML_SHOWN, mXmlDialog.isShowing());
        outState.putBoolean(STATE_IS_SCROLL_TO_SHOWN, mScrollToDialog.isShowing());
        outState.putString(STATE_SCROLL_TO_POSITION, offeredScrollToPosition());
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (mAudio != null) {
            mAudio.onStart();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mAudio != null) {
            mAudio.onResume();
        }
        if (mHintBar != null) {
            mHintBar.refreshSoundChip();
        }
    }

    @Override
    protected void onStop() {
        if (mAudio != null) {
            mAudio.onStop();
        }
        super.onStop();
    }

    @Override
    public void onTrimMemory(final int level) {
        super.onTrimMemory(level);
        Glide.get(this).trimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN && mCoastalShelves != null) {
            mCoastalShelves.trimMemory();
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        Glide.get(this).clearMemory();
        if (mCoastalShelves != null) {
            mCoastalShelves.trimMemory();
        }
    }

    @Override
    public boolean dispatchKeyEvent(final KeyEvent event) {
        final int keyCode = event.getKeyCode();
        final int action = event.getAction();
        if (action == KeyEvent.ACTION_UP && mHandledKeyCode == keyCode) {
            mHandledKeyCode = KeyEvent.KEYCODE_UNKNOWN;
            return true;
        }
        if (action == KeyEvent.ACTION_DOWN && event.hasNoModifiers()) {
            if (handleDemoKeyDown(keyCode, event)) {
                mHandledKeyCode = keyCode;
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private boolean handleDemoKeyDown(final int keyCode, final KeyEvent event) {
        final boolean repeating = event.getRepeatCount() > 0;
        final boolean editingText = TvMode.isEditingText(this);
        if (keyCode == KeyEvent.KEYCODE_M) {
            if (!mTvMode || editingText) {
                return false;
            }
            if (!repeating && mAudio != null) {
                final boolean on = mAudio.toggleUserEnabled();
                if (mHintBar != null) {
                    mHintBar.refreshSoundChip();
                }
                if (on) {
                    mAudio.playSelectChime();
                }
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_BUTTON_START) {
            if (!mTvMode || editingText) {
                return false;
            }
            if (!repeating) {
                showTvOptionsDialog();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_L1 || keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN) {
            if (mCoastalCarousel != null) {
                if (!repeating) {
                    mCoastalCarousel.stepPreset(-1);
                    if (mAudio != null) {
                        mAudio.playFocusTick();
                    }
                }
                return true;
            }
            if (mPinchZoom != null) {
                if (!repeating) {
                    mPinchZoom.zoomOut();
                    if (mAudio != null) {
                        mAudio.playFocusTick();
                    }
                }
                return true;
            }
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_R1 || keyCode == KeyEvent.KEYCODE_CHANNEL_UP) {
            if (mCoastalCarousel != null) {
                if (!repeating) {
                    mCoastalCarousel.stepPreset(1);
                    if (mAudio != null) {
                        mAudio.playFocusTick();
                    }
                }
                return true;
            }
            if (mPinchZoom != null) {
                if (!repeating) {
                    mPinchZoom.zoomIn();
                    if (mAudio != null) {
                        mAudio.playFocusTick();
                    }
                }
                return true;
            }
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_Y && mCoastalShelves != null) {
            if (!repeating) {
                if (mCoastalShelves.openFocusedFieldNote(mCollectionView) && mAudio != null) {
                    mAudio.playSelectChime();
                }
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_Y && mCoastalCarousel != null) {
            if (!repeating) {
                if (mCoastalCarousel.showFocusedNote() && mAudio != null) {
                    mAudio.playSelectChime();
                }
            }
            return true;
        }
        return false;
    }

    void showTvOptionsDialog() {
        if (mTvOptionsDialog != null) {
            mTvOptionsDialog.dismiss();
        }
        final List<CharSequence> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();
        if (mCoastalCarousel != null) {
            final String on = getString(R.string.tv_state_on);
            final String off = getString(R.string.tv_state_off);
            labels.add(
                    getString(
                            R.string.tv_carousel_option_preset,
                            getString(carouselPresetLabel(mCoastalCarousel.preset()))));
            actions.add(this::showCarouselPresetDialog);
            labels.add(
                    getString(
                            R.string.tv_carousel_option_vertical,
                            mCoastalCarousel.isVertical() ? on : off));
            actions.add(() -> mCoastalCarousel.setVertical(!mCoastalCarousel.isVertical()));
            labels.add(
                    getString(
                            R.string.tv_carousel_option_circular,
                            mCoastalCarousel.isCircularScroll() ? on : off));
            actions.add(
                    () -> mCoastalCarousel.setCircularScroll(!mCoastalCarousel.isCircularScroll()));
            labels.add(
                    getString(
                            R.string.tv_carousel_option_autoplay,
                            mCoastalCarousel.isAutoPlayEnabled() ? on : off));
            actions.add(() ->
                    mCoastalCarousel.setAutoPlayEnabled(!mCoastalCarousel.isAutoPlayEnabled()));
            labels.add(
                    getString(
                            R.string.tv_carousel_option_indicator,
                            getString(
                                    CoastalCarousel.indicatorStyleLabelRes(
                                            mCoastalCarousel.indicatorStyle()))));
            actions.add(() -> mCoastalCarousel.cycleIndicatorStyle());
            labels.add(
                    getString(
                            R.string.tv_carousel_option_tap_focus,
                            mCoastalCarousel.isTapToFocusEnabled() ? on : off));
            actions.add(() ->
                    mCoastalCarousel.setTapToFocusEnabled(!mCoastalCarousel.isTapToFocusEnabled()));
            labels.add(
                    getString(
                            R.string.tv_carousel_option_parallax,
                            mCoastalCarousel.isParallaxEnabled() ? on : off));
            actions.add(() ->
                    mCoastalCarousel.setParallaxEnabled(!mCoastalCarousel.isParallaxEnabled()));
        }
        if (mChapterPrints != null) {
            labels.add(getString(R.string.demo_winter_opening));
            actions.add(() -> mChapterPrints.returnToWinterOpening());
        }
        labels.add(
                getString(
                        mCoastalShelves == null
                                ? R.string.demo_scroll_to
                                : R.string.coastal_go_to));
        actions.add(() -> mScrollToDialog.show());

        final CharSequence[] items = labels.toArray(new CharSequence[0]);
        mTvOptionsDialog =
                new AlertDialog.Builder(this)
                        .setTitle(R.string.tv_options_title)
                        .setItems(items, new RunOptionAction(actions))
                        .setNegativeButton(R.string.demo_close, null)
                        .create();
        mTvOptionsDialog.show();
    }

    @Override
    protected void onDestroy() {
        if (mCaptureHarness != null) {
            mCaptureHarness.close();
            mCaptureHarness = null;
        }
        if (mAudio != null) {
            mAudio.release();
            mAudio = null;
        }
        if (mTvOptionsDialog != null) {
            mTvOptionsDialog.dismiss();
            mTvOptionsDialog = null;
        }
        if (mCarouselPresetDialog != null) {
            mCarouselPresetDialog.dismiss();
            mCarouselPresetDialog = null;
        }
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
        if (mCoastalShelves != null) mCoastalShelves.close();
        if (mViewedPrints != null) mViewedPrints.close();
        if (mUpcomingPrints != null) mUpcomingPrints.close();
        if (mCollectionView != null) {
            mCollectionView.setWorkloadHintSink(null);
        }
        if (mAdpfSink != null) {
            mAdpfSink.close();
            mAdpfSink = null;
        }
        mXmlDialog.dismiss();
        mScrollToDialog.dismiss();
        super.onDestroy();
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        if (UpIsBack.handles(this, item)) {
            return true;
        }
        final int itemId = item.getItemId();
        if (itemId == R.id.demo_winter_opening && mChapterPrints != null) {
            mChapterPrints.returnToWinterOpening();
            return true;
        }
        if (itemId == R.id.demo_scroll_to) {
            mScrollToDialog.show();
            return true;
        }
        if (mCoastalCarousel != null && handleCarouselMenuItem(item)) {
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private boolean handleCarouselMenuItem(final MenuItem item) {
        final int itemId = item.getItemId();
        if (itemId == R.id.demo_carousel_preset) {
            showCarouselPresetDialog();
            return true;
        }
        if (itemId == R.id.demo_carousel_vertical) {
            final boolean next = !mCoastalCarousel.isVertical();
            mCoastalCarousel.setVertical(next);
            item.setChecked(next);
            return true;
        }
        if (itemId == R.id.demo_carousel_circular) {
            final boolean next = !mCoastalCarousel.isCircularScroll();
            mCoastalCarousel.setCircularScroll(next);
            item.setChecked(next);
            return true;
        }
        if (itemId == R.id.demo_carousel_autoplay) {
            final boolean next = !mCoastalCarousel.isAutoPlayEnabled();
            mCoastalCarousel.setAutoPlayEnabled(next);
            item.setChecked(next);
            return true;
        }
        if (itemId == R.id.demo_carousel_indicator_style) {
            mCoastalCarousel.cycleIndicatorStyle();
            return true;
        }
        if (itemId == R.id.demo_carousel_tap_focus) {
            final boolean next = !mCoastalCarousel.isTapToFocusEnabled();
            mCoastalCarousel.setTapToFocusEnabled(next);
            item.setChecked(next);
            return true;
        }
        if (itemId == R.id.demo_carousel_parallax) {
            final boolean next = !mCoastalCarousel.isParallaxEnabled();
            mCoastalCarousel.setParallaxEnabled(next);
            item.setChecked(next);
            return true;
        }
        return false;
    }

    private void showCarouselPresetDialog() {
        if (mCarouselPresetDialog != null) {
            mCarouselPresetDialog.dismiss();
        }
        final MaskedCarouselView.Preset[] presets = MaskedCarouselView.Preset.values();
        final CharSequence[] labels = new CharSequence[presets.length];
        for (int index = 0; index < presets.length; index++) {
            labels[index] = getString(carouselPresetLabel(presets[index]));
        }
        final int selectedIndex = mCoastalCarousel.preset().ordinal();
        mCarouselPresetDialog =
                new AlertDialog.Builder(this)
                        .setTitle(R.string.carousel_preset_dialog_title)
                        .setSingleChoiceItems(
                                labels,
                                selectedIndex,
                                new CarouselPresetChoice(mCoastalCarousel, presets))
                        .setNegativeButton(R.string.demo_close, null)
                        .create();
        mCarouselPresetDialog.show();
    }

    private static int carouselPresetLabel(final MaskedCarouselView.Preset preset) {
        switch (preset) {
            case MULTI_BROWSE:
                return R.string.carousel_preset_multi_browse;
            case CENTERED_HERO:
                return R.string.carousel_preset_centered_hero;
            case UNCONTAINED:
                return R.string.carousel_preset_uncontained;
            case FULL_SCREEN:
                return R.string.carousel_preset_full_screen;
            case HERO:
            default:
                return R.string.carousel_preset_hero;
        }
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
        final Intent intent = getIntent();
        final boolean shortLoop = intent != null && intent.getBooleanExtra(EXTRA_SHORT_LOOP, false);
        if (preset == Preset.coastalCarousel) {
            final ViewStub stub = findViewById(R.id.demo_carousel_controls);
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
                            findViewById(R.id.parchment_view),
                            findViewById(R.id.carousel_indicator),
                            findViewById(R.id.demo_edit_chapter),
                            findViewById(R.id.demo_status),
                            controls,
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
            return mCoastalCarousel;
        }
        if (preset == Preset.coastalShelves) {
            mCoastalShelves =
                    new CoastalShelves(
                            findViewById(R.id.parchment_view).getContext(),
                            findViewById(R.id.demo_status),
                            state == null ? null : state.getBundle(STATE_SHELVES),
                            mAudio);
            return mCoastalShelves;
        }
        if (preset != null && preset.usesPhotoRatios()) {
            return new CoastAdapter(
                    getResources(), R.layout.list_item_gridpatternview_picture, shortLoop);
        }
        final int layout =
                options.getViewKind().getCell(options.getOrientation()).getLayoutResourceId();
        final CoastAdapter prints = new CoastAdapter(getResources(), layout, shortLoop);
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

    @Nullable
    private static Preset parsePreset(@Nullable final String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return Preset.valueOf(raw);
        } catch (final IllegalArgumentException ignored) {
            return null;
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

    private static final class ShowTvOptionsClick implements View.OnClickListener {
        private final DemoActivity mActivity;

        private ShowTvOptionsClick(final DemoActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onClick(final View view) {
            mActivity.showTvOptionsDialog();
        }
    }

    private static final class RunOptionAction implements DialogInterface.OnClickListener {
        private final List<Runnable> mActions;

        private RunOptionAction(final List<Runnable> actions) {
            mActions = actions;
        }

        @Override
        public void onClick(final DialogInterface dialog, final int which) {
            if (which >= 0 && which < mActions.size()) {
                mActions.get(which).run();
            }
            dialog.dismiss();
        }
    }

    private static final class CarouselPresetChoice implements DialogInterface.OnClickListener {
        private final CoastalCarousel mCarousel;
        private final MaskedCarouselView.Preset[] mPresets;

        private CarouselPresetChoice(
                final CoastalCarousel carousel, final MaskedCarouselView.Preset[] presets) {
            mCarousel = carousel;
            mPresets = presets;
        }

        @Override
        public void onClick(final DialogInterface dialog, final int which) {
            if (which >= 0 && which < mPresets.length) {
                mCarousel.setPreset(mPresets[which]);
            }
            dialog.dismiss();
        }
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
