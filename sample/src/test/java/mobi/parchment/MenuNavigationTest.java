// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Dialog;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.RadioGroup;
import android.widget.TextView;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.Preset;
import mobi.parchment.playground.ViewKind;
import mobi.parchment.sample.R;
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
        final MenuActivity menu = Robolectric.buildActivity(MenuActivity.class).setup().get();
        for (final Preset preset : Preset.values()) {
            final String title = menu.getString(preset.getTitleResourceId());
            final View card = cardWithTitle(menu, title);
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
        final MenuActivity menu = Robolectric.buildActivity(MenuActivity.class).setup().get();
        cardWithTitle(menu, menu.getString(Preset.snapping.getTitleResourceId())).performClick();
        final Intent example = shadowOf(menu).getNextStartedActivity();
        final PlaygroundOptions conflicting =
                new PlaygroundOptions.Builder()
                        .viewKind(ViewKind.gridView)
                        .isCircularScroll(true)
                        .build();
        example.putExtras(DemoActivity.intentFor(menu, conflicting));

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
        final PlaygroundActivity form =
                Robolectric.buildActivity(PlaygroundActivity.class, editor).setup().get();
        form.<RadioGroup>findViewById(R.id.playground_view_kind)
                .check(R.id.playground_view_kind_grid_pattern_view);
        form.<RadioGroup>findViewById(R.id.playground_orientation)
                .check(R.id.playground_orientation_vertical);
        form.findViewById(R.id.playground_circular_scroll).performClick();
        form.findViewById(R.id.playground_show).performClick();

        final Intent preview = shadowOf(form).getNextStartedActivity();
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
    public void openingPatternGridShowsDifferentSizedPrintsTogether() {
        final Intent example =
                DemoActivity.intentFor(RuntimeEnvironment.getApplication(), Preset.gridPatternView);
        final DemoActivity demo =
                Robolectric.buildActivity(DemoActivity.class, example).setup().get();
        final GridPatternView<?> grid = demo.findViewById(R.id.parchment_view);
        assertThat(grid.getChildCount()).isGreaterThanOrEqualTo(3);
        final View large = grid.getChildAt(0);
        final View small = grid.getChildAt(1);
        assertThat(large.getWidth()).isGreaterThan(small.getWidth());
        assertThat(small.getTop()).isGreaterThanOrEqualTo(large.getBottom());
        assertThat(grid.getChildAt(2).getRight()).isLessThanOrEqualTo(grid.getWidth());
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

    private static View cardWithTitle(final MenuActivity menu, final String title) {
        final ViewGroup items = menu.findViewById(R.id.menu_items);
        for (int index = 0; index < items.getChildCount(); index++) {
            final View row = items.getChildAt(index);
            final TextView heading = row.findViewById(R.id.menu_row_title);
            if (heading != null && title.contentEquals(heading.getText())) {
                return row;
            }
        }
        throw new AssertionError("Missing catalog entry " + title);
    }

    private static String showXml(final DemoActivity demo) {
        demo.findViewById(R.id.demo_show_xml).performClick();
        final Dialog dialog = ShadowDialog.getLatestDialog();
        return dialog.<TextView>findViewById(R.id.demo_xml).getText().toString();
    }
}
