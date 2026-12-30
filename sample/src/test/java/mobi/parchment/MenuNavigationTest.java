// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.RadioGroup;
import android.widget.TextView;
import java.time.Duration;
import mobi.parchment.data.AtlasWalk;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.playground.PatternOption;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.Preset;
import mobi.parchment.playground.ViewKind;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.MaskedCarouselView;
import mobi.parchment.widget.adapterview.OnScrollListener;
import mobi.parchment.widget.adapterview.ScrollItemState;
import mobi.parchment.widget.adapterview.ScrollState;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

@RunWith(RobolectricTestRunner.class)
public class MenuNavigationTest {

    @Test
    public void eachNamedCardOpensItsOwnDemoDirectly() {
        final CatalogActivity menu = GalleryDriver.search().get();
        for (final Preset preset : Preset.values()) {
            final String title = menu.getString(preset.getTitleResourceId());
            final View card = GalleryDriver.card(menu, title);
            assertThat(card.isFocusable()).isTrue();
            assertThat(card.getContentDescription().toString())
                    .contains(title, menu.getString(preset.getDescriptionResourceId()));
            card.performClick();
            final Intent example = shadowOf(menu).getNextStartedActivity();
            assertThat(example.getComponent().getClassName())
                    .isEqualTo(DemoActivity.class.getName());
            assertThat(example.getStringExtra("preset")).isEqualTo(preset.name());
            assertThat(example.hasExtra("options")).isFalse();
        }
    }

    @Test
    public void aNamedExampleKeepsItsLayoutAndSnapRulesAcrossRecreation() {
        final CatalogActivity menu = GalleryDriver.search().get();
        GalleryDriver.card(menu, menu.getString(Preset.snapping.getTitleResourceId()))
                .performClick();
        final Intent example = shadowOf(menu).getNextStartedActivity();
        final PlaygroundOptions conflicting =
                new PlaygroundOptions.Builder()
                        .viewKind(ViewKind.gridView)
                        .isCircularScroll(true)
                        .build();
        example.putExtras(SampleNavigator.intent(menu, SampleDestination.demo(conflicting)));

        final ActivityController<DemoActivity> demo =
                Robolectric.buildActivity(DemoActivity.class, example).setup();
        demo.recreate();
        assertThat(demo.get().getTitle()).isEqualTo(menu.getString(R.string.preset_snapping));
        assertThat(demo.get().<View>findViewById(R.id.parchment_view)).isInstanceOf(ListView.class);
        final String xml = showXml(demo.get());
        assertThat(xml)
                .contains("parchment_snapToPosition=\"true\"", "parchment_snapPosition=\"center\"")
                .doesNotContain("parchment_isCircularScroll");
    }

    @Test
    public void customSetupRunsTheLayoutAndRulesChosenInTheDesigner() {
        final MenuActivity menu = Robolectric.buildActivity(MenuActivity.class).setup().get();
        menu.findViewById(R.id.open_custom).performClick();
        final Intent editor = shadowOf(menu).getNextStartedActivity();
        assertThat(editor.getComponent().getClassName())
                .isEqualTo(PlaygroundActivity.class.getName());
        final ActivityController<PlaygroundActivity> designer =
                Robolectric.buildActivity(PlaygroundActivity.class, editor).setup();
        final PlaygroundActivity form = designer.get();
        form.<RadioGroup>findViewById(R.id.playground_view_kind)
                .check(R.id.playground_view_kind_grid_pattern_view);
        form.<RadioGroup>findViewById(R.id.playground_orientation)
                .check(R.id.playground_orientation_vertical);
        form.<RadioGroup>findViewById(R.id.playground_pattern)
                .check(R.id.playground_pattern_mosaic);
        form.findViewById(R.id.playground_circular_scroll).performClick();
        designer.recreate();
        designer.get().findViewById(R.id.playground_show).performClick();

        final Intent preview = shadowOf(designer.get()).getNextStartedActivity();
        assertThat(PlaygroundOptions.fromBundle(preview.getBundleExtra("options")).getPattern())
                .isEqualTo(PatternOption.mosaic);
        final DemoActivity demo =
                Robolectric.buildActivity(DemoActivity.class, preview).setup().get();
        assertThat(demo.<View>findViewById(R.id.parchment_view))
                .isInstanceOf(GridPatternView.class);
        assertThat(showXml(demo))
                .contains(
                        "parchment_orientation=\"vertical\"",
                        "parchment_isCircularScroll=\"true\"");
        assertThat(Preset.gridPatternView.getOptions().isCircularScroll()).isFalse();
    }

    @Test
    public void galleryCardOpensTheFirstWalk() {
        final MenuActivity menu = Robolectric.buildActivity(MenuActivity.class).setup().get();
        menu.findViewById(R.id.open_atlas).performClick();
        final Intent gallery = shadowOf(menu).getNextStartedActivity();
        assertThat(gallery.getComponent().getClassName())
                .isEqualTo(ParallaxGalleryActivity.class.getName());
        assertThat(gallery.getStringExtra("walk")).isEqualTo(AtlasWalk.PASSAGE.name());
    }

