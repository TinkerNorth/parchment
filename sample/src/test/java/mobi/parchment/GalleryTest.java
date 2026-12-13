// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Looper;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.BuildConfig;
import mobi.parchment.sample.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.fakes.RoboMenuItem;

@RunWith(RobolectricTestRunner.class)
public final class GalleryTest {
    @Test
    public void homeStartsWithThreeWorkingExamplesAndKeepsTheCatalogOneTapAway() {
        final MenuActivity home = Robolectric.buildActivity(MenuActivity.class).setup().get();
        assertThat(GalleryDriver.titles(home))
                .containsExactly(
                        "Layouts",
                        "Sections & shelves",
                        "Parallax",
                        "Scrolling & paging",
                        "Touch & focus",
                        "Data & recycling",
                        "Code guides",
                        "Custom setup");
        assertThat(open(home, R.id.open_atlas).getComponent().getClassName())
                .isEqualTo(ParallaxGalleryActivity.class.getName());
        assertThat(open(home, R.id.open_carousel).getStringExtra("preset"))
                .isEqualTo("coastalCarousel");
        assertThat(open(home, R.id.open_mosaic).getStringExtra("preset"))
                .isEqualTo("chapterMosaics");
    }

    @Test
    public void theTopicsAndGlobalIndexReachTheSameExamplesOnceEach() {
        final CatalogActivity all = GalleryDriver.search().get();
        final List<String> found = new ArrayList<>();
        for (final Topic topic : Topic.values()) {
            final String title = all.getString(topic.mTitle);
            final CatalogActivity page = GalleryDriver.topic(title);
            assertThat(page.getTitle()).isEqualTo(title);
            assertThat(page.<View>findViewById(R.id.catalog_query).getVisibility())
                    .isEqualTo(View.GONE);
            assertThat(GalleryDriver.titles(page)).isNotEmpty();
            found.addAll(GalleryDriver.titles(page));
            assertThat(page.onOptionsItemSelected(new RoboMenuItem(android.R.id.home))).isTrue();
            assertThat(page.isFinishing()).isTrue();
        }
        assertThat(found)
                .doesNotHaveDuplicates()
                .containsExactlyElementsOf(GalleryDriver.titles(all));
        for (final Preset preset : Preset.values())
            assertThat(found).contains(all.getString(preset.getTitleResourceId()));
        for (final AtlasWalk walk : AtlasWalk.values()) {
            final View card = GalleryDriver.card(all, all.getString(walk.mTitle));
            assertThat(card.performClick()).isTrue();
            assertThat(shadowOf(all).getNextStartedActivity().getStringExtra("walk"))
                    .isEqualTo(walk.name());
        }
    }

    @Test
    public void searchMatchesTechnicalTermsAndRestoresTheFilterAfterRotation() {
        final ActivityController<CatalogActivity> screen = GalleryDriver.search();
        final EditText query = screen.get().findViewById(R.id.catalog_query);
        final List<String> all = GalleryDriver.titles(screen.get());
        query.setText("  RECYCLERview  LOG ");
        assertThat(GalleryDriver.titles(screen.get())).containsExactly("Shoreline field log");
        screen.recreate();
        final CatalogActivity catalog = screen.get();
        assertThat(GalleryDriver.titles(catalog)).containsExactly("Shoreline field log");
        final EditText restored = catalog.findViewById(R.id.catalog_query);
        restored.setText("scrubber");
        assertThat(GalleryDriver.titles(catalog)).containsExactly("Chapter mosaics");
        restored.setText("unknownwords");
        assertThat(GalleryDriver.titles(catalog)).isEmpty();
        final View empty = catalog.findViewById(R.id.catalog_empty);
        assertThat(empty.getVisibility()).isEqualTo(View.VISIBLE);
        restored.setText(" ");
        assertThat(empty.getVisibility()).isEqualTo(View.GONE);
        assertThat(GalleryDriver.titles(catalog)).isEqualTo(all);
    }

