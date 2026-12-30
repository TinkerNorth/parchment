// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;
import androidx.annotation.Nullable;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.host.BaseSampleActivity;
import mobi.parchment.host.CaptureHooks;
import mobi.parchment.host.TvMode;
import mobi.parchment.playground.OrientationOption;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.Preset;
import mobi.parchment.playground.ViewKind;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.demo.CoastalCarousel;
import mobi.parchment.ui.feature.demo.CoastalShelves;
import mobi.parchment.ui.feature.demo.DemoDialogsController;
import mobi.parchment.ui.feature.demo.DemoOptionsController;
import mobi.parchment.ui.feature.demo.DemoPresetBinder;
import mobi.parchment.ui.widget.TvFocusHelper;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.GridPinchZoomController;

public final class DemoActivity extends BaseSampleActivity {

    public static final String EXTRA_CAROUSEL_PRESET = DemoPresetBinder.EXTRA_CAROUSEL_PRESET;
    public static final String EXTRA_CAROUSEL_VERTICAL = DemoPresetBinder.EXTRA_CAROUSEL_VERTICAL;
    public static final String EXTRA_CAROUSEL_CIRCULAR = DemoPresetBinder.EXTRA_CAROUSEL_CIRCULAR;
    public static final String EXTRA_CAROUSEL_AUTOPLAY = DemoPresetBinder.EXTRA_CAROUSEL_AUTOPLAY;
    public static final String EXTRA_CAROUSEL_INDICATOR = DemoPresetBinder.EXTRA_CAROUSEL_INDICATOR;
    public static final String EXTRA_CAROUSEL_PARALLAX = DemoPresetBinder.EXTRA_CAROUSEL_PARALLAX;
    public static final String EXTRA_SHORT_LOOP = DemoPresetBinder.EXTRA_SHORT_LOOP;

    public static final String EXTRA_PRESET = "preset";
    public static final String EXTRA_OPTIONS = "options";

    private static final int ITEM_VIEW_CACHE_SIZE = 4;

    private DemoPresetBinder mPreset;
    private AbstractAdapterView<BaseAdapter, ?> mCollectionView;
    private AdpfWorkloadHintSink mAdpfSink;
    @Nullable private CaptureHooks.Session mCaptureHarness;
    private DemoOptionsController mOptions;
    private DemoDialogsController mDialogs;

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
        final boolean tvMode = isTv();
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

        final AbstractAdapterView<BaseAdapter, ?> view =
                DemoPresetBinder.inflate(this, options, preset);
        mCollectionView = view;
        mAdpfSink = AdpfWorkloadHintSink.create();
        view.setWorkloadHintSink(mAdpfSink);
        if (preset == Preset.coastalCarousel) {
            view.setGpuWorkloadHintsEnabled(true);
        }
        view.setItemViewCacheSize(ITEM_VIEW_CACHE_SIZE);
        view.setItemPrefetchEnabled(true);
        view.setTouchPredictionEnabled(true);

