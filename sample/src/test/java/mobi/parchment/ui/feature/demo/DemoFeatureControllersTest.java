// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.os.Bundle;
import android.os.Looper;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.TextView;
import java.time.Duration;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AsyncPoolWarmer;
import mobi.parchment.widget.adapterview.CarouselIndicatorView;
import mobi.parchment.widget.adapterview.MaskedCarouselView;
import mobi.parchment.widget.adapterview.ScrollState;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.fakes.RoboMenu;
import org.robolectric.fakes.RoboMenuItem;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "en-rUS-w600dp-h700dp-port-mdpi")
public final class DemoFeatureControllersTest {

    @Test
    public void coastalCarouselCoversPresetsIndicatorStylesNoteFocusParallaxAutoPlayAndDetach() {
        try (final ActivityController<Activity> host =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = host.get();
            activity.setContentView(R.layout.activity_demo);
            final Preset preset = Preset.coastalCarousel;
            final AbstractAdapterView<BaseAdapter, ?> view =
                    DemoPresetBinder.inflate(activity, preset.getOptions(), preset);
            final DemoPresetBinder binder =
                    new DemoPresetBinder(activity, view, preset.getOptions(), preset, null, null);
            try {
                shadowOf(Looper.getMainLooper()).idle();
                final CoastalCarousel carousel = binder.carousel();
                assertThat(carousel).isNotNull();
                final TextView status = activity.findViewById(R.id.demo_status);

                // Step through all 5 presets backward & forward.
                carousel.stepPreset(-1);
                assertThat(carousel.preset()).isEqualTo(MaskedCarouselView.Preset.FULL_SCREEN);
                carousel.stepPreset(1);
                assertThat(carousel.preset()).isEqualTo(MaskedCarouselView.Preset.HERO);
                carousel.setPreset(MaskedCarouselView.Preset.UNCONTAINED);
                carousel.setPreset(MaskedCarouselView.Preset.CENTERED_HERO);
                carousel.setPreset(MaskedCarouselView.Preset.MULTI_BROWSE);
                assertThat(carousel.multiBrowse()).isTrue();

                // Cycle through all 4 indicator styles.
                assertThat(carousel.cycleIndicatorStyle())
                        .isEqualTo(CarouselIndicatorView.Style.EXPANDING_PILL);
                assertThat(carousel.cycleIndicatorStyle())
                        .isEqualTo(CarouselIndicatorView.Style.SCROLLING_DOTS);
                assertThat(carousel.cycleIndicatorStyle())
                        .isEqualTo(CarouselIndicatorView.Style.SEGMENTED_BAR);
                assertThat(carousel.cycleIndicatorStyle())
                        .isEqualTo(CarouselIndicatorView.Style.WORM);
                assertThat(status.getText().toString()).contains("Worm");

                // showFocusedNote works both with focused card and via focal fallback.
                assertThat(carousel.showFocusedNote()).isTrue();
                final MaskedCarouselView<?> gallery = (MaskedCarouselView<?>) view;
                final View child = gallery.getChildAt(0);
                child.setFocusableInTouchMode(true);
                assertThat(child.requestFocus()).isTrue();
                assertThat(carousel.showFocusedNote()).isTrue();

                // Clicking unrelated view (position < 0) and unrelated checkbox is ignored.
                carousel.onClick(new View(activity));
                final CheckBox otherBox = new CheckBox(activity);
                carousel.onCheckedChanged(otherBox, false);

                // Parallax mode registers mask listener, updates telemetry, and resets note alpha
                // when disabled.
                carousel.setParallaxEnabled(true);
                gallery.scrollByPixels(180);
                shadowOf(Looper.getMainLooper()).idle();
                assertThat(carousel.maskCallbackCount()).isPositive();
                carousel.setParallaxEnabled(false);
                assertThat(carousel.isParallaxEnabled()).isFalse();

                // Auto-play drives AutoPlayProgressBridge and cleans up when disabled.
                carousel.setAutoPlayEnabled(true);
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(4500));
                assertThat(carousel.indicator()).isNotNull();
                assertThat(carousel.autoPlayController()).isNotNull();
                carousel.setAutoPlayEnabled(false);
                assertThat(carousel.lastAutoPlayPosition()).isEqualTo(-1);

                // Attach / detach / layout callbacks ignore foreign views and handle gallery.
                final View other = new View(activity);
                carousel.onViewAttachedToWindow(other);
                carousel.onViewDetachedFromWindow(other);
                carousel.onLayoutChange(other, 0, 0, 10, 10, 0, 0, 0, 0);
                carousel.onViewDetachedFromWindow(gallery);
                carousel.onViewAttachedToWindow(gallery);

                // Re-attaching gallery to window and closing binder cleans up cleanly.
                final ViewGroup parent = (ViewGroup) gallery.getParent();
                parent.removeView(gallery);
                parent.addView(gallery);
                shadowOf(Looper.getMainLooper()).idle();
            } finally {
                binder.close();
            }
        }
    }

    @Test
    public void demoPresetBinderParsesCarouselAliasesAndLegacyMultiBrowseBundle() {
        final String[][] presetCases = {
            {"multi-browse", MaskedCarouselView.Preset.MULTI_BROWSE.name()},
            {"centered hero", MaskedCarouselView.Preset.CENTERED_HERO.name()},
            {"uncontained", MaskedCarouselView.Preset.UNCONTAINED.name()},
            {"full screen", MaskedCarouselView.Preset.FULL_SCREEN.name()},
            {"hero", MaskedCarouselView.Preset.HERO.name()},
            {"unknown_alias", MaskedCarouselView.Preset.HERO.name()},
            {"   ", MaskedCarouselView.Preset.HERO.name()},
        };
        final String[][] indicatorCases = {
            {"pill", CarouselIndicatorView.Style.EXPANDING_PILL.name()},
            {"expanding-pill", CarouselIndicatorView.Style.EXPANDING_PILL.name()},
            {"dots", CarouselIndicatorView.Style.SCROLLING_DOTS.name()},
            {"scrolling_dots", CarouselIndicatorView.Style.SCROLLING_DOTS.name()},
            {"bars", CarouselIndicatorView.Style.SEGMENTED_BAR.name()},
            {"segmented", CarouselIndicatorView.Style.SEGMENTED_BAR.name()},
            {"worm", CarouselIndicatorView.Style.WORM.name()},
            {"bogus", CarouselIndicatorView.Style.WORM.name()},
            {"", CarouselIndicatorView.Style.WORM.name()},
        };
        for (int index = 0; index < indicatorCases.length; index++) {
            final String[] presetCase = presetCases[index % presetCases.length];
            final String[] indicatorCase = indicatorCases[index];
            final Intent intent =
                    new Intent()
                            .putExtra(DemoPresetBinder.EXTRA_CAROUSEL_PRESET, presetCase[0])
                            .putExtra(DemoPresetBinder.EXTRA_CAROUSEL_INDICATOR, indicatorCase[0]);
            try (final ActivityController<Activity> host =
                    Robolectric.buildActivity(Activity.class, intent).setup()) {
                final Activity activity = host.get();
                activity.setContentView(R.layout.activity_demo);
                final Preset preset = Preset.coastalCarousel;
                final AbstractAdapterView<BaseAdapter, ?> view =
                        DemoPresetBinder.inflate(activity, preset.getOptions(), preset);
                final DemoPresetBinder binder =
                        new DemoPresetBinder(
                                activity, view, preset.getOptions(), preset, null, null);
                try {
                    assertThat(binder.carousel().preset().name()).isEqualTo(presetCase[1]);
                    assertThat(binder.carousel().indicatorStyle().name())
                            .isEqualTo(indicatorCase[1]);
                } finally {
                    binder.close();
                }
            }
        }

        // Legacy saved bundle with carouselMultiBrowse boolean (and no carouselPreset string).
        for (final boolean multi : new boolean[] {true, false}) {
            final Bundle legacy = new Bundle();
            legacy.putBoolean("carouselMultiBrowse", multi);
            try (final ActivityController<Activity> host =
                    Robolectric.buildActivity(Activity.class).setup()) {
                final Activity activity = host.get();
                activity.setContentView(R.layout.activity_demo);
                final Preset preset = Preset.coastalCarousel;
                final AbstractAdapterView<BaseAdapter, ?> view =
                        DemoPresetBinder.inflate(activity, preset.getOptions(), preset);
                final DemoPresetBinder binder =
                        new DemoPresetBinder(
                                activity, view, preset.getOptions(), preset, legacy, null);
                try {
                    assertThat(binder.carousel().preset())
                            .isEqualTo(
                                    multi
                                            ? MaskedCarouselView.Preset.MULTI_BROWSE
                                            : MaskedCarouselView.Preset.HERO);
                } finally {
                    binder.close();
                }
            }
        }
    }

    @Test
    public void demoOptionsControllerCoversAllCarouselChapterAndShelvesOptionsAndDialogs() {
        // 1. Carousel preset options: syncMenu, select every item, TV dialog, preset chooser.
        try (final ActivityController<Activity> host =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = host.get();
            activity.setContentView(R.layout.activity_demo);
            final Preset preset = Preset.coastalCarousel;
            final PlaygroundOptions opts = preset.getOptions();
            final AbstractAdapterView<BaseAdapter, ?> view =
                    DemoPresetBinder.inflate(activity, opts, preset);
            final DemoPresetBinder binder =
                    new DemoPresetBinder(activity, view, opts, preset, null, null);
            final DemoDialogsController dialogs =
                    new DemoDialogsController(
                            activity, view, opts, preset, binder.carousel(), false, null);
            final DemoOptionsController options =
                    new DemoOptionsController(
                            activity, binder.carousel(), null, false, dialogs.scrollToDialog());
            try {
                final Menu menu = new RoboMenu(activity);
                activity.getMenuInflater().inflate(R.menu.demo, menu);
                options.syncMenu(menu);
                assertThat(menu.findItem(R.id.demo_carousel_preset).isVisible()).isTrue();
                assertThat(menu.findItem(R.id.demo_winter_opening).isVisible()).isFalse();

                // Select every carousel toggle + indicator + preset + scroll + unknown item.
                final int[] menuIds = {
                    R.id.demo_carousel_vertical,
                    R.id.demo_carousel_circular,
                    R.id.demo_carousel_autoplay,
                    R.id.demo_carousel_indicator_style,
                    R.id.demo_carousel_tap_focus,
                    R.id.demo_carousel_parallax,
                    R.id.demo_scroll_to,
                };
                for (final int id : menuIds) {
                    final MenuItem item = menu.findItem(id);
                    assertThat(options.select(item)).isTrue();
                }
                assertThat(options.select(new RoboMenuItem(999_999))).isFalse();
                dialogs.scrollToDialog().dismiss();

                // Open TV options via click, reopen to dismiss previous, choose Preset (index 0),
                // then pick a preset from the single-choice dialog.
                options.onClick(new View(activity));
                final AlertDialog first = ShadowAlertDialog.getLatestAlertDialog();
                assertThat(first.isShowing()).isTrue();
                options.show();
                assertThat(first.isShowing()).isFalse();
                final AlertDialog tvMenu = ShadowAlertDialog.getLatestAlertDialog();
                shadowOf(tvMenu).clickOnItem(0);

                final AlertDialog presetChooser = ShadowAlertDialog.getLatestAlertDialog();
                assertThat(presetChooser.isShowing()).isTrue();
                shadowOf(presetChooser)
                        .clickOnItem(MaskedCarouselView.Preset.UNCONTAINED.ordinal());
                assertThat(binder.carousel().preset())
                        .isEqualTo(MaskedCarouselView.Preset.UNCONTAINED);

                // Out-of-bounds dialog click dismisses cleanly without crashing.
                final Dialog dummy = new AlertDialog.Builder(activity).create();
                options.onClick(dummy, -1);
                options.onClick(dummy, 999);
            } finally {
                options.close();
                dialogs.close();
                binder.close();
            }
        }

        // 2. ChapterMosaics + CoastalShelves option visibility and labels.
        try (final ActivityController<Activity> host =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = host.get();
            activity.setContentView(R.layout.activity_demo);
            final Preset preset = Preset.chapterMosaics;
            final AbstractAdapterView<BaseAdapter, ?> view =
                    DemoPresetBinder.inflate(activity, preset.getOptions(), preset);
            final DemoPresetBinder binder =
                    new DemoPresetBinder(activity, view, preset.getOptions(), preset, null, null);
            final Dialog scrollTo = new AlertDialog.Builder(activity).create();
            final DemoOptionsController options =
                    new DemoOptionsController(activity, null, binder.chapters(), true, scrollTo);
            try {
                final Menu menu = new RoboMenu(activity);
                activity.getMenuInflater().inflate(R.menu.demo, menu);
                options.syncMenu(menu);
                assertThat(menu.findItem(R.id.demo_winter_opening).isVisible()).isTrue();
                assertThat(menu.findItem(R.id.demo_scroll_to).getTitle().toString())
                        .isEqualTo(activity.getString(R.string.coastal_go_to));
                assertThat(options.select(menu.findItem(R.id.demo_winter_opening))).isTrue();
                options.show();
                final AlertDialog shown = ShadowAlertDialog.getLatestAlertDialog();
                assertThat(shown.isShowing()).isTrue();
            } finally {
                options.close();
                scrollTo.dismiss();
                binder.close();
            }
        }
    }

    @Test
    public void pixelScrollControlsCoversButtonsCallbacksAttachDetachAndIdempotentClose() {
        try (final ActivityController<Activity> host =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = host.get();
            activity.setContentView(R.layout.activity_demo);
            final Preset preset = Preset.pixelControls;
            final AbstractAdapterView<BaseAdapter, ?> view =
                    DemoPresetBinder.inflate(activity, preset.getOptions(), preset);
            final DemoPresetBinder binder =
                    new DemoPresetBinder(activity, view, preset.getOptions(), preset, null, null);
            try {
                shadowOf(Looper.getMainLooper()).idle();
                final TextView readout = activity.findViewById(R.id.demo_motion);

                activity.findViewById(R.id.pixel_forward).performClick();
                assertThat(readout.getText().toString()).isNotEmpty();
                activity.findViewById(R.id.pixel_backward).performClick();
                activity.findViewById(R.id.pixel_place).performClick();
                activity.findViewById(R.id.pixel_stop).performClick();

                // Direct PixelScrollControls lifecycle: detach, reattach, scroll, layout, double
                // close, and attach after close.
                final View controls = activity.findViewById(R.id.pixel_forward).getRootView();
                final PixelScrollControls direct = new PixelScrollControls(view, controls, readout);
                final View unrelated = new View(activity);
                direct.onViewDetachedFromWindow(unrelated);
                direct.onViewAttachedToWindow(unrelated);
                direct.onViewDetachedFromWindow(view);
                direct.onViewAttachedToWindow(view);
                direct.onGlobalLayout();
                direct.onScrolled(view, 12);
                direct.onScrollStateChanged(view, ScrollState.idle);
                direct.close();
                direct.close();
                direct.onViewAttachedToWindow(view);
            } finally {
                binder.close();
            }
        }

        // JustifiedPrints clearLoads executes cleanly and non-justified clearLoads is a no-op.
        try (final ActivityController<Activity> host =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = host.get();
            activity.setContentView(R.layout.activity_demo);
            final Preset preset = Preset.justifiedPrints;
            final AbstractAdapterView<BaseAdapter, ?> view =
                    DemoPresetBinder.inflate(activity, preset.getOptions(), preset);
            final AsyncPoolWarmer warmer = new AsyncPoolWarmer(activity);
            final DemoPresetBinder binder =
                    new DemoPresetBinder(activity, view, preset.getOptions(), preset, null, warmer);
            binder.clearLoads();
            binder.close();
            warmer.close();
        }
    }

    @Test
    public void chapterPrintsCoastalShelvesAndDemoDialogsCoverLifecycleAndEdgeBranches() {
        // 1. ChapterPrints: rebinding scrubber, toggling extra print, detach, and double close.
        try (final ActivityController<Activity> host =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = host.get();
            activity.setContentView(R.layout.activity_demo);
            final Preset preset = Preset.chapterMosaics;
            final AbstractAdapterView<BaseAdapter, ?> view =
                    DemoPresetBinder.inflate(activity, preset.getOptions(), preset);
            final DemoPresetBinder binder =
                    new DemoPresetBinder(activity, view, preset.getOptions(), preset, null, null);
            try {
                shadowOf(Looper.getMainLooper()).idle();
                final ChapterPrints chapters = binder.chapters();
                assertThat(chapters).isNotNull();
                final mobi.parchment.widget.adapterview.SectionScrubber scrubber =
                        activity.findViewById(R.id.chapter_seek);
                // Re-binding scrubber closes previous navigation cleanly.
                chapters.bindScrubber(scrubber);
                assertThat(chapters.hasStableIds()).isTrue();

                // Toggle extra print on and off; fire global layout before and after close.
                chapters.toggleExtraPrint();
                assertThat(chapters.hasExtraPrint()).isTrue();
                chapters.onGlobalLayout();
                chapters.toggleExtraPrint();
                assertThat(chapters.hasExtraPrint()).isFalse();

                // Detach ignores foreign view, cleans up on grid detach; close is idempotent.
                chapters.onViewAttachedToWindow(view);
                chapters.onViewDetachedFromWindow(new View(activity));
                chapters.onViewDetachedFromWindow(view);
                chapters.close();
                chapters.close();
                chapters.onGlobalLayout();
            } finally {
                binder.close();
            }
        }

        // 2. CoastalShelves: openFocusedFieldNote guard branches and recycled row binding.
        try (final ActivityController<Activity> host =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = host.get();
            activity.setContentView(R.layout.activity_demo);
            final Preset preset = Preset.coastalShelves;
            final AbstractAdapterView<BaseAdapter, ?> view =
                    DemoPresetBinder.inflate(activity, preset.getOptions(), preset);
            final AsyncPoolWarmer warmer = new AsyncPoolWarmer(activity);
            final DemoPresetBinder binder =
                    new DemoPresetBinder(activity, view, preset.getOptions(), preset, null, warmer);
            try {
                shadowOf(Looper.getMainLooper()).idle();
                final CoastalShelves shelves = binder.shelves();
                assertThat(shelves).isNotNull();
                assertThat(shelves.openFocusedFieldNote(null)).isFalse();
                assertThat(shelves.openFocusedFieldNote(new View(activity))).isFalse();

                // View with focus on a child that has no R.id.coastal_note returns false.
                final android.widget.FrameLayout container =
                        new android.widget.FrameLayout(activity);
                final View plain = new View(activity);
                plain.setFocusableInTouchMode(true);
                container.addView(plain);
                assertThat(plain.requestFocus()).isTrue();
                assertThat(shelves.openFocusedFieldNote(container)).isFalse();

                // Binding a recycled shelf row reuses its holder cleanly.
                final View first = shelves.getView(0, null, container);
                final View recycled = shelves.getView(1, first, container);
                assertThat(recycled).isSameAs(first);
                final mobi.parchment.widget.adapterview.SharedRowPoolProvider provider =
                        shelves.getItem(0);
                final BaseAdapter shelfAdapter = shelves.getItem(0);
                assertThat(provider.getSharedRowPool(1)).isNull();
                assertThat(shelfAdapter.hasStableIds()).isTrue();
            } finally {
                binder.close();
                warmer.close();
            }
        }

        // 3. DemoDialogsController: restored open dialogs, invalid & valid scroll positions, copy.
        try (final ActivityController<Activity> host =
                Robolectric.buildActivity(Activity.class).setup()) {
            final Activity activity = host.get();
            activity.setContentView(R.layout.activity_demo);
            final Preset preset = Preset.listView;
            final AbstractAdapterView<BaseAdapter, ?> view =
                    DemoPresetBinder.inflate(activity, preset.getOptions(), preset);
            final DemoPresetBinder binder =
                    new DemoPresetBinder(activity, view, preset.getOptions(), preset, null, null);
            final Bundle saved = new Bundle();
            saved.putBoolean("isXmlShown", true);
            saved.putBoolean("isScrollToShown", true);
            saved.putString("scrollToPosition", "2");
            final DemoDialogsController dialogs =
                    new DemoDialogsController(
                            activity, view, preset.getOptions(), preset, null, false, saved);
            try {
                shadowOf(Looper.getMainLooper()).idle();
                assertThat(dialogs.isShowing()).isTrue();
                final AlertDialog scrollTo = (AlertDialog) dialogs.scrollToDialog();
                final android.widget.EditText input =
                        scrollTo.findViewById(R.id.demo_scroll_to_position);

                // Non-numeric and out-of-range inputs show validation error without dismissing.
                input.setText("not-a-number");
                scrollTo.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                assertThat(input.getError()).isNotNull();
                assertThat(scrollTo.isShowing()).isTrue();

                input.setText("9999");
                scrollTo.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                assertThat(input.getError()).isNotNull();

                // Neutral button reveals immediately and dismisses.
                input.setText("2");
                scrollTo.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
                assertThat(scrollTo.isShowing()).isFalse();

                // Positive button smooth-scrolls to position and updates receipt.
                scrollTo.show();
                shadowOf(Looper.getMainLooper()).idle();
                input.setText("4");
                scrollTo.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                shadowOf(Looper.getMainLooper()).idle();

                final Bundle out = new Bundle();
                dialogs.save(out);
                assertThat(out.getString("scrollToPosition")).isEqualTo("4");
            } finally {
                dialogs.close();
                binder.close();
            }
        }
    }
}