    @Test
    public void theGridEditorStartsAdaptiveAndKeepsChangesBeforePreview() {
        final CatalogActivity layouts = GalleryDriver.topic("Layouts");
        GalleryDriver.card(layouts, "Configure a grid").performClick();
        final Intent intent = shadowOf(layouts).getNextStartedActivity();
        assertThat(intent.getComponent().getClassName())
                .isEqualTo(PlaygroundActivity.class.getName());
        final ActivityController<PlaygroundActivity> editor =
                Robolectric.buildActivity(PlaygroundActivity.class, intent).setup();
        final PlaygroundActivity page = editor.get();
        assertThat(page.getTitle()).isEqualTo("Configure a grid");
        assertThat(page.<View>findViewById(R.id.playground_view_kind).isShown()).isFalse();
        final CheckBox adaptive = page.findViewById(R.id.playground_adaptive);
        assertThat(adaptive.isChecked()).isTrue();
        final RadioGroup sizes = page.findViewById(R.id.playground_views_per_cell);
        assertThat(sizes.getChildAt(0).isEnabled()).isFalse();
        adaptive.performClick();
        assertThat(sizes.getChildAt(0).isEnabled()).isTrue();
        sizes.check(R.id.playground_views_per_cell_four);
        editor.recreate();
        final PlaygroundOptions options = preview(editor.get());
        assertThat(options.hasAdaptiveLanes()).isFalse();
        assertThat(options.getViewsPerCell().getCount()).isEqualTo(4);
        editor.get().findViewById(R.id.playground_adaptive).performClick();
        assertThat(preview(editor.get()).hasAdaptiveLanes()).isTrue();
        assertThat(editor.get().<View>findViewById(R.id.playground_view_kind).isShown()).isFalse();
        editor.get().findViewById(R.id.setup_expand).performClick();
        editor.recreate();
        assertThat(editor.get().<View>findViewById(R.id.playground_view_kind).isShown()).isTrue();
        editor.get()
                .<RadioGroup>findViewById(R.id.playground_view_kind)
                .check(R.id.playground_view_kind_list_view);
        assertThat(preview(editor.get()).hasAdaptiveLanes()).isFalse();
    }

    @Test
    @Config(qualifiers = "w360dp-h700dp-port-mdpi")
    public void decodingArtworkCannotPushTheTopicsDownTheScreen() {
        final MenuActivity home = Robolectric.buildActivity(MenuActivity.class).setup().get();
        final View heading = home.findViewById(R.id.menu_browse);
        final int before = heading.getTop();
        final Bitmap print = Bitmap.createBitmap(480, 724, Bitmap.Config.ARGB_8888);
        home.<CoastImage>findViewById(R.id.menu_gallery_print).setImageBitmap(print);
        home.<CoastImage>findViewById(R.id.menu_mosaic_print).setImageBitmap(print);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(heading.getTop()).isEqualTo(before);
        assertThat(heading.getBottom())
                .isLessThan(home.<View>findViewById(R.id.menu_scroll).getHeight());
    }

    @Test
    public void theOtherFocusedPagesOpenOnTheAdvertisedControlsAndPreviewThoseValues() {
        final CatalogActivity all = GalleryDriver.search().get();
        final PlaygroundOptions pages =
                previewFirstPanel(all, "Configure paging", R.id.playground_view_pager);
        assertThat(pages.isViewPager()).isTrue();
        assertThat(pages.isSnapToPosition()).isTrue();
        final PlaygroundOptions direction =
                previewFirstPanel(all, "Order & direction", R.id.playground_use_logical_direction);
        assertThat(direction.useLogicalDirection()).isTrue();
        assertThat(direction.stackFromEnd()).isTrue();
        final PlaygroundOptions selection =
                previewFirstPanel(
                        all, "Configure selection", R.id.playground_select_while_scrolling);
        assertThat(selection.selectWhileScrolling()).isTrue();
        assertThat(selection.selectOnSnap()).isTrue();
        assertThat(previewFirstPanel(all, "Design a mosaic", R.id.playground_pattern).getPattern())
                .isEqualTo(Preset.gridPatternView.getOptions().getPattern());
        GalleryDriver.card(all, "Paired layout").performClick();
        final Intent pair = shadowOf(all).getNextStartedActivity();
        assertThat(pair.getComponent().getClassName())
                .isEqualTo(AtlasSetupActivity.class.getName());
        final AtlasSetupActivity setup =
                Robolectric.buildActivity(AtlasSetupActivity.class, pair).setup().get();
        assertThat(open(setup, R.id.custom_preview_pair).getComponent().getClassName())
                .isEqualTo(ParallaxGalleryActivity.class.getName());
    }

    @Test
    @Config(qualifiers = "w320dp-h600dp-port-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void largeLabelsGetAFullRowBeforeAnyNameSplits() {
        RuntimeEnvironment.setFontScale(2f);
        final MenuActivity home = Robolectric.buildActivity(MenuActivity.class).setup().get();
        final View first = home.findViewById(R.id.open_carousel);
        final View second = home.findViewById(R.id.open_mosaic);
        assertThat(first.getWidth()).isEqualTo(home.<View>findViewById(R.id.open_atlas).getWidth());
        assertThat(second.getTop()).isGreaterThan(first.getBottom());
    }

