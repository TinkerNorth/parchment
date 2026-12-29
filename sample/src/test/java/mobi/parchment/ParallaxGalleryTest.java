// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Matrix;
import android.os.Bundle;
import android.os.Looper;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import mobi.parchment.data.AtlasPair;
import mobi.parchment.data.AtlasWalk;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.playground.PatternOption;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.ViewKind;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.atlas.AtlasAdapter;
import mobi.parchment.ui.feature.atlas.AtlasPrint;
import mobi.parchment.ui.feature.atlas.HardwarePlaneStatusMonitor.ActivePlaneProbe;
import mobi.parchment.ui.widget.CoastImage;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.ParallaxOptions;
import mobi.parchment.widget.adapterview.ParallaxView;
import mobi.parchment.widget.adapterview.RecyclerParallaxView;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.fakes.RoboMenu;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
public class ParallaxGalleryTest {

    @Test
    public void eachNamedWalkDisplaysItsFixedPresentation() {
        for (final AtlasWalk walk : AtlasWalk.values()) {
            final ActivityController<ParallaxGalleryActivity> controller = open(walk);
            final ParallaxGalleryActivity activity = controller.get();
            final boolean strip = walk == AtlasWalk.PASSAGE || walk == AtlasWalk.FIELD_CARDS;
            assertWalk(activity, walk, strip ? R.string.atlas_strip : R.string.atlas_isolated);
            final TextView mode = activity.findViewById(R.id.atlas_mode);
            assertThat(mode.isClickable()).isFalse();
            assertThat(mode.isFocusable()).isFalse();
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void passage_hasFiveIndependentlySizedPrints() {
        final ParallaxGalleryActivity activity = open(AtlasWalk.PASSAGE).get();
        final AbstractAdapterView<?, ?> front = activity.findViewById(R.id.atlas_foreground);
        final AbstractAdapterView<?, ?> back = activity.findViewById(R.id.atlas_background);
        assertThat(front.getCount()).isEqualTo(5);
        assertThat(back.getCount()).isEqualTo(5);
        assertThat(extent(front, 2, false)).isLessThan(extent(back, 2, false));
        assertThat(extent(front, 3, false)).isGreaterThan(extent(back, 3, false));
    }

    @Test
    public void soundings_travelsInsideOnePairWithDifferentExtents() {
        final ParallaxGalleryActivity activity = open(AtlasWalk.SOUNDINGS).get();
        final AbstractAdapterView<?, ?> front = activity.findViewById(R.id.atlas_foreground);
        final AbstractAdapterView<?, ?> back = activity.findViewById(R.id.atlas_background);
        assertThat(front.getCount()).isOne();
        assertThat(back.getCount()).isOne();
        assertThat(extent(front, 0, true)).isGreaterThan(extent(back, 0, true));
        assertThat(extent(back, 0, true)).isGreaterThan(back.getHeight());
    }

    @Test
    public void fieldCards_pairsFifteenForegroundTilesWithFivePrints() {
        final ParallaxGalleryActivity activity = open(AtlasWalk.FIELD_CARDS).get();
        final AbstractAdapterView<?, ?> front = activity.findViewById(R.id.atlas_foreground);
        final AbstractAdapterView<?, ?> back = activity.findViewById(R.id.atlas_background);
        assertThat(front).isInstanceOf(GridPatternView.class);
        assertThat(front.getCount()).isEqualTo(15);
        assertThat(back.getCount()).isEqualTo(5);
    }

    @Test
    public void contactSheets_pairsFiveCaptionsWithFifteenBackgroundTiles() {
        final ParallaxGalleryActivity activity = open(AtlasWalk.CONTACT_SHEETS).get();
        final AbstractAdapterView<?, ?> front = activity.findViewById(R.id.atlas_foreground);
        final AbstractAdapterView<?, ?> back = activity.findViewById(R.id.atlas_background);
        assertThat(front.getCount()).isEqualTo(5);
        assertThat(back).isInstanceOf(GridPatternView.class);
        assertThat(back.getCount()).isEqualTo(15);
    }

    @Test
    public void choosingAnotherWalkReplacesItsLayoutAndRestoresThatWalkOnRecreation() {
        final ActivityController<ParallaxGalleryActivity> controller = open(AtlasWalk.FIELD_CARDS);
        final AlertDialog chooser = chooseWalk(controller.get());
        assertThat(chooser.getListView().getCheckedItemPosition())
                .isEqualTo(AtlasWalk.FIELD_CARDS.ordinal());
        assertThat(chooser.getListView().getCount()).isEqualTo(AtlasWalk.values().length);

        shadowOf(chooser).clickOnItem(AtlasWalk.CONTACT_SHEETS.ordinal());
        assertThat(chooser.isShowing()).isFalse();
        assertWalk(controller.get(), AtlasWalk.CONTACT_SHEETS, R.string.atlas_isolated);

        controller.recreate();
        assertWalk(controller.get(), AtlasWalk.CONTACT_SHEETS, R.string.atlas_isolated);
        assertThat(controller.get().<View>findViewById(R.id.atlas_background))
                .isInstanceOf(GridPatternView.class);
    }

    @Test
    public void cancelOrReselectKeepsTheCurrentPair() {
        final ParallaxGalleryActivity activity = open(AtlasWalk.PASSAGE).get();
        final ParallaxView original = pair(activity);
        final AlertDialog chooser = chooseWalk(activity);
        chooser.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
        assertThat(pair(activity)).isSameAs(original);

        shadowOf(chooseWalk(activity)).clickOnItem(AtlasWalk.PASSAGE.ordinal());
        assertThat(pair(activity)).isSameAs(original);
    }

    @Test
    public void rotationKeepsAnOpenWalkChooserAndItsCurrentSelection() {
        final ActivityController<ParallaxGalleryActivity> controller = open(AtlasWalk.SOUNDINGS);
        chooseWalk(controller.get());
        controller.recreate();
        final AlertDialog restored = ShadowAlertDialog.getLatestAlertDialog();
        assertThat(restored.isShowing()).isTrue();
        assertThat(restored.getListView().getCheckedItemPosition())
                .isEqualTo(AtlasWalk.SOUNDINGS.ordinal());
    }

    @Test
    public void regularGridPrintsShowThePlaceAndDetailInsteadOfCompassBearings() {
        final Context context = ApplicationProvider.getApplicationContext();
        final AtlasAdapter adapter =
                AtlasAdapter.forPlane(
                        context,
                        new PlaygroundOptions.Builder().viewKind(ViewKind.gridView).build(),
                        false);
        final FrameLayout parent = new FrameLayout(context);
        final AtlasPrint first = (AtlasPrint) adapter.getView(0, null, parent);
        final TextView mark = (TextView) first.getChildAt(1);
        assertThat(mark.getText().toString()).isEqualTo(adapter.getItem(0));

        adapter.getView(1, first, parent);
        assertThat(mark.getText().toString()).isEqualTo(adapter.getItem(1));
    }

    @Test
    public void magazineGroupHasFourDistinctLabeledDetailsAroundItsOpeningPrint() {
        final Context context = ApplicationProvider.getApplicationContext();
        final PlaygroundOptions options =
                new PlaygroundOptions.Builder()
                        .viewKind(ViewKind.gridPatternView)
                        .pattern(PatternOption.magazine)
                        .build();
        final AtlasAdapter prints = AtlasAdapter.forPlane(context, options, false);
        final AtlasAdapter notes = AtlasAdapter.forPlane(context, options, true);
        final FrameLayout viewport = new FrameLayout(context);
        final AtlasPrint card = (AtlasPrint) prints.getView(1, null, viewport);
        final CoastImage image = (CoastImage) card.getChildAt(0);
        image.layout(0, 0, 150, 150);
        image.setImageDrawable(context.getDrawable(R.drawable.atlas_arch));
        final TextView caption = (TextView) card.getChildAt(1);
        final Set<String> names = new HashSet<>();
        final Set<String> crops = new HashSet<>();
        for (int position = 1; position <= 5; position++) {
            prints.getView(position, card, viewport);
            final String title = caption.getText().toString();
            assertThat(title).isEqualTo(notes.getItem(position));
            names.add(title);
            final Matrix crop = image.getImageMatrix();
            crops.add(crop.toShortString());
        }
        assertThat(names)
                .containsExactlyInAnyOrder(
                        "Fog Arch", "Stone vault", "Blue channel", "Cliff mist", "Cresting wave");
        assertThat(crops).hasSize(5);
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-port-mdpi")
    public void largeTypePreservesTheCaptionAndWalkNavigationInPortrait() {
        RuntimeEnvironment.setFontScale(2f);
        final ParallaxGalleryActivity activity = open(AtlasWalk.PASSAGE).get();
        final AbstractAdapterView<?, ?> front = activity.findViewById(R.id.atlas_foreground);
        final View note = front.getChildAt(0);
        assertTextFits(note.findViewById(R.id.atlas_observation));
        assertTextFits(activity.findViewById(R.id.atlas_mode));
        assertTextFits(activity.findViewById(R.id.atlas_navigate));
        assertThat(front.getHeight()).isGreaterThan(150);
        assertThat(note.getContentDescription().toString()).contains("Signal Point");
    }

    @Test
    @Config(qualifiers = "w640dp-h320dp-land-mdpi")
    public void landscapeKeepsTheStageBesideTheLargeTypeWalkNavigation() {
        RuntimeEnvironment.setFontScale(2f);
        final ParallaxGalleryActivity activity = open(AtlasWalk.SOUNDINGS).get();
        final View stage = activity.findViewById(R.id.atlas_stage);
        final Button navigate = activity.findViewById(R.id.atlas_navigate);
        assertThat(stage.getLeft()).isPositive();
        assertThat(stage.getHeight()).isGreaterThan(150);
        assertTextFits(activity.findViewById(R.id.atlas_mode));
        assertTextFits(navigate);
        assertThat(chooseWalk(activity).isShowing()).isTrue();
    }

    @Test
    public void hardwareBackgroundPlaneDefaultsToOffAndHidesStatus() {
        final ActivityController<ParallaxGalleryActivity> controller = open(AtlasWalk.PASSAGE);
        try {
            final ParallaxGalleryActivity activity = controller.get();
            final Menu menu = createOptionsMenu(activity);
            final MenuItem item = menu.findItem(R.id.atlas_hardware_plane);
            assertThat(item).isNotNull();
            assertThat(item.isCheckable()).isTrue();
            assertThat(item.isChecked()).isFalse();
            assertThat(item.getTitle().toString())
                    .isEqualTo(activity.getString(R.string.atlas_hardware_plane));

            final ParallaxView stagePair = pair(activity);
            assertThat(stagePair.isHardwareBackgroundPlaneEnabled()).isFalse();
            assertThat(stagePair.isHardwareBackgroundPlaneActive()).isFalse();
            assertThat(activity.<View>findViewById(R.id.atlas_plane_status).getVisibility())
                    .isEqualTo(View.GONE);
            assertThat(activity.isPlaneStatusObserving()).isFalse();
            assertThat(activity.hasPlaneStatusAttachListener()).isFalse();
            assertThat(activity.isPlaneStatusUpdatePending()).isFalse();
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void hardwarePlaneToggleSurvivesWalkSwitchesAndRecreationAndTurnsOffCleanly() {
        final ActivityController<ParallaxGalleryActivity> controller = open(AtlasWalk.PASSAGE);
        try {
            final ParallaxGalleryActivity initial = controller.get();
            final Menu initialMenu = createOptionsMenu(initial);
            final MenuItem toggle = initialMenu.findItem(R.id.atlas_hardware_plane);
            assertThat(toggle.isChecked()).isFalse();

            assertThat(initial.onOptionsItemSelected(toggle)).isTrue();
            assertThat(toggle.isChecked()).isTrue();
            assertThat(initial.onPrepareOptionsMenu(initialMenu)).isTrue();
            assertThat(toggle.isChecked()).isTrue();
            final ParallaxView passagePair = pair(initial);
            assertThat(passagePair.isHardwareBackgroundPlaneEnabled()).isTrue();
            assertThat(initial.isPlaneStatusObserving()).isTrue();
            initial.findViewById(R.id.atlas_stage).getViewTreeObserver().dispatchOnPreDraw();
            shadowOf(Looper.getMainLooper()).idle();
            assertPlaneStatusMatches(initial, passagePair.isHardwareBackgroundPlaneActive());

            shadowOf(chooseWalk(initial)).clickOnItem(AtlasWalk.FIELD_LOG.ordinal());
            shadowOf(Looper.getMainLooper()).idle();
            assertWalk(initial, AtlasWalk.FIELD_LOG, R.string.atlas_isolated);
            assertThat(passagePair.isHardwareBackgroundPlaneEnabled()).isFalse();
            final RecyclerParallaxView fieldLogPair = recyclerPair(initial);
            assertThat(fieldLogPair.isHardwareBackgroundPlaneEnabled()).isTrue();
            assertThat(initial.isPlaneStatusObserving()).isTrue();
            initial.findViewById(R.id.atlas_stage).getViewTreeObserver().dispatchOnPreDraw();
            shadowOf(Looper.getMainLooper()).idle();
            assertPlaneStatusMatches(initial, fieldLogPair.isHardwareBackgroundPlaneActive());

            controller.recreate();
            final ParallaxGalleryActivity recreatedLog = controller.get();
            shadowOf(Looper.getMainLooper()).idle();
            assertWalk(recreatedLog, AtlasWalk.FIELD_LOG, R.string.atlas_isolated);
            final Menu recreatedLogMenu = createOptionsMenu(recreatedLog);
            assertThat(recreatedLogMenu.findItem(R.id.atlas_hardware_plane).isChecked()).isTrue();
            final RecyclerParallaxView restoredFieldLog = recyclerPair(recreatedLog);
            assertThat(restoredFieldLog.isHardwareBackgroundPlaneEnabled()).isTrue();
            assertThat(recreatedLog.isPlaneStatusObserving()).isTrue();
            recreatedLog.findViewById(R.id.atlas_stage).getViewTreeObserver().dispatchOnPreDraw();
            shadowOf(Looper.getMainLooper()).idle();
            assertPlaneStatusMatches(
                    recreatedLog, restoredFieldLog.isHardwareBackgroundPlaneActive());

            shadowOf(chooseWalk(recreatedLog)).clickOnItem(AtlasWalk.PASSAGE.ordinal());
            shadowOf(Looper.getMainLooper()).idle();
            assertWalk(recreatedLog, AtlasWalk.PASSAGE, R.string.atlas_strip);
            assertThat(restoredFieldLog.isHardwareBackgroundPlaneEnabled()).isFalse();
            final ParallaxView returnedPassage = pair(recreatedLog);
            assertThat(returnedPassage.isHardwareBackgroundPlaneEnabled()).isTrue();
            assertThat(recreatedLog.isPlaneStatusObserving()).isTrue();
            recreatedLog.findViewById(R.id.atlas_stage).getViewTreeObserver().dispatchOnPreDraw();
            shadowOf(Looper.getMainLooper()).idle();
            assertPlaneStatusMatches(
                    recreatedLog, returnedPassage.isHardwareBackgroundPlaneActive());

            controller.recreate();
            final ParallaxGalleryActivity recreatedPassage = controller.get();
            shadowOf(Looper.getMainLooper()).idle();
            final Menu recreatedMenu = createOptionsMenu(recreatedPassage);
            final MenuItem restoredToggle = recreatedMenu.findItem(R.id.atlas_hardware_plane);
            assertThat(restoredToggle.isChecked()).isTrue();
            final ParallaxView restoredPassage = pair(recreatedPassage);
            assertThat(restoredPassage.isHardwareBackgroundPlaneEnabled()).isTrue();
            assertPlaneStatusMatches(
                    recreatedPassage, restoredPassage.isHardwareBackgroundPlaneActive());

            assertThat(recreatedPassage.onOptionsItemSelected(restoredToggle)).isTrue();
            assertThat(restoredToggle.isChecked()).isFalse();
            assertThat(recreatedPassage.onPrepareOptionsMenu(recreatedMenu)).isTrue();
            assertThat(restoredToggle.isChecked()).isFalse();
            assertThat(restoredPassage.isHardwareBackgroundPlaneEnabled()).isFalse();
            assertThat(restoredPassage.isHardwareBackgroundPlaneActive()).isFalse();
            assertThat(recreatedPassage.isPlaneStatusObserving()).isFalse();
            assertThat(recreatedPassage.hasPlaneStatusAttachListener()).isFalse();
            assertThat(recreatedPassage.isPlaneStatusUpdatePending()).isFalse();
            assertThat(recreatedPassage.<View>findViewById(R.id.atlas_plane_status).getVisibility())
                    .isEqualTo(View.GONE);
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void planeStatusCoalescesDpuActiveAndCanvasFallbackTransitionsOnPreDraw() {
        final ActivityController<ParallaxGalleryActivity> controller = open(AtlasWalk.PASSAGE);
        try {
            final ParallaxGalleryActivity activity = controller.get();
            final AtomicBoolean dpuActive = new AtomicBoolean(false);
            activity.setActivePlaneProbeForTest(new PlaneProbe(dpuActive));
            final Menu menu = createOptionsMenu(activity);
            assertThat(activity.onOptionsItemSelected(menu.findItem(R.id.atlas_hardware_plane)))
                    .isTrue();

            final View stage = activity.findViewById(R.id.atlas_stage);
            final TextView status = activity.findViewById(R.id.atlas_plane_status);
            final String activeLabel = activity.getString(R.string.atlas_hardware_plane_active);
            final String fallbackLabel = activity.getString(R.string.atlas_hardware_plane_fallback);
            assertThat(status.getVisibility()).isEqualTo(View.VISIBLE);
            assertThat(status.getText().toString()).isEqualTo(fallbackLabel);
            assertThat(activity.isPlaneStatusObserving()).isTrue();
            assertThat(activity.isPlaneStatusUpdatePending()).isFalse();

            // Flip to DPU active: pre-draw coalesces via post without mutating TextView inline.
            dpuActive.set(true);
            final int dispatchesBefore = activity.planePreDrawDispatchCountForTest();
            stage.getViewTreeObserver().dispatchOnPreDraw();
            assertThat(activity.planePreDrawDispatchCountForTest()).isEqualTo(dispatchesBefore + 1);
            assertThat(activity.isPlaneStatusUpdatePending()).isTrue();
            assertThat(status.getText().toString()).isEqualTo(fallbackLabel);

            // Duplicate pre-draw before looper drain coalesces into the single pending Runnable.
            stage.getViewTreeObserver().dispatchOnPreDraw();
            assertThat(activity.planePreDrawDispatchCountForTest()).isEqualTo(dispatchesBefore + 2);
            assertThat(activity.isPlaneStatusUpdatePending()).isTrue();
            assertThat(status.getText().toString()).isEqualTo(fallbackLabel);

            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.isPlaneStatusUpdatePending()).isFalse();
            assertThat(status.getText().toString()).isEqualTo(activeLabel);

            // Unchanged state on steady frames schedules no runnable.
            stage.getViewTreeObserver().dispatchOnPreDraw();
            assertThat(activity.isPlaneStatusUpdatePending()).isFalse();

            // Flip back to Canvas fallback: coalesces on pre-draw and updates after idle.
            dpuActive.set(false);
            stage.getViewTreeObserver().dispatchOnPreDraw();
            assertThat(activity.isPlaneStatusUpdatePending()).isTrue();
            assertThat(status.getText().toString()).isEqualTo(activeLabel);

            shadowOf(Looper.getMainLooper()).idle();
            assertThat(activity.isPlaneStatusUpdatePending()).isFalse();
            assertThat(status.getText().toString()).isEqualTo(fallbackLabel);
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void recreatedActivityDefersPreDrawRegistrationUntilWindowAttach() {
        final Context context = ApplicationProvider.getApplicationContext();
        final Intent intent =
                SampleNavigator.intent(context, SampleDestination.atlas(AtlasWalk.PASSAGE));
        final ActivityController<ParallaxGalleryActivity> first =
                Robolectric.buildActivity(ParallaxGalleryActivity.class, intent).setup();
        final Bundle savedState = new Bundle();
        try {
            final Menu menu = createOptionsMenu(first.get());
            assertThat(first.get().onOptionsItemSelected(menu.findItem(R.id.atlas_hardware_plane)))
                    .isTrue();
            first.saveInstanceState(savedState);
        } finally {
            first.pause().stop().destroy();
        }

        final ActivityController<ParallaxGalleryActivity> recreatedController =
                Robolectric.buildActivity(ParallaxGalleryActivity.class, intent);
        try {
            recreatedController.create(savedState);
            final ParallaxGalleryActivity recreated = recreatedController.get();
            final ParallaxView restoredPair = pair(recreated);
            assertThat(restoredPair.isAttachedToWindow()).isFalse();
            assertThat(restoredPair.isHardwareBackgroundPlaneEnabled()).isTrue();
            assertThat(recreated.isPlaneStatusObserving()).isFalse();
            assertThat(recreated.hasPlaneStatusAttachListener()).isTrue();
            assertThat(recreated.<View>findViewById(R.id.atlas_plane_status).getVisibility())
                    .isEqualTo(View.VISIBLE);

            final AtomicBoolean dpuActive = new AtomicBoolean(true);
            recreated.setActivePlaneProbeForTest(new PlaneProbe(dpuActive));
            recreatedController.start().resume().visible();
            shadowOf(Looper.getMainLooper()).idle();

            assertThat(restoredPair.isAttachedToWindow()).isTrue();
            assertThat(recreated.isPlaneStatusObserving()).isTrue();
            assertThat(recreated.hasPlaneStatusAttachListener()).isTrue();
            assertPlaneStatusMatches(recreated, true);

            dpuActive.set(false);
            final FrameLayout stage = recreated.findViewById(R.id.atlas_stage);
            stage.getViewTreeObserver().dispatchOnPreDraw();
            assertThat(recreated.isPlaneStatusUpdatePending()).isTrue();
            shadowOf(Looper.getMainLooper()).idle();
            assertPlaneStatusMatches(recreated, false);

            // Detaching the pair removes both listeners and cancels any pending status runnable.
            dpuActive.set(true);
            stage.getViewTreeObserver().dispatchOnPreDraw();
            assertThat(recreated.isPlaneStatusUpdatePending()).isTrue();
            final int dispatchesBeforeDetach = recreated.planePreDrawDispatchCountForTest();
            stage.removeView(restoredPair);
            assertThat(recreated.isPlaneStatusObserving()).isFalse();
            assertThat(recreated.hasPlaneStatusAttachListener()).isFalse();
            assertThat(recreated.isPlaneStatusUpdatePending()).isFalse();
            stage.getViewTreeObserver().dispatchOnPreDraw();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(recreated.planePreDrawDispatchCountForTest())
                    .isEqualTo(dispatchesBeforeDetach);
            assertPlaneStatusMatches(recreated, false);
        } finally {
            recreatedController.pause().stop().destroy();
        }
    }

    @Test
    public void reduceMotionRefreshesHardwarePlaneStatusWhileEnabled() {
        final ActivityController<ParallaxGalleryActivity> controller = open(AtlasWalk.PASSAGE);
        try {
            final ParallaxGalleryActivity activity = controller.get();
            activity.setActivePlaneProbeForTest(new MotionProbe(activity));
            final Menu menu = createOptionsMenu(activity);
            final MenuItem hardware = menu.findItem(R.id.atlas_hardware_plane);
            final MenuItem reduce = menu.findItem(R.id.atlas_reduce_motion);

            assertThat(activity.onOptionsItemSelected(hardware)).isTrue();
            assertThat(pair(activity).isHardwareBackgroundPlaneEnabled()).isTrue();
            assertPlaneStatusMatches(activity, true);

            assertThat(activity.onOptionsItemSelected(reduce)).isTrue();
            assertThat(activity.isMotionReduced()).isTrue();
            assertThat(reduce.getTitle().toString())
                    .isEqualTo(activity.getString(R.string.system_motion));
            assertThat(pair(activity).isHardwareBackgroundPlaneEnabled()).isTrue();
            assertPlaneStatusMatches(activity, false);

            assertThat(activity.onOptionsItemSelected(reduce)).isTrue();
            assertThat(activity.isMotionReduced()).isFalse();
            assertThat(reduce.getTitle().toString())
                    .isEqualTo(activity.getString(R.string.reduce_motion));
            assertPlaneStatusMatches(activity, true);

            assertThat(activity.onOptionsItemSelected(hardware)).isTrue();
            assertThat(activity.<View>findViewById(R.id.atlas_plane_status).getVisibility())
                    .isEqualTo(View.GONE);
            assertThat(activity.onOptionsItemSelected(reduce)).isTrue();
            assertThat(activity.<View>findViewById(R.id.atlas_plane_status).getVisibility())
                    .isEqualTo(View.GONE);
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void customAtlasPairPreviewSupportsHardwarePlaneToggleAndSurvivesRecreation() {
        final PlaygroundOptions front =
                new PlaygroundOptions.Builder().viewKind(ViewKind.listView).build();
        final PlaygroundOptions back =
                new PlaygroundOptions.Builder().viewKind(ViewKind.gridView).build();
        final AtlasPair customPair =
                new AtlasPair(
                        front,
                        back,
                        ParallaxOptions.Presentation.STRIP,
                        ParallaxOptions.Alignment.CENTER,
                        ParallaxOptions.Curve.LINEAR,
                        ParallaxOptions.Edges.CONTENT,
                        ParallaxOptions.Interior.PAN,
                        ParallaxOptions.Gravity.CENTER,
                        ParallaxOptions.Seam.WRAP,
                        0.5,
                        ParallaxOptions.Fallback.LOCAL);
        final Intent intent =
                SampleNavigator.intent(
                        ApplicationProvider.getApplicationContext(),
                        SampleDestination.atlas(customPair));
        final ActivityController<ParallaxGalleryActivity> controller =
                Robolectric.buildActivity(ParallaxGalleryActivity.class, intent).setup();
        try {
            final ParallaxGalleryActivity initial = controller.get();
            assertThat(pair(initial).isHardwareBackgroundPlaneEnabled()).isFalse();
            assertThat(initial.<View>findViewById(R.id.atlas_plane_status).getVisibility())
                    .isEqualTo(View.GONE);

            final Menu initialMenu = createOptionsMenu(initial);
            final MenuItem initialToggle = initialMenu.findItem(R.id.atlas_hardware_plane);
            assertThat(initial.onOptionsItemSelected(initialToggle)).isTrue();
            assertThat(initialToggle.isChecked()).isTrue();
            assertThat(pair(initial).isHardwareBackgroundPlaneEnabled()).isTrue();
            assertThat(initial.isPlaneStatusObserving()).isTrue();
            assertPlaneStatusMatches(initial, pair(initial).isHardwareBackgroundPlaneActive());

            controller.recreate();
            final ParallaxGalleryActivity recreated = controller.get();
            shadowOf(Looper.getMainLooper()).idle();
            final Menu recreatedMenu = createOptionsMenu(recreated);
            final MenuItem recreatedToggle = recreatedMenu.findItem(R.id.atlas_hardware_plane);
            assertThat(recreatedToggle.isChecked()).isTrue();
            assertThat(pair(recreated).isHardwareBackgroundPlaneEnabled()).isTrue();
            assertThat(recreated.isPlaneStatusObserving()).isTrue();
            assertPlaneStatusMatches(recreated, pair(recreated).isHardwareBackgroundPlaneActive());

            assertThat(recreated.onOptionsItemSelected(recreatedToggle)).isTrue();
            assertThat(recreatedToggle.isChecked()).isFalse();
            assertThat(pair(recreated).isHardwareBackgroundPlaneEnabled()).isFalse();
            assertThat(recreated.isPlaneStatusObserving()).isFalse();
            assertThat(recreated.hasPlaneStatusAttachListener()).isFalse();
            assertThat(recreated.<View>findViewById(R.id.atlas_plane_status).getVisibility())
                    .isEqualTo(View.GONE);
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-port-mdpi")
    public void largeTypeWithHardwarePlaneEnabledFitsWithoutClippingInPortrait() {
        RuntimeEnvironment.setFontScale(2f);
        final ActivityController<ParallaxGalleryActivity> controller = open(AtlasWalk.PASSAGE);
        try {
            final ParallaxGalleryActivity activity = controller.get();
            final Menu menu = createOptionsMenu(activity);
            assertThat(activity.onOptionsItemSelected(menu.findItem(R.id.atlas_hardware_plane)))
                    .isTrue();
            shadowOf(Looper.getMainLooper()).idle();

            final TextView status = activity.findViewById(R.id.atlas_plane_status);
            assertPlaneStatusMatches(activity, pair(activity).isHardwareBackgroundPlaneActive());
            assertTextFits(status);
            assertTextFits(activity.findViewById(R.id.atlas_mode));
            assertTextFits(activity.findViewById(R.id.atlas_navigate));

            final AbstractAdapterView<?, ?> front = activity.findViewById(R.id.atlas_foreground);
            assertThat(front.getHeight()).isGreaterThan(150);
            final View note = front.getChildAt(0);
            assertTextFits(note.findViewById(R.id.atlas_observation));
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    @Config(qualifiers = "w640dp-h320dp-land-mdpi")
    public void landscapeKeepsTheStageBesideLargeTypeControlsWithHardwarePlaneEnabled() {
        RuntimeEnvironment.setFontScale(2f);
        final ActivityController<ParallaxGalleryActivity> controller = open(AtlasWalk.SOUNDINGS);
        try {
            final ParallaxGalleryActivity activity = controller.get();
            final Menu menu = createOptionsMenu(activity);
            assertThat(activity.onOptionsItemSelected(menu.findItem(R.id.atlas_hardware_plane)))
                    .isTrue();
            shadowOf(Looper.getMainLooper()).idle();

            final View stage = activity.findViewById(R.id.atlas_stage);
            final TextView status = activity.findViewById(R.id.atlas_plane_status);
            assertThat(stage.getLeft()).isPositive();
            assertThat(stage.getHeight()).isGreaterThan(150);
            assertPlaneStatusMatches(activity, pair(activity).isHardwareBackgroundPlaneActive());
            assertTextFits(status);
            assertTextFits(activity.findViewById(R.id.atlas_mode));
            assertTextFits(activity.findViewById(R.id.atlas_navigate));
        } finally {
            controller.pause().stop().destroy();
        }
    }

    @Test
    public void destroyingActivityWithHardwarePlaneEnabledCancelsObserverAndCallbacks() {
        final ActivityController<ParallaxGalleryActivity> controller = open(AtlasWalk.PASSAGE);
        final ParallaxGalleryActivity activity = controller.get();
        final AtomicBoolean dpuActive = new AtomicBoolean(false);
        activity.setActivePlaneProbeForTest(new PlaneProbe(dpuActive));
        final Menu menu = createOptionsMenu(activity);
        assertThat(activity.onOptionsItemSelected(menu.findItem(R.id.atlas_hardware_plane)))
                .isTrue();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(activity.isPlaneStatusObserving()).isTrue();
        assertThat(activity.hasPlaneStatusAttachListener()).isTrue();

        final View stage = activity.findViewById(R.id.atlas_stage);
        final TextView status = activity.findViewById(R.id.atlas_plane_status);
        final String fallbackLabel = activity.getString(R.string.atlas_hardware_plane_fallback);
        assertThat(status.getText().toString()).isEqualTo(fallbackLabel);

        // Create a genuinely pending PlaneStatusRunnable before destroy().
        dpuActive.set(true);
        stage.getViewTreeObserver().dispatchOnPreDraw();
        assertThat(activity.isPlaneStatusUpdatePending()).isTrue();
        assertThat(status.getText().toString()).isEqualTo(fallbackLabel);
        final int preDrawCountBeforeDestroy = activity.planePreDrawDispatchCountForTest();
        assertThat(preDrawCountBeforeDestroy).isPositive();

        controller.pause().stop().destroy();
        assertThat(activity.isPlaneStatusObserving()).isFalse();
        assertThat(activity.hasPlaneStatusAttachListener()).isFalse();
        assertThat(activity.isPlaneStatusUpdatePending()).isFalse();

        // Draining the looper must NOT apply the cancelled runnable, and post-destroy pre-draw
        // must NOT invoke the unregistered OnPreDrawListener.
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(status.getText().toString()).isEqualTo(fallbackLabel);
        stage.getViewTreeObserver().dispatchOnPreDraw();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(activity.planePreDrawDispatchCountForTest())
                .isEqualTo(preDrawCountBeforeDestroy);
        assertThat(status.getText().toString()).isEqualTo(fallbackLabel);
        assertThat(activity.isPlaneStatusObserving()).isFalse();
        assertThat(activity.hasPlaneStatusAttachListener()).isFalse();
        assertThat(activity.isPlaneStatusUpdatePending()).isFalse();

        // Finishing skips pending status updates even before onDestroy() runs.
        final ActivityController<ParallaxGalleryActivity> finishingController =
                open(AtlasWalk.PASSAGE);
        try {
            final ParallaxGalleryActivity finishing = finishingController.get();
            final AtomicBoolean finishingActive = new AtomicBoolean(false);
            finishing.setActivePlaneProbeForTest(new PlaneProbe(finishingActive));
            final Menu finishingMenu = createOptionsMenu(finishing);
            assertThat(
                            finishing.onOptionsItemSelected(
                                    finishingMenu.findItem(R.id.atlas_hardware_plane)))
                    .isTrue();
            final TextView finishingStatus = finishing.findViewById(R.id.atlas_plane_status);
            finishingActive.set(true);
            finishing.findViewById(R.id.atlas_stage).getViewTreeObserver().dispatchOnPreDraw();
            assertThat(finishing.isPlaneStatusUpdatePending()).isTrue();
            finishing.finish();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(finishing.isPlaneStatusUpdatePending()).isFalse();
            assertThat(finishingStatus.getText().toString()).isEqualTo(fallbackLabel);
            finishing.findViewById(R.id.atlas_stage).getViewTreeObserver().dispatchOnPreDraw();
            assertThat(finishing.isPlaneStatusUpdatePending()).isFalse();
        } finally {
            finishingController.pause().stop().destroy();
        }

        final ActivityController<ParallaxGalleryActivity> uncreated =
                Robolectric.buildActivity(ParallaxGalleryActivity.class);
        uncreated.destroy();
    }

    private static Menu createOptionsMenu(final ParallaxGalleryActivity activity) {
        final Menu menu = new RoboMenu(activity);
        assertThat(activity.onCreateOptionsMenu(menu)).isTrue();
        assertThat(activity.onPrepareOptionsMenu(menu)).isTrue();
        return menu;
    }

    private static RecyclerParallaxView recyclerPair(final ParallaxGalleryActivity activity) {
        final FrameLayout stage = activity.findViewById(R.id.atlas_stage);
        return (RecyclerParallaxView) stage.getChildAt(0);
    }

    private static void assertPlaneStatusMatches(
            final ParallaxGalleryActivity activity, final boolean active) {
        final TextView status = activity.findViewById(R.id.atlas_plane_status);
        assertThat(status.getVisibility()).isEqualTo(View.VISIBLE);
        final int expected =
                active
                        ? R.string.atlas_hardware_plane_active
                        : R.string.atlas_hardware_plane_fallback;
        assertThat(status.getText().toString()).isEqualTo(activity.getString(expected));
    }

    private static void assertWalk(
            final ParallaxGalleryActivity activity, final AtlasWalk walk, final int presentation) {
        final TextView title = activity.findViewById(R.id.atlas_walk_title);
        final TextView mode = activity.findViewById(R.id.atlas_mode);
        assertThat(title.getText().toString()).isEqualTo(activity.getString(walk.mTitle));
        assertThat(mode.getText().toString()).isEqualTo(activity.getString(presentation));
        if (walk == AtlasWalk.FIELD_LOG) {
            final FrameLayout stage = activity.findViewById(R.id.atlas_stage);
            assertThat(((RecyclerParallaxView) stage.getChildAt(0)).getOptions())
                    .isSameAs(walk.mOptions);
        } else {
            assertThat(pair(activity).getOptions()).isSameAs(walk.mOptions);
        }
    }

    private static ParallaxView pair(final ParallaxGalleryActivity activity) {
        final FrameLayout stage = activity.findViewById(R.id.atlas_stage);
        return (ParallaxView) stage.getChildAt(0);
    }

    private static AlertDialog chooseWalk(final ParallaxGalleryActivity activity) {
        activity.findViewById(R.id.atlas_navigate).performClick();
        return ShadowAlertDialog.getLatestAlertDialog();
    }

    private static void assertTextFits(final TextView text) {
        assertThat(text.getLayout()).isNotNull();
        final int lines = text.getLayout().getLineCount();
        assertThat(lines).isPositive();
        for (int line = 0; line < lines; line++)
            assertThat(text.getLayout().getEllipsisCount(line)).isZero();
        final int bottom = text.getLayout().getLineBottom(lines - 1);
        assertThat(
                        text.getHeight()
                                - text.getCompoundPaddingTop()
                                - text.getCompoundPaddingBottom())
                .isGreaterThanOrEqualTo(bottom);
    }

    private static ActivityController<ParallaxGalleryActivity> open(final AtlasWalk walk) {
        final Intent intent =
                SampleNavigator.intent(
                        ApplicationProvider.getApplicationContext(), SampleDestination.atlas(walk));
        return Robolectric.buildActivity(ParallaxGalleryActivity.class, intent).setup();
    }

    private static int extent(
            final AbstractAdapterView<?, ?> view, final int position, final boolean vertical) {
        final ItemExtentProvider provider = (ItemExtentProvider) view.getAdapter();
        return provider.getItemExtent(position, view, vertical);
    }

    private static final class PlaneProbe implements ActivePlaneProbe {
        private final AtomicBoolean mActive;

        private PlaneProbe(final AtomicBoolean active) {
            mActive = active;
        }

        @Override
        public boolean isHardwarePlaneActive(final View pair) {
            return mActive.get();
        }
    }

    private static final class MotionProbe implements ActivePlaneProbe {
        private final ParallaxGalleryActivity mActivity;

        private MotionProbe(final ParallaxGalleryActivity activity) {
            mActivity = activity;
        }

        @Override
        public boolean isHardwarePlaneActive(final View pair) {
            return !mActivity.isMotionReduced();
        }
    }
}
