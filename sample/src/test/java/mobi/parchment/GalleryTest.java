// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Looper;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import mobi.parchment.data.AtlasWalk;
import mobi.parchment.data.Guide;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.data.Topic;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.BuildConfig;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastImage;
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
    private static final String SAMPLE_COMMIT_REVISION = "0123456789abcdef0123456789abcdef01234567";
    private static final String SAMPLE_SHORT_COMMIT = "01234567";
    private static final String SAMPLE_RELEASE_TAG = "2.4.0";
    private static final String REPOSITORY_BLOB_PREFIX =
            "https://github.com/TinkerNorth/parchment/blob/";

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
        final String buildRevision = BuildConfig.SOURCE_REVISION;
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
            if (guide.mCommand == null) {
                assertThat(command.isShown()).isFalse();
            } else {
                assertThat(command.getText().toString()).startsWith("./gradlew ");
            }
            final TextView path = page.findViewById(R.id.guide_source);
            assertThat(path.getText().toString()).isEqualTo(guide.mSource);
            assertThat(path.isTextSelectable()).isTrue();
            final TextView body = page.findViewById(R.id.guide_body);
            assertThat(body.getText().toString()).isNotBlank();
            final TextView device = page.findViewById(R.id.guide_device);
            if (buildRevision.isEmpty()) {
                final String expectedLocal =
                        page.getString(R.string.guide_local, Build.VERSION.SDK_INT);
                assertThat(device.getText().toString()).isEqualTo(expectedLocal);
                assertThat(page.findViewById(R.id.guide_open).isShown()).isFalse();
                continue;
            }
            final String expectedLabel = GuideActivity.formatRevisionLabel(buildRevision);
            final String expectedPinned =
                    page.getString(R.string.guide_device, expectedLabel, Build.VERSION.SDK_INT);
            assertThat(device.getText().toString()).isEqualTo(expectedPinned);
            final Intent link = open(page, R.id.guide_open);
            assertThat(link.getAction()).isEqualTo(Intent.ACTION_VIEW);
            final String revisionSegment = link.getData().getPathSegments().get(3);
            assertThat(revisionSegment).isEqualTo(buildRevision);
            assertThat(revisionSegment).matches("([0-9a-f]{40}|[0-9]+\\.[0-9]+\\.[0-9]+)");
            final String expectedUrl = REPOSITORY_BLOB_PREFIX + buildRevision + "/" + guide.mSource;
            assertThat(link.getDataString()).isEqualTo(expectedUrl);
        }
    }

    @Test
    public void guideWithCommitRevisionPinsLinksAndShowsShortCommitLabel() {
        final Application application = RuntimeEnvironment.getApplication();
        final Intent request =
                SampleNavigator.intent(application, SampleDestination.guide(Guide.COMPOSE))
                        .putExtra("revision", SAMPLE_COMMIT_REVISION);
        final GuideActivity page =
                Robolectric.buildActivity(GuideActivity.class, request).setup().get();
        final TextView device = page.findViewById(R.id.guide_device);
        final String expectedCaption =
                page.getString(R.string.guide_device, SAMPLE_SHORT_COMMIT, Build.VERSION.SDK_INT);
        assertThat(device.getText().toString()).isEqualTo(expectedCaption);
        final TextView source = page.findViewById(R.id.guide_source);
        assertThat(source.getText().toString()).isEqualTo(Guide.COMPOSE.mSource);
        assertThat(source.isTextSelectable()).isTrue();
        final TextView openButton = page.findViewById(R.id.guide_open);
        assertThat(openButton.isShown()).isTrue();
        assertThat(openButton.isEnabled()).isTrue();
        assertThat(openButton.getText().toString()).isEqualTo(page.getString(R.string.guide_link));
        final Intent link = open(page, R.id.guide_open);
        assertThat(link.getAction()).isEqualTo(Intent.ACTION_VIEW);
        final String expectedUrl =
                REPOSITORY_BLOB_PREFIX + SAMPLE_COMMIT_REVISION + "/" + Guide.COMPOSE.mSource;
        assertThat(link.getDataString()).isEqualTo(expectedUrl);
    }

    @Test
    public void guideWithReleaseTagPinsLinksAndShowsFullReleaseTag() {
        final Application application = RuntimeEnvironment.getApplication();
        final Intent request =
                SampleNavigator.intent(application, SampleDestination.guide(Guide.PAGING))
                        .putExtra("revision", SAMPLE_RELEASE_TAG);
        final GuideActivity page =
                Robolectric.buildActivity(GuideActivity.class, request).setup().get();
        final TextView device = page.findViewById(R.id.guide_device);
        final String expectedCaption =
                page.getString(R.string.guide_device, SAMPLE_RELEASE_TAG, Build.VERSION.SDK_INT);
        assertThat(device.getText().toString()).isEqualTo(expectedCaption);
        assertThat(GuideActivity.formatRevisionLabel("10.20.300")).isEqualTo("10.20.300");
        final TextView source = page.findViewById(R.id.guide_source);
        assertThat(source.getText().toString()).isEqualTo(Guide.PAGING.mSource);
        final Intent link = open(page, R.id.guide_open);
        assertThat(link.getAction()).isEqualTo(Intent.ACTION_VIEW);
        final String expectedUrl =
                REPOSITORY_BLOB_PREFIX + SAMPLE_RELEASE_TAG + "/" + Guide.PAGING.mSource;
        assertThat(link.getDataString()).isEqualTo(expectedUrl);
    }

    @Test
    public void guideWithEmptyOrInvalidRevisionHidesRepositoryLinkAndShowsLocalCaption() {
        final Application application = RuntimeEnvironment.getApplication();
        final Intent emptyRequest =
                SampleNavigator.intent(application, SampleDestination.guide(Guide.FRAGMENTS))
                        .putExtra("revision", "");
        final GuideActivity localPage =
                Robolectric.buildActivity(GuideActivity.class, emptyRequest).setup().get();
        final TextView device = localPage.findViewById(R.id.guide_device);
        final String expectedLocal =
                localPage.getString(R.string.guide_local, Build.VERSION.SDK_INT);
        assertThat(device.getText().toString()).isEqualTo(expectedLocal);
        assertThat(localPage.findViewById(R.id.guide_open).isShown()).isFalse();
        assertThat(localPage.findViewById(R.id.guide_command_title).isShown()).isFalse();
        assertThat(localPage.findViewById(R.id.guide_command).isShown()).isFalse();
        final TextView source = localPage.findViewById(R.id.guide_source);
        assertThat(source.getText().toString()).isEqualTo(Guide.FRAGMENTS.mSource);
        assertThat(source.isTextSelectable()).isTrue();
        localPage.onClick(localPage.findViewById(R.id.guide_open));
        assertThat(shadowOf(localPage).getNextStartedActivity()).isNull();

        assertThat(GuideActivity.formatRevisionLabel(null)).isEmpty();
        assertThat(GuideActivity.resolveRevision(null)).isEmpty();
        final Intent nullRevisionRequest =
                SampleNavigator.intent(application, SampleDestination.guide(Guide.BUILD))
                        .putExtra("revision", (String) null);
        assertThat(GuideActivity.resolveRevision(nullRevisionRequest)).isEmpty();

        final String[] rejectedRevisions = {
            "main",
            "../other",
            "0123456789ABCDEF0123456789ABCDEF01234567",
            "0123456789abcdef0123456789abcdef0123456",
            "0123456789abcdef0123456789abcdef012345678",
            "v2.4.0",
            "2.4.0?x=1",
            "2.4.0#x",
            "2.4.0\n"
        };
        for (final String rejectedRevision : rejectedRevisions) {
            final Intent rejectedRequest =
                    SampleNavigator.intent(application, SampleDestination.guide(Guide.BUILD))
                            .putExtra("revision", rejectedRevision);
            assertThat(GuideActivity.resolveRevision(rejectedRequest))
                    .as("Rejected revision %s", rejectedRevision)
                    .isEmpty();
        }
        final Intent branchRequest =
                SampleNavigator.intent(application, SampleDestination.guide(Guide.BUILD))
                        .putExtra("revision", "main");
        final GuideActivity sanitizedPage =
                Robolectric.buildActivity(GuideActivity.class, branchRequest).setup().get();
        assertThat(sanitizedPage.findViewById(R.id.guide_open).isShown()).isFalse();
        final TextView sanitizedDevice = sanitizedPage.findViewById(R.id.guide_device);
        assertThat(sanitizedDevice.getText().toString()).isEqualTo(expectedLocal);
    }

    @Test
    public void aDeviceWithoutABrowserShowsASelectableRepositoryAddressAndSurvivesRotation() {
        assertOfflineFallbackSurvivesRotation(Guide.COMPOSE, SAMPLE_COMMIT_REVISION);
        assertOfflineFallbackSurvivesRotation(Guide.PAGING, SAMPLE_RELEASE_TAG);
    }

    @Test
    public void guideActivityFinishesCleanlyWhenGuideExtraIsMissingOrUnknown() {
        final Application application = RuntimeEnvironment.getApplication();
        final Intent missingExtra = new Intent(application, GuideActivity.class);
        final GuideActivity missingPage =
                Robolectric.buildActivity(GuideActivity.class, missingExtra).setup().get();
        assertThat(missingPage.isFinishing()).isTrue();

        final Intent nullExtra = new Intent(application, GuideActivity.class);
        nullExtra.putExtra("guide", (String) null);
        final GuideActivity nullPage =
                Robolectric.buildActivity(GuideActivity.class, nullExtra).setup().get();
        assertThat(nullPage.isFinishing()).isTrue();

        final Intent emptyExtra = new Intent(application, GuideActivity.class);
        emptyExtra.putExtra("guide", "");
        final GuideActivity emptyPage =
                Robolectric.buildActivity(GuideActivity.class, emptyExtra).setup().get();
        assertThat(emptyPage.isFinishing()).isTrue();

        final Intent unknownExtra = new Intent(application, GuideActivity.class);
        unknownExtra.putExtra("guide", "NON_EXISTENT");
        final GuideActivity unknownPage =
                Robolectric.buildActivity(GuideActivity.class, unknownExtra).setup().get();
        assertThat(unknownPage.isFinishing()).isTrue();
    }

    @Test
    public void guideActivityOnlyFinishesOnUpNavigation() {
        final Application application = RuntimeEnvironment.getApplication();
        final Intent request =
                SampleNavigator.intent(application, SampleDestination.guide(Guide.TESTS))
                        .putExtra("revision", SAMPLE_RELEASE_TAG);
        final GuideActivity page =
                Robolectric.buildActivity(GuideActivity.class, request).setup().get();
        final RoboMenuItem otherAction = new RoboMenuItem(android.R.id.copy);
        assertThat(page.onOptionsItemSelected(otherAction)).isFalse();
        assertThat(page.isFinishing()).isFalse();
        final RoboMenuItem upAction = new RoboMenuItem(android.R.id.home);
        assertThat(page.onOptionsItemSelected(upAction)).isTrue();
        assertThat(page.isFinishing()).isTrue();
    }

    @Test
    public void everyCodeGuidePointsToAnExistingRepositoryFileAndHeadingAnchor()
            throws IOException {
        final File repositoryRoot = locateRepositoryRoot();
        for (final Guide guide : Guide.values()) {
            final int hashIndex = guide.mSource.indexOf('#');
            final String relativePath;
            final String anchor;
            if (hashIndex < 0) {
                relativePath = guide.mSource;
                anchor = null;
            } else {
                relativePath = guide.mSource.substring(0, hashIndex);
                anchor = guide.mSource.substring(hashIndex + 1);
            }
            final File targetFile = new File(repositoryRoot, relativePath);
            assertThat(targetFile).as("Target file for %s", guide.name()).isFile();
            final List<String> lines =
                    Files.readAllLines(targetFile.toPath(), StandardCharsets.UTF_8);
            assertThat(lines).as("Content for %s", guide.name()).isNotEmpty();
            if (anchor != null) {
                final Set<String> anchors = extractMarkdownHeadingAnchors(lines);
                assertThat(anchors)
                        .as("Heading anchor #%s in %s", anchor, relativePath)
                        .contains(anchor);
            }
        }
    }

    private static void assertOfflineFallbackSurvivesRotation(
            final Guide guide, final String revision) {
        final Application application = RuntimeEnvironment.getApplication();
        final Intent request =
                SampleNavigator.intent(application, SampleDestination.guide(guide))
                        .putExtra("revision", revision);
        final ActivityController<GuideActivity> controller =
                Robolectric.buildActivity(GuideActivity.class, request).setup();
        controller.recreate();
        final GuideActivity beforeOffline = controller.get();
        final TextView initialSource = beforeOffline.findViewById(R.id.guide_source);
        final TextView initialOpen = beforeOffline.findViewById(R.id.guide_open);
        assertThat(initialSource.getText().toString()).isEqualTo(guide.mSource);
        assertThat(initialOpen.isEnabled()).isTrue();
        assertThat(initialOpen.getText().toString())
                .isEqualTo(beforeOffline.getString(R.string.guide_link));

        final String expectedUrl = REPOSITORY_BLOB_PREFIX + revision + "/" + guide.mSource;
        final String expectedLabel = GuideActivity.formatRevisionLabel(revision);
        final String expectedCaption =
                beforeOffline.getString(
                        R.string.guide_device, expectedLabel, Build.VERSION.SDK_INT);
        shadowOf(beforeOffline.getApplication()).checkActivities(true);
        try {
            initialOpen.performClick();
            assertOfflineState(beforeOffline, expectedUrl, expectedCaption);

            controller.recreate();
            final GuideActivity firstRecreated = controller.get();
            assertOfflineState(firstRecreated, expectedUrl, expectedCaption);

            controller.recreate();
            final GuideActivity secondRecreated = controller.get();
            assertOfflineState(secondRecreated, expectedUrl, expectedCaption);
        } finally {
            shadowOf(beforeOffline.getApplication()).checkActivities(false);
        }
    }

    private static void assertOfflineState(
            final GuideActivity page, final String expectedUrl, final String expectedCaption) {
        final TextView openView = page.findViewById(R.id.guide_open);
        final TextView sourceView = page.findViewById(R.id.guide_source);
        final TextView deviceView = page.findViewById(R.id.guide_device);
        assertThat(openView.isShown()).isTrue();
        assertThat(openView.isEnabled()).isFalse();
        assertThat(openView.getText().toString()).isEqualTo(page.getString(R.string.guide_offline));
        assertThat(sourceView.getText().toString()).isEqualTo(expectedUrl);
        assertThat(sourceView.isTextSelectable()).isTrue();
        assertThat(deviceView.getText().toString()).isEqualTo(expectedCaption);
    }

    private static File locateRepositoryRoot() {
        final String workingDirectory = System.getProperty("user.dir", ".");
        File candidate = new File(workingDirectory).getAbsoluteFile();
        while (candidate != null) {
            final File settingsFile = new File(candidate, "settings.gradle.kts");
            if (settingsFile.isFile()) {
                return candidate;
            }
            candidate = candidate.getParentFile();
        }
        throw new AssertionError("Could not locate repository root containing settings.gradle.kts");
    }

    private static Set<String> extractMarkdownHeadingAnchors(final List<String> lines) {
        final Set<String> anchors = new HashSet<>();
        final Map<String, Integer> seenCounts = new HashMap<>();
        boolean inCodeFence = false;
        for (final String line : lines) {
            final String trimmed = line.trim();
            final boolean isFenceBoundary = trimmed.startsWith("```") || trimmed.startsWith("~~~");
            if (isFenceBoundary) {
                inCodeFence = !inCodeFence;
                continue;
            }
            if (inCodeFence) {
                continue;
            }
            final String headingText = extractAtxHeadingText(trimmed);
            if (headingText == null) {
                continue;
            }
            final String baseSlug = toGitHubHeadingAnchor(headingText);
            final Integer previousCount = seenCounts.get(baseSlug);
            if (previousCount == null) {
                seenCounts.put(baseSlug, 1);
                anchors.add(baseSlug);
            } else {
                final int nextCount = previousCount + 1;
                seenCounts.put(baseSlug, nextCount);
                anchors.add(baseSlug + "-" + previousCount);
            }
        }
        return anchors;
    }

    private static String extractAtxHeadingText(final String trimmedLine) {
        int hashes = 0;
        final int length = trimmedLine.length();
        while (hashes < length && trimmedLine.charAt(hashes) == '#') {
            hashes++;
        }
        final boolean isValidHeadingPrefix =
                hashes >= 1 && hashes <= 6 && hashes < length && trimmedLine.charAt(hashes) == ' ';
        if (!isValidHeadingPrefix) {
            return null;
        }
        return trimmedLine.substring(hashes + 1).trim();
    }

    private static String toGitHubHeadingAnchor(final String headingText) {
        final String lower = headingText.toLowerCase(Locale.ROOT);
        final StringBuilder slug = new StringBuilder();
        final int length = lower.length();
        for (int index = 0; index < length; index++) {
            final char character = lower.charAt(index);
            final boolean isWordCharacter =
                    Character.isLetterOrDigit(character) || character == '-' || character == '_';
            if (isWordCharacter) {
                slug.append(character);
            } else if (character == ' ') {
                slug.append('-');
            }
        }
        return slug.toString();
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