    @Test
    public void pairingRequiresAFixedSceneSizeAndFollowsTheActiveLayout() {
        final PlaygroundActivity page =
                Robolectric.buildActivity(PlaygroundActivity.class).setup().get();
        final RadioGroup views = page.findViewById(R.id.playground_view_kind);
        views.check(R.id.playground_view_kind_grid_view);
        final CheckBox adaptive = page.findViewById(R.id.playground_adaptive);
        final View pair = page.findViewById(R.id.custom_parallax);
        assertThat(pair.isEnabled()).isTrue();
        adaptive.performClick();
        assertThat(pair.isEnabled()).isFalse();
        views.check(R.id.playground_view_kind_grid_pattern_view);
        assertThat(pair.isEnabled()).isTrue();
        views.check(R.id.playground_view_kind_grid_view);
        assertThat(pair.isEnabled()).isFalse();
        adaptive.performClick();
        assertThat(pair.isEnabled()).isTrue();
    }

    @Test
    public void commonSearchSpellingsAndSetupLeadToTheExpectedScreens() {
        final CatalogActivity index = GalleryDriver.search().get();
        final EditText query = index.findViewById(R.id.catalog_query);
        query.setText("dpad");
        assertThat(GalleryDriver.titles(index)).contains("Coastal shelves");
        query.setText("multi-select");
        assertThat(GalleryDriver.titles(index)).contains("Print selection");
        query.setText("custom setup");
        assertThat(GalleryDriver.card(index, "Custom setup").performClick()).isTrue();
        assertThat(shadowOf(index).getNextStartedActivity().getComponent().getClassName())
                .isEqualTo(PlaygroundActivity.class.getName());
    }

    @Test
    public void searchFindsTheDemoByTheLabelOfItsControls() {
        final CatalogActivity index = GalleryDriver.search().get();
        final EditText query = index.findViewById(R.id.catalog_query);
        query.setText(R.string.motion_short);
        assertThat(GalleryDriver.titles(index)).contains("Motion and edges");
        query.setText(R.string.motion_end);
        assertThat(GalleryDriver.titles(index)).contains("Motion and edges");
        query.setText(R.string.recycling_replace);
        assertThat(GalleryDriver.titles(index)).contains("Row recycling");
        query.setText(R.string.demo_scroll_to);
        assertThat(GalleryDriver.titles(index)).contains("Paging", "Scroll listener");
        query.setText(R.string.survey_jump);
        assertThat(GalleryDriver.titles(index)).contains("Survey index");
        query.setText(R.string.dispatches_latest);
        assertThat(GalleryDriver.titles(index)).contains("Coastal dispatches");
    }

    @Test
    public void searchConnectsApiNamesToWorkingExamples() {
        final CatalogActivity index = GalleryDriver.search().get();
        final EditText query = index.findViewById(R.id.catalog_query);
        query.setText("SectionAdapter");
        assertThat(GalleryDriver.titles(index)).contains("Survey index", "Gallery sections");
        query.setText("AsyncListAdapter");
        assertThat(GalleryDriver.titles(index)).containsExactly("Coastal dispatches");
        query.setText("RowLifecycle");
        assertThat(GalleryDriver.titles(index)).containsExactly("Row recycling");
        query.setText("SectionScrubber");
        assertThat(GalleryDriver.titles(index)).containsExactly("Chapter mosaics");
        query.setText("SnapAlignment");
        assertThat(GalleryDriver.titles(index)).contains("Center snap");
    }

    @Test
    public void allFiveNewInteractiveScreensAreReachableThroughTheirTopic() {
        final CatalogActivity data = GalleryDriver.topic("Data & recycling");
        destination(data, R.string.dispatches_title, DispatchesActivity.class);
        destination(data, R.string.recycling_title, RecyclingActivity.class);
        destination(data, R.string.survey_index_title, SurveyIndexActivity.class);
        destination(
                GalleryDriver.topic("Touch & focus"),
                R.string.print_selection_title,
                PrintSelectionActivity.class);
        destination(
                GalleryDriver.topic("Scrolling & paging"),
                R.string.motion_title,
                MotionActivity.class);
    }