    @Test
    @Config(qualifiers = "w393dp-h873dp-port-mdpi")
    public void scrollingThePatternGridShowsThreeArrangementsTwiceAcrossAllPrints() {
        final Intent example =
                SampleNavigator.intent(
                        RuntimeEnvironment.getApplication(),
                        SampleDestination.demo(Preset.gridPatternView));
        final DemoActivity demo =
                Robolectric.buildActivity(DemoActivity.class, example).setup().get();
        final GridPatternView<?> grid = demo.findViewById(R.id.parchment_view);
        assertThat(grid.getChildCount()).isGreaterThanOrEqualTo(4);
        assertThat(grid.canScrollHorizontally(1)).isTrue();
        final Point[] sizes = new Point[grid.getCount()];
        final Rect bounds = new Rect();
        int pages = 0;
        do {
            for (int index = 0; index < grid.getChildCount(); index++) {
                final View print = grid.getChildAt(index);
                print.getHitRect(bounds);
                if (bounds.intersects(0, 0, grid.getWidth(), grid.getHeight())) {
                    sizes[grid.getPositionForView(print)] =
                            new Point(print.getWidth(), print.getHeight());
                }
            }
            assertThat(++pages).isLessThanOrEqualTo(grid.getCount());
        } while (grid.performAccessibilityAction(
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null));
        assertThat(sizes).hasSize(18).doesNotContainNull();
        // The opening columns break at different heights.
        assertThat(sizes[0].x).isGreaterThan(sizes[2].x);
        assertThat(sizes[0].y).isGreaterThan(sizes[1].y);
        assertThat(sizes[2].y).isLessThan(sizes[3].y);
        // Both bands span the group. The next portrait spans its full height.
        assertThat(sizes[4].x).isEqualTo(sizes[5].x).isGreaterThan(sizes[0].x);
        assertThat(sizes[4].y).isLessThan(sizes[5].y);
        assertThat(sizes[6].y).isGreaterThan(sizes[5].y);
        assertThat(sizes[7]).isEqualTo(sizes[8]);
        for (int position = 0; position < 9; position++) {
            assertThat(sizes[position + 9]).isEqualTo(sizes[position]);
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-port-mdpi")
    public void narrowHomeAtLargeTypeFitsEveryCardAndScrollsToTheLastOne() {
        RuntimeEnvironment.setFontScale(2f);
        final MenuActivity menu = Robolectric.buildActivity(MenuActivity.class).setup().get();
        final ViewGroup items = menu.findViewById(R.id.menu_items);
        final View scroll = menu.findViewById(R.id.menu_scroll);
        assertThat(items.getHeight()).isGreaterThan(scroll.getHeight());
        assertThat(items.getWidth()).isEqualTo(scroll.getWidth());
        for (int index = 0; index < items.getChildCount(); index++) {
            final View row = items.getChildAt(index);
            final TextView description = row.findViewById(R.id.menu_row_description);
            if (description != null) {
                final int lines = description.getLayout().getLineCount();
                assertThat(description.getLayout().getLineEnd(lines - 1))
                        .isEqualTo(description.length());
                assertThat(description.getHeight())
                        .isGreaterThanOrEqualTo(description.getLayout().getHeight());
                assertThat(row.getRight()).isLessThanOrEqualTo(items.getWidth());
            }
        }
        assertThat(scroll.canScrollVertically(1)).isTrue();
    }

    @Test
    public void pagerIndicatorShowsThePendingAndCommittedPlateSeparately() {
        final CatalogActivity menu = GalleryDriver.search().get();
        GalleryDriver.card(menu, menu.getString(Preset.viewPager.getTitleResourceId()))
                .performClick();
        final DemoActivity demo =
                Robolectric.buildActivity(
                                DemoActivity.class, shadowOf(menu).getNextStartedActivity())
                        .setup()
                        .get();
        final ListView<?> pager = demo.findViewById(R.id.parchment_view);
        final TextView indicator = demo.findViewById(R.id.demo_motion);
        assertThat(indicator.getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(indicator.getText().toString()).isEqualTo("Current 0 · Target 0 · Settled 0");
        pager.smoothScrollToPosition(6);
        assertThat(indicator.getText().toString()).isEqualTo("Current 0 · Target 6 · Settled 0");
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
        assertThat(indicator.getText().toString()).isEqualTo("Current 6 · Target 6 · Settled 6");
    }

    @Test
    public void pixelControlsShowTheConsumedNudgeAndPlaceARealPrintAtTheReadingEdge() {
        final CatalogActivity menu = GalleryDriver.search().get();
        GalleryDriver.card(menu, "Pixel controls").performClick();
        final DemoActivity demo =
                Robolectric.buildActivity(
                                DemoActivity.class, shadowOf(menu).getNextStartedActivity())
                        .setup()
                        .get();
        demo.findViewById(R.id.pixel_forward).performClick();
        final TextView readout = demo.findViewById(R.id.demo_motion);
        assertThat(readout.getText().toString()).contains("Offset 48 px", "Last nudge 48 px");
        demo.findViewById(R.id.pixel_place).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        final GridPatternView<?> grid = demo.findViewById(R.id.parchment_view);
        View tile = null;
        for (int index = 0; index < grid.getChildCount(); index++) {
            final View drawn = grid.getChildAt(index);
            if (grid.getPositionForView(drawn) == 6) tile = drawn;
        }
        assertThat(tile).isNotNull();
        assertThat(tile.getTop() - grid.getPaddingTop()).isEqualTo(24);
        assertThat(readout.getText().toString())
                .contains("Offset " + grid.getScrollOffsetPixels() + " px");
    }

    @Test
    @Config(qualifiers = "mdpi")
    public void adaptiveGalleryReflowsAtTheAdvertisedMinimumAndExportsItsXml() {
        final CatalogActivity menu = GalleryDriver.search().get();
        GalleryDriver.card(menu, "Adaptive grid").performClick();
        final Intent example = shadowOf(menu).getNextStartedActivity();
        final DemoActivity demo =
                Robolectric.buildActivity(DemoActivity.class, example).setup().get();
        final ViewGroup gallery = demo.findViewById(R.id.parchment_view);
        final int padding = gallery.getPaddingLeft() + gallery.getPaddingRight();
        final int threeColumns = padding + 3 * 120 + 2 * 8;
        resizeGallery(gallery, threeColumns - 1);
        assertThat(gallery.getChildAt(2).getTop()).isGreaterThan(gallery.getChildAt(0).getTop());
        resizeGallery(gallery, threeColumns);
        assertThat(gallery.getChildAt(2).getTop()).isEqualTo(gallery.getChildAt(0).getTop());
        assertThat(showXml(demo))
                .contains("parchment_minLaneSize=\"120dp\"")
                .doesNotContain("parchment_numberOfViewsPerCell");
    }

    @Test
    @Config(qualifiers = "w393dp-h873dp-port-mdpi")
    public void editingAutumnKeepsTheWinterLeadThroughRecreationAndUpdatesThePrintRange() {
        final CatalogActivity menu = GalleryDriver.search().get();
        GalleryDriver.card(menu, "Chapter mosaics").performClick();
        final ActivityController<DemoActivity> controller =
                Robolectric.buildActivity(
                                DemoActivity.class, shadowOf(menu).getNextStartedActivity())
                        .setup();
        final DemoActivity demo = controller.get();
        final GridPatternView<?> gallery = demo.findViewById(R.id.parchment_view);
        final long winter = gallery.getItemIdAtPosition(4);
        assertWinterLead(gallery, 4, winter);
        final TextView edit = demo.findViewById(R.id.demo_edit_chapter);
        assertThat(edit.getText().toString()).isEqualTo("Add Autumn print");
        edit.performClick();
        assertThat(gallery.getCount()).isEqualTo(9);
        assertFullyVisible(assertWinterLead(gallery, 5, winter));
        shadowOf(demo).clickMenuItem(R.id.demo_scroll_to);
        shadowOf(Looper.getMainLooper()).idle();
        final Dialog jump = ShadowDialog.getLatestDialog();
        final TextView range = jump.findViewById(R.id.demo_position_range);
        assertThat(range.getText().toString()).isEqualTo("Enter a position from 0 to 8");
        jump.dismiss();

        controller.recreate();
        final DemoActivity restored = controller.get();
        final GridPatternView<?> restoredGallery = restored.findViewById(R.id.parchment_view);
        final TextView remove = restored.findViewById(R.id.demo_edit_chapter);
        assertThat(remove.getText().toString()).isEqualTo("Remove Autumn print");
        assertWinterLead(restoredGallery, 5, winter);
        remove.performClick();
        assertThat(restoredGallery.getCount()).isEqualTo(8);
        assertFullyVisible(assertWinterLead(restoredGallery, 4, winter));
        assertThat(showXml(restored)).contains("setPatternChapterStarts");
    }

    @Test
    @Config(qualifiers = "w393dp-h873dp-port-mdpi")
    public void winterOpeningMenuFollowsTheSamePrintAfterAnAutumnInsertion() {
        final CatalogActivity menu = GalleryDriver.search().get();
        GalleryDriver.card(menu, "Chapter mosaics").performClick();
        final DemoActivity demo =
                Robolectric.buildActivity(
                                DemoActivity.class, shadowOf(menu).getNextStartedActivity())
                        .setup()
                        .get();
        final GridPatternView<?> gallery = demo.findViewById(R.id.parchment_view);
        final ViewGroup.LayoutParams compact = gallery.getLayoutParams();
        compact.height = 300;
        gallery.setLayoutParams(compact);
        shadowOf(Looper.getMainLooper()).idle();
        final long opening = gallery.getItemIdAtPosition(4);
        final TextView edit = demo.findViewById(R.id.demo_edit_chapter);
        edit.performClick();
        shadowOf(Looper.getMainLooper()).idle();
        gallery.setSelection(0);
        shadowOf(Looper.getMainLooper()).idle();
        shadowOf(demo).clickMenuItem(R.id.demo_winter_opening);
        shadowOf(Looper.getMainLooper()).idleFor(5, java.util.concurrent.TimeUnit.SECONDS);
        final View winter = assertWinterLead(gallery, 5, opening);
        final int viewport =
                gallery.getHeight() - gallery.getPaddingTop() - gallery.getPaddingBottom();
        assertThat(winter.getTop()).isEqualTo(gallery.getPaddingTop() + viewport / 4);
    }

    @Test
    @Config(qualifiers = "w393dp-h873dp-port-mdpi")
    public void chapterSliderReachesBothOpeningsAndFollowsTheEditedWinterStart() {
        final CatalogActivity menu = GalleryDriver.search().get();
        GalleryDriver.card(menu, "Chapter mosaics").performClick();
        final DemoActivity demo =
                Robolectric.buildActivity(
                                DemoActivity.class, shadowOf(menu).getNextStartedActivity())
                        .setup()
                        .get();
        final GridPatternView<?> gallery = demo.findViewById(R.id.parchment_view);
        final mobi.parchment.widget.adapterview.SectionScrubber bar =
                demo.findViewById(R.id.chapter_seek);
        final ViewGroup.LayoutParams compact = gallery.getLayoutParams();
        compact.height = 300;
        gallery.setLayoutParams(compact);
        shadowOf(Looper.getMainLooper()).idle();
        final long winter = gallery.getItemIdAtPosition(4);
        assertThat(
                        bar.performAccessibilityAction(
                                android.view.accessibility.AccessibilityNodeInfo
                                        .ACTION_SCROLL_FORWARD,
                                null))
                .isTrue();
        assertThat(assertWinterLead(gallery, 4, winter).getTop())
                .isEqualTo(gallery.getPaddingTop());
        demo.findViewById(R.id.demo_edit_chapter).performClick();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertThat(bar.scrubToKey(9)).isTrue();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(gallery.getFirstVisiblePosition()).isZero();
        assertThat(bar.scrubToKey(12)).isTrue();
        assertThat(assertWinterLead(gallery, 5, winter).getTop())
                .isEqualTo(gallery.getPaddingTop());
        assertThat(bar.getCurrentSection().getLabel()).isEqualTo("Winter");

        final GalleryListener other = new GalleryListener();
        gallery.setOnScrollListener(other);
        gallery.scrollToPositionWithOffset(0, 0);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(gallery.getFirstVisiblePosition()).isZero();
        assertThat(other.mSnapshots).isPositive();
        assertThat(bar.getCurrentSection().getLabel()).isEqualTo("Autumn");
    }

    private static final class GalleryListener implements OnScrollListener {
        int mSnapshots;

        @Override
        public void onScrollItemsChanged(
                final AbstractAdapterView<?, ?> view, final ScrollItemState state) {
            mSnapshots++;
        }

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {}

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState state) {}
    }

    private static View assertWinterLead(
            final GridPatternView<?> gallery, final int position, final long stableId) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        assertThat(gallery.getItemIdAtPosition(position)).isEqualTo(stableId);
        for (int index = 0; index < gallery.getChildCount(); index++) {
            final View print = gallery.getChildAt(index);
            if (gallery.getPositionForView(print) != position) continue;
            assertThat(print.getContentDescription().toString())
                    .isEqualTo("Winter, print 1, Spruce Reach");
            final AccessibilityNodeInfo.CollectionItemInfo item =
                    print.createAccessibilityNodeInfo().getCollectionItemInfo();
            assertThat(item.getColumnIndex()).isZero();
            assertThat(item.getColumnSpan()).isEqualTo(3);
            assertThat(item.getRowSpan()).isEqualTo(4);
            return print;
        }
        throw new AssertionError("Winter lead missing at adapter position " + position);
    }

    private static void assertFullyVisible(final View print) {
        final Rect visible = new Rect();
        assertThat(print.getLocalVisibleRect(visible)).isTrue();
        assertThat(visible).isEqualTo(new Rect(0, 0, print.getWidth(), print.getHeight()));
    }

    private static void resizeGallery(final ViewGroup gallery, final int width) {
        final int height = 640;
        gallery.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        gallery.layout(0, 0, width, height);
    }

    @Test
    @Config(qualifiers = "mdpi")
    public void featuredPrintsKeepsItsHeadingFullWidthAndMovesTheNextPrintAsThePaneNarrows() {
        final CatalogActivity menu = GalleryDriver.search().get();
        GalleryDriver.card(menu, "Featured prints").performClick();
        final Intent example = shadowOf(menu).getNextStartedActivity();
        final DemoActivity demo =
                Robolectric.buildActivity(DemoActivity.class, example).setup().get();
        final ViewGroup grid = demo.findViewById(R.id.parchment_view);
        final int padding = grid.getPaddingLeft() + grid.getPaddingRight();
        final int threeColumns = padding + 3 * 120 + 2 * 8;
        resizeGallery(grid, threeColumns);
        final TextView heading = (TextView) grid.getChildAt(0);
        assertThat(heading.getText().toString()).isEqualTo("New arrivals");
        assertThat(heading.getWidth()).isEqualTo(threeColumns - padding);
        final View featured = grid.getChildAt(1);
        final View ordinary = grid.getChildAt(2);
        assertThat(featured.getTop()).isEqualTo(ordinary.getTop());
        assertThat(featured.getWidth()).isEqualTo(2 * ordinary.getWidth() + 8);

        resizeGallery(grid, threeColumns - 1);
        assertThat(grid.getChildAt(2).getTop()).isGreaterThan(grid.getChildAt(1).getTop());
        assertThat(showXml(demo)).contains("setSpanSizeLookup");
    }

    @Test
    @Config(qualifiers = "w393dp-h873dp-port-mdpi")
    public void masonryPrintsUsesArtworkDimensionsAndFillsTheShorterColumn() {
        final CatalogActivity menu = GalleryDriver.search().get();
        GalleryDriver.card(menu, "Masonry prints").performClick();
        final DemoActivity demo =
                Robolectric.buildActivity(
                                DemoActivity.class, shadowOf(menu).getNextStartedActivity())
                        .setup()
                        .get();
        final ViewGroup gallery = demo.findViewById(R.id.parchment_view);
        resizeGallery(gallery, 300);
        final View first = gallery.getChildAt(0);
        final View second = gallery.getChildAt(1);
        final View third = gallery.getChildAt(2);
        assertThat(first.getTop()).isEqualTo(second.getTop());
        assertThat(first.getHeight()).isEqualTo(Math.round(first.getWidth() * 724f / 480f));
        assertThat(second.getHeight()).isEqualTo(Math.round(second.getWidth() * 724f / 510f));
        assertThat(third.getLeft()).isEqualTo(second.getLeft());
        assertThat(third.getTop()).isEqualTo(second.getBottom() + 8);
        assertThat(showXml(demo))
                .contains("MasonryGridView", "parchment_numberOfViewsPerCell=\"2\"");
    }

    @Test
    @Config(qualifiers = "w393dp-h873dp-port-mdpi")
    public void justifiedPrintsFitTheRowAndRegroupWhenTheGalleryNarrows() {
        final CatalogActivity menu = GalleryDriver.search().get();
        GalleryDriver.card(menu, "Justified prints").performClick();
        final DemoActivity demo =
                Robolectric.buildActivity(
                                DemoActivity.class, shadowOf(menu).getNextStartedActivity())
                        .setup()
                        .get();
        final ViewGroup gallery = demo.findViewById(R.id.parchment_view);
        resizeGallery(gallery, 430);
        final int wideCount = checkFirstPhotoRow(gallery);
        assertThat(wideCount).isGreaterThan(1);
        resizeGallery(gallery, 225);
        assertThat(checkFirstPhotoRow(gallery)).isLessThan(wideCount);
        assertThat(showXml(demo)).contains("JustifiedGridView", "parchment_targetRowHeight=");
    }

    @Test
    @Config(qualifiers = "w600dp-h700dp-port-mdpi")
    public void coastalCarouselOpensAPreviewNoteAndRestoresTheMultiBrowseArrangement() {
        final CatalogActivity menu = GalleryDriver.search().get();
        GalleryDriver.card(menu, "Coastal carousel").performClick();
        final ActivityController<DemoActivity> screen =
                Robolectric.buildActivity(
                                DemoActivity.class, shadowOf(menu).getNextStartedActivity())
                        .setup();
        final DemoActivity demo = screen.get();
        final MaskedCarouselView<?> gallery = demo.findViewById(R.id.parchment_view);
        final TextView selector = demo.findViewById(R.id.demo_edit_chapter);
        final View preview = gallery.getChildAt(1);
        assertThat(preview.getWidth()).isEqualTo(48);
        final View note = preview.findViewById(R.id.coastal_note);
        final Rect hit = new Rect();
        assertThat(note.getLocalVisibleRect(hit)).isTrue();
        assertThat(hit.width()).isEqualTo(48);
        assertThat(note.requestFocusFromTouch()).isTrue();
        assertThat(gallery.findFocus()).isSameAs(note);
        assertThat(note.getContentDescription().toString())
                .contains(gallery.getItemAtPosition(1).toString());
        assertThat(note.performClick()).isTrue();
        assertThat(demo.<TextView>findViewById(R.id.demo_status).getText().toString())
                .isEqualTo(demo.getResources().getStringArray(R.array.atlas_notes)[1]);
        assertThat(selector.getText().toString()).isEqualTo("Preset: Hero");
        assertThat(selector.performClick()).isTrue();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(gallery.getPreset()).isEqualTo(MaskedCarouselView.Preset.MULTI_BROWSE);
        assertThat(selector.getText().toString()).isEqualTo("Preset: Multi-browse");
        assertThat(gallery.getChildAt(0).getWidth()).isEqualTo(gallery.getChildAt(1).getWidth());
        assertThat(showXml(demo))
                .contains("MaskedCarouselView", "parchment_carouselPreset=\"multiBrowse\"");
        ShadowDialog.getLatestDialog().dismiss();
        screen.recreate();
        final DemoActivity restored = screen.get();
        final MaskedCarouselView<?> restoredGallery = restored.findViewById(R.id.parchment_view);
        final TextView restoredSelector = restored.findViewById(R.id.demo_edit_chapter);
        assertThat(restoredGallery.getPreset()).isEqualTo(MaskedCarouselView.Preset.MULTI_BROWSE);
        assertThat(restoredSelector.getText().toString()).isEqualTo("Preset: Multi-browse");
        assertThat(restoredSelector.performClick()).isTrue();
        assertThat(restoredGallery.getPreset()).isEqualTo(MaskedCarouselView.Preset.CENTERED_HERO);
        assertThat(restoredSelector.getText().toString()).isEqualTo("Preset: Centered hero");
        assertThat(restoredSelector.performClick()).isTrue();
        assertThat(restoredGallery.getPreset()).isEqualTo(MaskedCarouselView.Preset.UNCONTAINED);
        assertThat(restoredSelector.getText().toString()).isEqualTo("Preset: Uncontained");
        assertThat(restoredSelector.performClick()).isTrue();
        assertThat(restoredGallery.getPreset()).isEqualTo(MaskedCarouselView.Preset.FULL_SCREEN);
        assertThat(restoredSelector.getText().toString()).isEqualTo("Preset: Full screen");
        assertThat(restoredSelector.performClick()).isTrue();
        assertThat(restoredGallery.getPreset()).isEqualTo(MaskedCarouselView.Preset.HERO);
        assertThat(restoredSelector.getText().toString()).isEqualTo("Preset: Hero");
        assertThat(showXml(restored)).contains("parchment_carouselPreset=\"hero\"");
    }

    private static int checkFirstPhotoRow(final ViewGroup gallery) {
        final View first = gallery.getChildAt(0);
        int end = gallery.getPaddingLeft();
        int count = 0;
        for (int i = 0; i < gallery.getChildCount(); i++) {
            final View photo = gallery.getChildAt(i);
            if (photo.getTop() != first.getTop()) break;
            assertThat(photo.getHeight()).isEqualTo(first.getHeight());
            assertThat(photo.getLeft()).isEqualTo(count == 0 ? end : end + 8);
            end = photo.getRight();
            count++;
        }
        assertThat(end).isEqualTo(gallery.getWidth() - gallery.getPaddingRight());
        return count;
    }

    @Test
    @Config(qualifiers = "w393dp-h873dp-port-mdpi")
    public void sectionPrintsShowAFullWidthOpeningAPartialGridAndAMosaic() {
        final CatalogActivity menu = GalleryDriver.search().get();
        GalleryDriver.card(menu, "Gallery sections").performClick();
        final DemoActivity demo =
                Robolectric.buildActivity(
                                DemoActivity.class, shadowOf(menu).getNextStartedActivity())
                        .setup()
                        .get();
        final GridPatternView<?> gallery = demo.findViewById(R.id.parchment_view);
        resizeGallery(gallery, 264);
        final View opening = sectionPrint(gallery, 0);
        final int width = gallery.getWidth() - gallery.getPaddingLeft() - gallery.getPaddingRight();
        assertThat(opening.getWidth()).isEqualTo(width);
        final View pair = sectionPrint(gallery, 1);
        final View second = sectionPrint(gallery, 2);
        assertThat(pair.getTop()).isEqualTo(second.getTop());
        assertThat(pair.getWidth() + 8 + second.getWidth()).isEqualTo(width);
        final View partial = sectionPrint(gallery, 3);
        final View lead = sectionPrint(gallery, 4);
        assertThat(partial.getLeft()).isEqualTo(pair.getLeft());
        assertThat(lead.getTop()).isGreaterThan(partial.getBottom());
        assertThat(lead.getWidth()).isGreaterThan(partial.getWidth());
        assertThat(showXml(demo)).contains("setSectionLayoutLookup");
    }

    @Test
    @Config(qualifiers = "w393dp-h873dp-port-mdpi")
    public void coastalShelvesRememberThePrintWhenTheGalleryReopens() {
        final CatalogActivity menu = GalleryDriver.search().get();
        GalleryDriver.card(menu, "Coastal shelves").performClick();
        final ActivityController<DemoActivity> screen =
                Robolectric.buildActivity(
                                DemoActivity.class, shadowOf(menu).getNextStartedActivity())
                        .setup();
        final ListView<?> outer = screen.get().findViewById(R.id.parchment_view);
        assertThat(outer.getWidth()).isPositive();
        final ListView<?> first = innerShelf(outer.getChildAt(0));
        final ListView<?> second = innerShelf(outer.getChildAt(1));
        final View firstNote = first.getChildAt(0).findViewById(R.id.coastal_note);
        assertThat(firstNote.getContentDescription().toString())
                .isEqualTo("Field note for Signal Point");
        firstNote.performClick();
        assertThat(screen.get().<TextView>findViewById(R.id.demo_status).getText().toString())
                .isEqualTo("A light above the breakers.");
        first.smoothScrollToPosition(first.getCount() - 1);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertThat(second.getFirstVisiblePosition()).isZero();
        final View savedNote = first.getChildAt(0).findViewById(R.id.coastal_note);
        final long printId = first.getItemIdAtPosition(first.getPositionForView(savedNote));
        assertThat(savedNote.requestFocusFromTouch()).isTrue();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(64));
        final android.graphics.Rect noteBounds = new android.graphics.Rect();
        savedNote.getDrawingRect(noteBounds);
        first.offsetDescendantRectToMyCoords(savedNote, noteBounds);
        final int keyline =
                (first.getPaddingLeft() + first.getWidth() - first.getPaddingRight()) / 2;
        assertThat(Math.abs(noteBounds.centerX() - keyline)).isLessThanOrEqualTo(1);
        final int leading = first.getFirstVisiblePosition();
        final int left = first.getChildAt(0).getLeft();
        assertThat(leading).isGreaterThan(0);
        screen.recreate();
        final ListView<?> restored = screen.get().findViewById(R.id.parchment_view);
        assertThat(restored.getWidth()).isEqualTo(outer.getWidth());
        final ListView<?> returning = innerShelf(restored.getChildAt(0));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(64));
        assertThat(returning.getFirstVisiblePosition()).isEqualTo(leading);
        assertThat(returning.getChildAt(0).getLeft()).isEqualTo(left);
        assertThat(returning.requestFocus(View.FOCUS_FORWARD)).isTrue();
        final View restoredNote = returning.findFocus();
        assertThat(restoredNote.getId()).isEqualTo(R.id.coastal_note);
        assertThat(returning.getItemIdAtPosition(returning.getPositionForView(restoredNote)))
                .isEqualTo(printId);
        assertThat(innerShelf(restored.getChildAt(1)).getFirstVisiblePosition()).isZero();
        assertThat(showXml(screen.get())).contains("ShelfStateStore");
    }

    @Test
    @Config(qualifiers = "w393dp-h873dp-port-mdpi")
    public void chapterActionsReachTheRealTitleAndItsFieldNotesWithoutSelectingABodyPrint() {
        final CatalogActivity menu = GalleryDriver.search().get();
        GalleryDriver.card(menu, "Pinned gallery titles").performClick();
        final DemoActivity demo =
                Robolectric.buildActivity(
                                DemoActivity.class, shadowOf(menu).getNextStartedActivity())
                        .setup()
                        .get();
        final GridPatternView<?> gallery = demo.findViewById(R.id.parchment_view);
        final int selection = gallery.getSelectedItemPosition();
        assertThat(
                        gallery.performAccessibilityAction(
                                mobi.parchment.R.id.parchment_previous_chapter, null))
                .isFalse();
        assertThat(
                        gallery.performAccessibilityAction(
                                mobi.parchment.R.id.parchment_next_chapter, null))
                .isTrue();
        shadowOf(Looper.getMainLooper()).idle();
        final View title = sectionPrint(gallery, 7);
        assertThat(title.createAccessibilityNodeInfo().isHeading()).isTrue();
        assertThat(title.performClick()).isTrue();
        assertThat(demo.<TextView>findViewById(R.id.demo_status).getText().length()).isPositive();
        assertThat(gallery.getSelectedItemPosition()).isEqualTo(selection);
        assertThat(
                        gallery.performAccessibilityAction(
                                mobi.parchment.R.id.parchment_previous_chapter, null))
                .isTrue();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(sectionPrint(gallery, 0).getContentDescription().toString())
                .isEqualTo("Field notes for Coastal survey");
    }

    @Test
    @Config(qualifiers = "w393dp-h873dp-port-mdpi")
    public void aPinnedGalleryTitleOpensTheCurrentChaptersFieldNotes() {
        final CatalogActivity menu = GalleryDriver.search().get();
        GalleryDriver.card(menu, "Pinned gallery titles").performClick();
        final DemoActivity demo =
                Robolectric.buildActivity(
                                DemoActivity.class, shadowOf(menu).getNextStartedActivity())
                        .setup()
                        .get();
        final GridPatternView<?> gallery = demo.findViewById(R.id.parchment_view);
        final View heading = sectionPrint(gallery, 0);
        final int top = heading.getTop();
        final View firstPrint = sectionPrint(gallery, 1);
        final int initialPrintTop = firstPrint.getTop();
        assertThat(heading.getContentDescription().toString())
                .isEqualTo("Field notes for Coastal survey");
        gallery.smoothScrollToPosition(5);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertThat(sectionPrint(gallery, 0)).isSameAs(heading);
        assertThat(heading.getTop()).isEqualTo(top);
        assertThat(
                        gallery.getPositionForView(firstPrint) != 1
                                || firstPrint.getTop() < initialPrintTop)
                .as("The prints scroll underneath the chapter title")
                .isTrue();
        assertFullyVisible(sectionPrint(gallery, 5));
        assertThat(heading.performClick()).isTrue();
        assertThat(demo.<TextView>findViewById(R.id.demo_status).getText().toString())
                .isEqualTo("Six places along the coast.");
        gallery.smoothScrollToPosition(12);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        final View next = sectionPrint(gallery, 7);
        assertThat(next.getContentDescription().toString())
                .isEqualTo("Field notes for Shore details");
        assertThat(next.getTop()).isEqualTo(top);
        assertThat(next.performClick()).isTrue();
        assertThat(demo.<TextView>findViewById(R.id.demo_status).getText().toString())
                .isEqualTo("A closer view of the shoreline.");
        assertThat(showXml(demo)).contains("withPinnedHeader");
    }

    @Test
    @Config(qualifiers = "w393dp-h873dp-port-mdpi")
    public void fieldGuideChaptersEndWithTheirOwnFullWidthFieldNotes() {
        final CatalogActivity menu = GalleryDriver.search().get();
        GalleryDriver.card(menu, "Chapter field guide").performClick();
        final DemoActivity demo =
                Robolectric.buildActivity(
                                DemoActivity.class, shadowOf(menu).getNextStartedActivity())
                        .setup()
                        .get();
        final GridPatternView<?> gallery = demo.findViewById(R.id.parchment_view);
        final int breadth =
                gallery.getWidth() - gallery.getPaddingLeft() - gallery.getPaddingRight();
        final TextView title = (TextView) sectionPrint(gallery, 0);
        assertThat(title.getText().toString()).isEqualTo("Coastal survey");
        assertThat(title.getWidth()).isEqualTo(breadth);
        assertThat(title.createAccessibilityNodeInfo().isHeading()).isTrue();
        final View first = sectionPrint(gallery, 1);
        final View fourth = sectionPrint(gallery, 4);
        final View sixth = sectionPrint(gallery, 6);
        assertThat(first.getTop()).isEqualTo(fourth.getTop());
        assertThat(sixth.getRight()).isLessThan(fourth.getRight());
        final View footer = sectionPrint(gallery, 7);
        assertThat(footer.getWidth()).isEqualTo(breadth);
        assertThat(footer.getContentDescription().toString())
                .isEqualTo("Field notes for Coastal survey");
        assertThat(footer.performClick()).isTrue();
        assertThat(demo.<TextView>findViewById(R.id.demo_status).getText().toString())
                .isEqualTo("Six places along the coast.");
        gallery.smoothScrollToPosition(15);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertThat(gallery.getFirstVisiblePosition()).isGreaterThan(0);
        final View next = sectionPrint(gallery, 15);
        assertThat(next.getContentDescription().toString())
                .isEqualTo("Field notes for Shore details");
        assertThat(next.performClick()).isTrue();
        assertThat(demo.<TextView>findViewById(R.id.demo_status).getText().toString())
                .isEqualTo("A closer view of the shoreline.");
        assertThat(showXml(demo)).contains("withDecoration");
    }

    @Test
    @Config(qualifiers = "w600dp-h600dp-port-mdpi")
    public void switchingTheGalleryToAContactSheetKeepsTheSelectedPrintInPlace() {
        final CatalogActivity menu = GalleryDriver.search().get();
        GalleryDriver.card(menu, "Gallery sections").performClick();
        final ActivityController<DemoActivity> screen =
                Robolectric.buildActivity(
                                DemoActivity.class, shadowOf(menu).getNextStartedActivity())
                        .setup();
        final DemoActivity demo = screen.get();
        final GridPatternView<?> gallery = demo.findViewById(R.id.parchment_view);
        final TextView mode = demo.findViewById(R.id.demo_edit_chapter);
        assertThat(mode.getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(mode.getText().toString()).isEqualTo("Use contact sheet");
        gallery.smoothScrollToPosition(8);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        gallery.setSelection(8);
        final long id = gallery.getSelectedItemId();
        final View print = sectionPrint(gallery, 8);
        final int top = print.getTop();
        final int width = print.getWidth();
        assertThat(mode.performClick()).isTrue();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(gallery.getSelectedItemId()).isEqualTo(id);
        assertThat(sectionPrint(gallery, 8).getTop())
                .as(
                        "Gallery height %s, padding %s/%s, visible %s–%s, selected %s at ID %s and"
                                + " focus %s",
                        gallery.getHeight(),
                        gallery.getPaddingTop(),
                        gallery.getPaddingBottom(),
                        gallery.getFirstVisiblePosition(),
                        gallery.getLastVisiblePosition(),
                        gallery.getSelectedItemPosition(),
                        id,
                        gallery.findFocus())
                .isEqualTo(top);
        assertThat(sectionPrint(gallery, 8).getWidth()).isLessThan(width);
        assertThat(mode.getText().toString()).isEqualTo("Use chapter layouts");
        screen.recreate();
        final DemoActivity restored = screen.get();
        final TextView restoreMode = restored.findViewById(R.id.demo_edit_chapter);
        final GridPatternView<?> restoredGallery = restored.findViewById(R.id.parchment_view);
        assertThat(restoreMode.getText().toString()).isEqualTo("Use chapter layouts");
        assertThat(restoredGallery.getSelectedItemId()).isEqualTo(id);
        assertThat(restoreMode.performClick()).isTrue();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(sectionPrint(restoredGallery, 8).getWidth()).isEqualTo(width);
        assertThat(restoreMode.getText().toString()).isEqualTo("Use contact sheet");
    }

    @Test
    @Config(qualifiers = "w393dp-h600dp-port-mdpi")
    public void aContactSheetThatFitsTheWindowKeepsEveryPrintAccessible() {
        final CatalogActivity menu = GalleryDriver.search().get();
        GalleryDriver.card(menu, "Gallery sections").performClick();
        final DemoActivity demo =
                Robolectric.buildActivity(
                                DemoActivity.class, shadowOf(menu).getNextStartedActivity())
                        .setup()
                        .get();
        final GridPatternView<?> gallery = demo.findViewById(R.id.parchment_view);
        gallery.smoothScrollToPosition(8);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        gallery.setSelection(8);
        final long id = gallery.getSelectedItemId();
        demo.findViewById(R.id.demo_edit_chapter).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(gallery.getSelectedItemId()).isEqualTo(id);
        assertThat(gallery.getFirstVisiblePosition()).isZero();
        assertThat(gallery.getLastVisiblePosition()).isEqualTo(gallery.getCount() - 1);
        final int firstEdge = sectionPrint(gallery, 0).getTop();
        final int lastEdge = sectionPrint(gallery, gallery.getCount() - 1).getBottom();
        assertThat(firstEdge).isGreaterThanOrEqualTo(0);
        assertThat(lastEdge).isLessThanOrEqualTo(gallery.getHeight());
        assertThat(Math.abs(firstEdge - (gallery.getHeight() - lastEdge))).isLessThanOrEqualTo(1);
    }

    private static ListView<?> innerShelf(final View row) {
        final ViewGroup group = (ViewGroup) row;
        for (int index = 0; index < group.getChildCount(); index++) {
            final View child = group.getChildAt(index);
            if (child instanceof ListView) return (ListView<?>) child;
        }
        throw new AssertionError("Missing horizontal print shelf");
    }

    private static View sectionPrint(final GridPatternView<?> gallery, final int position) {
        for (int i = 0; i < gallery.getChildCount(); i++) {
            final View child = gallery.getChildAt(i);
            if (gallery.getPositionForView(child) == position) return child;
        }
        throw new AssertionError("Missing section print " + position);
    }

    private static String showXml(final DemoActivity demo) {
        demo.findViewById(R.id.demo_show_xml).performClick();
        final Dialog dialog = ShadowDialog.getLatestDialog();
        return dialog.<TextView>findViewById(R.id.demo_xml).getText().toString();
    }
}