        mPreset =
                new DemoPresetBinder(
                        this,
                        view,
                        options,
                        preset,
                        savedInstanceState,
                        preset == Preset.coastalShelves ? poolWarmer(view.getContext()) : null);
        final CoastalShelves coastalShelves = mPreset.shelves();
        if (coastalShelves != null) {
            managePool(coastalShelves.sharedPool());
        }
        final View carouselControls = mPreset.carouselControls();
        final View tvOptionsButton = findViewById(R.id.demo_tv_options);
        if (tvMode) {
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
            if (carouselControls != null) {
                TvMode.applyHorizontalOverscanPadding(carouselControls);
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
            final int hint =
                    mPreset.shelves() == null ? R.string.tv_hint_demo : R.string.tv_hint_shelves;
            setTvHint(CaptureHooks.shouldHideChrome(this) ? 0 : hint);
        }

        final boolean shelves = mPreset.shelves() != null;
        mDialogs =
                new DemoDialogsController(
                        this,
                        view,
                        options,
                        preset,
                        mPreset.carousel(),
                        shelves,
                        savedInstanceState);
        mOptions =
                new DemoOptionsController(
                        this,
                        mPreset.carousel(),
                        mPreset.chapters(),
                        shelves,
                        mDialogs.scrollToDialog());
        tvOptionsButton.setOnClickListener(mOptions);
        if (tvMode && !mDialogs.isShowing()) {
            TvFocusHelper.requestInitialContentFocus(view);
        }
        if (CaptureHooks.shouldHideChrome(this) && carouselControls != null) {
            carouselControls.setVisibility(View.GONE);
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
        return mPreset.carousel();
    }

    @Nullable
    CoastalShelves coastalShelves() {
        return mPreset.shelves();
    }

    @Nullable
    GridPinchZoomController pinchZoomController() {
        return mPreset.pinchZoom();
    }

    @Nullable
    AdpfWorkloadHintSink adpfSink() {
        return mAdpfSink;
    }

    @Override
    public boolean onCreateOptionsMenu(final Menu menu) {
        getMenuInflater().inflate(R.menu.demo, menu);
        mOptions.syncMenu(menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(final Menu menu) {
        mOptions.syncMenu(menu);
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    protected void onSaveInstanceState(final Bundle outState) {
        super.onSaveInstanceState(outState);
        mPreset.save(outState);
        mDialogs.save(outState);
    }

    @Override
    protected boolean onSampleKeyDown(final int keyCode, final KeyEvent event) {
        final boolean repeating = event.getRepeatCount() > 0;
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_BUTTON_START) {
            final View focused = getWindow().getDecorView().findFocus();
            if (focused != null && focused.onCheckIsTextEditor()) {
                return false;
            }
            if (!repeating) {
                mOptions.show();
            }
            return true;
        }
        final boolean previous =
                keyCode == KeyEvent.KEYCODE_BUTTON_L1 || keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN;
        final boolean next =
                keyCode == KeyEvent.KEYCODE_BUTTON_R1 || keyCode == KeyEvent.KEYCODE_CHANNEL_UP;
        final CoastalCarousel carousel = mPreset.carousel();
        final GridPinchZoomController zoom = mPreset.pinchZoom();
        if ((previous || next) && (carousel != null || zoom != null)) {
            if (!repeating) {
                if (carousel != null) {
                    carousel.stepPreset(previous ? -1 : 1);
                } else if (previous) {
                    zoom.zoomOut();
                } else {
                    zoom.zoomIn();
                }
                if (tvAudio() != null) {
                    tvAudio().playFocusTick();
                }
            }
            return true;
        }
        final CoastalShelves shelves = mPreset.shelves();
        if (keyCode == KeyEvent.KEYCODE_BUTTON_Y && (shelves != null || carousel != null)) {
            if (!repeating) {
                final boolean opened =
                        shelves != null
                                ? shelves.openFocusedFieldNote(mCollectionView)
                                : carousel.showFocusedNote();
                if (opened && tvAudio() != null) {
                    tvAudio().playSelectChime();
                }
            }
            return true;
        }
        return false;
    }

    @Override
    protected void onSampleMemoryPressure() {
        if (mPreset != null) {
            mPreset.clearLoads();
        }
    }

    @Override
    protected void onDestroy() {
        if (mCaptureHarness != null) {
            mCaptureHarness.close();
            mCaptureHarness = null;
        }
        if (mOptions != null) {
            mOptions.close();
        }
        if (mPreset != null) {
            mPreset.close();
        }
        if (mCollectionView != null) {
            mCollectionView.setWorkloadHintSink(null);
        }
        if (mAdpfSink != null) {
            mAdpfSink.close();
            mAdpfSink = null;
        }
        if (mDialogs != null) {
            mDialogs.close();
        }
        super.onDestroy();
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        return mOptions.select(item) || super.onOptionsItemSelected(item);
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
}