    private static void destination(
            final CatalogActivity page, final int title, final Class<? extends Activity> screen) {
        assertThat(GalleryDriver.card(page, page.getString(title)).performClick()).isTrue();
        final Intent target = shadowOf(page).getNextStartedActivity();
        assertThat(target.getComponent().getClassName()).isEqualTo(screen.getName());
        assertThat(target.resolveActivity(page.getPackageManager()))
                .isEqualTo(target.getComponent());
    }

    @Test
    public void codeGuidesOpenLocallyAndOnlyFollowTheMatchingRepositoryLinkOnRequest() {
        final CatalogActivity catalog = GalleryDriver.topic("Code guides");
        for (final Guide guide : Guide.values()) {
            final String title = catalog.getString(guide.mTitle);
            GalleryDriver.card(catalog, title).performClick();
            final Intent request = shadowOf(catalog).getNextStartedActivity();
            assertThat(request.getComponent().getClassName())
                    .isEqualTo(GuideActivity.class.getName());
            final GuideActivity page =
                    Robolectric.buildActivity(GuideActivity.class, request).setup().get();
            assertThat(page.getTitle()).isEqualTo(title);
            assertThat(shadowOf(page).getNextStartedActivity()).isNull();
            final TextView command = page.findViewById(R.id.guide_command);
            if (guide.mCommand == null) assertThat(command.isShown()).isFalse();
            else assertThat(command.getText().toString()).startsWith("./gradlew ");
            final TextView path = page.findViewById(R.id.guide_source);
            assertThat(path.getText().toString()).isEqualTo(guide.mSource);
            assertThat(path.isTextSelectable()).isTrue();
            final TextView body = page.findViewById(R.id.guide_body);
            assertThat(body.getText().toString()).isNotBlank();
            if (BuildConfig.SOURCE_REVISION.isEmpty()) {
                assertThat(page.findViewById(R.id.guide_open).isShown()).isFalse();
                continue;
            }
            final Intent link = open(page, R.id.guide_open);
            assertThat(link.getAction()).isEqualTo(Intent.ACTION_VIEW);
            assertThat(link.getData().getPathSegments().get(3)).matches("[0-9a-f]{40}");
            assertThat(link.getDataString())
                    .isEqualTo(
                            "https://github.com/TinkerNorth/parchment/blob/"
                                    + BuildConfig.SOURCE_REVISION
                                    + "/"
                                    + guide.mSource);
        }
    }

    @Test
    public void aDeviceWithoutABrowserShowsASelectableRepositoryAddress() {
        final Intent guide =
                GuideActivity.intentFor(RuntimeEnvironment.getApplication(), Guide.COMPOSE);
        final GuideActivity page =
                Robolectric.buildActivity(GuideActivity.class, guide).setup().get();
        if (BuildConfig.SOURCE_REVISION.isEmpty()) {
            assertThat(page.findViewById(R.id.guide_open).isShown()).isFalse();
            assertThat(shadowOf(page).getNextStartedActivity()).isNull();
            return;
        }
        shadowOf(page.getApplication()).checkActivities(true);
        try {
            final View open = page.findViewById(R.id.guide_open);
            open.performClick();
            assertThat(open.isEnabled()).isFalse();
            final TextView source = page.findViewById(R.id.guide_source);
            assertThat(source.getText().toString())
                    .isEqualTo(
                            "https://github.com/TinkerNorth/parchment/blob/"
                                    + BuildConfig.SOURCE_REVISION
                                    + "/examples/compose/README.md");
            assertThat(source.isTextSelectable()).isTrue();
        } finally {
            shadowOf(page.getApplication()).checkActivities(false);
        }
    }

    private static PlaygroundOptions previewFirstPanel(
            final CatalogActivity index, final String title, final int id) {
        assertThat(GalleryDriver.card(index, title).performClick()).isTrue();
        final Intent intent = shadowOf(index).getNextStartedActivity();
        final PlaygroundActivity page =
                Robolectric.buildActivity(PlaygroundActivity.class, intent).setup().get();
        assertThat(page.getTitle()).isEqualTo(title);
        assertThat(page.<View>findViewById(id).isShown()).isTrue();
        assertThat(page.<View>findViewById(R.id.custom_parallax).isShown()).isFalse();
        return preview(page);
    }

    private static PlaygroundOptions preview(final PlaygroundActivity editor) {
        return PlaygroundOptions.fromBundle(
                open(editor, R.id.playground_show).getBundleExtra("options"));
    }

    private static Intent open(final Activity screen, final int id) {
        final View control = screen.findViewById(id);
        assertThat(control.isFocusable()).isTrue();
        assertThat(control.performClick()).isTrue();
        return shadowOf(screen).getNextStartedActivity();
    }
}
