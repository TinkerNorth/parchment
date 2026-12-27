// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.sample;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.test.core.app.ApplicationProvider;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import mobi.parchment.generated.ArchivePrintRowFactory;
import mobi.parchment.generated.PrintSelectionTileFactory;
import mobi.parchment.generated.RecyclingCardFactory;
import mobi.parchment.generated.test.CompilerGrammarTextRoundingFactory;
import mobi.parchment.generated.test.CompilerGrammarThemeAttrsFactory;
import mobi.parchment.generated.test.CompilerGrammarWidgetsFactory;
import mobi.parchment.widget.adapterview.AsyncPoolWarmer;
import mobi.parchment.widget.adapterview.SharedRowPool;
import mobi.parchment.widget.adapterview.SharedRowPoolProvider;
import mobi.parchment.widget.adapterview.TypedViewFactory;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
public final class LayoutCompilerRuntimeIntegrationTest {

    private static final int[] STATE_ENABLED = new int[] {android.R.attr.state_enabled};
    private static final int[] STATE_PRESSED =
            new int[] {android.R.attr.state_enabled, android.R.attr.state_pressed};
    private static final int[] STATE_DISABLED = new int[] {-android.R.attr.state_enabled};

    @Test
    @Config(qualifiers = "w360dp-h640dp-mdpi")
    public void asyncPoolWarmerPrewarmsAndReusesCompiledRowsInRealListView() {
        final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class).setup();
        final Activity activity = controller.get();
        activity.setTheme(R.style.AppTheme);

        final ManualBackgroundExecutor executor = new ManualBackgroundExecutor();
        final SharedRowPool sharedPool = new SharedRowPool(8);
        final TrackingFactory warmFactory = new TrackingFactory(ArchivePrintRowFactory.INSTANCE);

        try {
            // 1. Pre-warm a SharedRowPool off the main thread BEFORE initial ListView layout.
            try (final AsyncPoolWarmer warmer = new AsyncPoolWarmer(activity, executor)) {
                warmer.warm(sharedPool, warmFactory, 0, 5);
                executor.drainAllOnBackgroundThread();
                shadowOf(Looper.getMainLooper()).idle();
            }

            assertThat(warmFactory.mCreatedViews).hasSize(5);
            for (final Thread worker : warmFactory.mCreationThreads) {
                assertThat(worker).isNotSameAs(Thread.currentThread());
            }

            final CompiledArchiveListAdapter adapter =
                    new CompiledArchiveListAdapter(40, ArchivePrintRowFactory.INSTANCE, sharedPool);
            final ListView<CompiledArchiveListAdapter> listView = new ListView<>(activity);
            listView.setAdapter(adapter);
            final FrameLayout root = new FrameLayout(activity);
            root.addView(listView, new FrameLayout.LayoutParams(360, 260));
            activity.setContentView(root);
            layoutExact(listView, 360, 260);
            shadowOf(Looper.getMainLooper()).idle();

            final int visibleInitial = listView.getChildCount();
            assertThat(visibleInitial).isGreaterThanOrEqualTo(3);
            assertThat(visibleInitial).isLessThanOrEqualTo(5);
            // Every initial row came straight from the off-main SharedRowPool with 0 main creates.
            assertThat(adapter.mCreateCount.get()).isZero();
            final Set<View> poolWarmedSet = identitySet(warmFactory.mCreatedViews);
            for (int index = 0; index < visibleInitial; index++) {
                final View child = listView.getChildAt(index);
                assertThat(poolWarmedSet).contains(child);
                assertArchiveRowIntact(child, index);
            }

            // 2. Warm the ListView's local scrap pool off-main and scroll to verify live reuse.
            final int createsBeforeHostWarm = adapter.mCreateCount.get();
            final int viewsBeforeHostWarm = adapter.mCreatedViews.size();
            try (final AsyncPoolWarmer hostWarmer = new AsyncPoolWarmer(activity, executor)) {
                hostWarmer.warm(listView, 0, 4);
                executor.drainAllOnBackgroundThread();
                shadowOf(Looper.getMainLooper()).idle();
            }

            assertThat(adapter.mCreateCount.get()).isEqualTo(createsBeforeHostWarm + 4);
            final List<View> hostWarmedViews =
                    new ArrayList<>(
                            adapter.mCreatedViews.subList(
                                    viewsBeforeHostWarm, adapter.mCreatedViews.size()));
            assertThat(hostWarmedViews).hasSize(4);
            for (int index = viewsBeforeHostWarm;
                    index < adapter.mCreationThreads.size();
                    index++) {
                assertThat(adapter.mCreationThreads.get(index)).isNotSameAs(Thread.currentThread());
            }

            final Set<View> hostWarmedSet = identitySet(hostWarmedViews);
            final int createsBeforeScroll = adapter.mCreateCount.get();
            int adoptedHostWarmed = 0;
            final int stepPx = Math.max(64, listView.getChildAt(0).getHeight());
            for (int step = 0; step < 3; step++) {
                assertThat(listView.scrollByPixels(stepPx)).isEqualTo(stepPx);
                for (int childIndex = 0; childIndex < listView.getChildCount(); childIndex++) {
                    final View child = listView.getChildAt(childIndex);
                    final int position = listView.getPositionForView(child);
                    assertArchiveRowIntact(child, position);
                    if (hostWarmedSet.contains(child)) {
                        adoptedHostWarmed++;
                    }
                }
            }
            assertThat(adoptedHostWarmed).isPositive();
            assertThat(adapter.mCreateCount.get()).isEqualTo(createsBeforeScroll);
        } finally {
            sharedPool.close();
            controller.pause().stop().destroy();
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-mdpi")
    public void asyncPoolWarmerPrewarmsAndReusesCompiledTilesInRealGridPatternView() {
        final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class).setup();
        final Activity activity = controller.get();
        activity.setTheme(R.style.AppTheme);

        final ManualBackgroundExecutor executor = new ManualBackgroundExecutor();
        final SharedRowPool sharedPool = new SharedRowPool(12);
        final TrackingFactory warmFactory = new TrackingFactory(PrintSelectionTileFactory.INSTANCE);

        try {
            // Warm compiled PrintSelectionTileFactory donors off the main thread for
            // GridPatternView.
            try (final AsyncPoolWarmer warmer = new AsyncPoolWarmer(activity, executor)) {
                warmer.warm(sharedPool, warmFactory, 0, 8);
                executor.drainAllOnBackgroundThread();
                shadowOf(Looper.getMainLooper()).idle();
            }

            assertThat(warmFactory.mCreatedViews).hasSize(8);
            for (final Thread worker : warmFactory.mCreationThreads) {
                assertThat(worker).isNotSameAs(Thread.currentThread());
            }

            final GridPatternView<CompiledTileGridAdapter> patternView =
                    new GridPatternView<>(activity);
            patternView.add(
                    Arrays.asList(
                            new GridPatternItemDefinition(0, 0, 1, 2),
                            new GridPatternItemDefinition(1, 0, 1, 1),
                            new GridPatternItemDefinition(1, 1, 1, 1)));
            final CompiledTileGridAdapter adapter =
                    new CompiledTileGridAdapter(36, PrintSelectionTileFactory.INSTANCE, sharedPool);
            patternView.setAdapter(adapter);

            final FrameLayout root = new FrameLayout(activity);
            root.addView(patternView, new FrameLayout.LayoutParams(360, 480));
            activity.setContentView(root);
            layoutExact(patternView, 360, 480);
            shadowOf(Looper.getMainLooper()).idle();

            final Set<View> poolWarmedSet = identitySet(warmFactory.mCreatedViews);
            final List<View> initialTiles = collectBoundTiles(patternView);
            assertThat(initialTiles).isNotEmpty();
            int reusedFromPool = 0;
            for (int index = 0; index < initialTiles.size(); index++) {
                final View tile = initialTiles.get(index);
                assertTileIntact(tile);
                if (poolWarmedSet.contains(tile)) {
                    reusedFromPool++;
                }
            }
            assertThat(reusedFromPool).isEqualTo(initialTiles.size());
            assertThat(adapter.mCreateCount.get()).isZero();

            // Also warm GridPatternView's local tile scrap via AsyncPoolWarmer and scroll through.
            final int viewsBeforeHostWarm = adapter.mCreatedViews.size();
            try (final AsyncPoolWarmer hostWarmer = new AsyncPoolWarmer(activity, executor)) {
                hostWarmer.warm(patternView, 0, 4);
                executor.drainAllOnBackgroundThread();
                shadowOf(Looper.getMainLooper()).idle();
            }
            final List<View> hostWarmedTiles =
                    new ArrayList<>(
                            adapter.mCreatedViews.subList(
                                    viewsBeforeHostWarm, adapter.mCreatedViews.size()));
            assertThat(hostWarmedTiles).hasSize(4);
            final int createsBeforeScroll = adapter.mCreateCount.get();
            final Set<View> allWarmed = identitySet(warmFactory.mCreatedViews);
            allWarmed.addAll(hostWarmedTiles);

            assertThat(patternView.scrollByPixels(220)).isPositive();
            final List<View> scrolledTiles = collectBoundTiles(patternView);
            assertThat(scrolledTiles).isNotEmpty();
            int matchedWarmedAfterScroll = 0;
            for (int index = 0; index < scrolledTiles.size(); index++) {
                final View tile = scrolledTiles.get(index);
                assertTileIntact(tile);
                if (allWarmed.contains(tile)) {
                    matchedWarmedAfterScroll++;
                }
            }
            assertThat(matchedWarmedAfterScroll).isPositive();
            assertThat(adapter.mCreateCount.get()).isEqualTo(createsBeforeScroll);
        } finally {
            sharedPool.close();
            controller.pause().stop().destroy();
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-mdpi")
    public void contextThemeWrapperMaintainsFidelityWithoutLeakedWrapperOrThemePollution() {
        final Context appContext = ApplicationProvider.getApplicationContext();
        final Context baseLightContext =
                new ContextThemeWrapper(
                        appContext, android.R.style.Theme_Material_Light_NoActionBar);
        final Context customThemeContext =
                new ContextThemeWrapper(baseLightContext, R.style.CompilerGrammarTestTheme);
        final Context darkThemeContext =
                new ContextThemeWrapper(
                        baseLightContext, android.R.style.Theme_Material_NoActionBar);
        // Overlay custom grammar attributes with force=false so Dark Material's textColorPrimary
        // and system attributes remain intact while LayoutInflater can also inflate the fixture.
        darkThemeContext.getTheme().applyStyle(R.style.CompilerGrammarTestTheme, false);

        // Base light theme must not define custom grammar attrs before factory calls.
        final TypedValue probe = new TypedValue();
        assertThat(
                        baseLightContext
                                .getTheme()
                                .resolveAttribute(R.attr.compilerTestDimen, probe, true))
                .isFalse();

        final FrameLayout customParent = new FrameLayout(customThemeContext);
        final FrameLayout customInflated =
                (FrameLayout)
                        LayoutInflater.from(customThemeContext)
                                .inflate(
                                        R.layout.compiler_grammar_theme_attrs, customParent, false);
        final FrameLayout customCompiled =
                (FrameLayout)
                        CompilerGrammarThemeAttrsFactory.INSTANCE.createView(
                                customThemeContext, customParent, 0);

        final FrameLayout darkParent = new FrameLayout(darkThemeContext);
        final FrameLayout darkInflated =
                (FrameLayout)
                        LayoutInflater.from(darkThemeContext)
                                .inflate(R.layout.compiler_grammar_theme_attrs, darkParent, false);
        final FrameLayout darkCompiled =
                (FrameLayout)
                        CompilerGrammarThemeAttrsFactory.INSTANCE.createView(
                                darkThemeContext, darkParent, 0);

        final FrameLayout baseParent = new FrameLayout(baseLightContext);
        final FrameLayout baseCompiled =
                (FrameLayout)
                        CompilerGrammarThemeAttrsFactory.INSTANCE.createView(
                                baseLightContext, baseParent, 0);

        // 1. Custom theme attrs match LayoutInflater identically.
        assertThemeAttrsStructureParity(customCompiled, customInflated);
        assertThemeAttrsStructureParity(darkCompiled, darkInflated);
        assertThat(customCompiled.getPaddingLeft()).isEqualTo(10);
        final TextView customText = customCompiled.findViewById(R.id.grammar_theme_text_custom);
        assertThat(customText.getTextSize()).isEqualTo(17f);

        // 2. Dark vs Light sibling wrappers resolve distinct android:attr/textColorPrimary with
        // full LayoutInflater parity and zero cross-contamination.
        final TextView darkAndroidText = darkCompiled.findViewById(R.id.grammar_theme_text_android);
        final TextView darkInflatedText =
                darkInflated.findViewById(R.id.grammar_theme_text_android);
        final TextView lightAndroidText =
                customCompiled.findViewById(R.id.grammar_theme_text_android);
        final TextView lightInflatedText =
                customInflated.findViewById(R.id.grammar_theme_text_android);
        final TextView baseAndroidText = baseCompiled.findViewById(R.id.grammar_theme_text_android);
        assertSameColorStateList(darkAndroidText.getTextColors(), darkInflatedText.getTextColors());
        assertSameColorStateList(
                lightAndroidText.getTextColors(), lightInflatedText.getTextColors());
        assertThat(darkAndroidText.getCurrentTextColor())
                .isNotEqualTo(lightAndroidText.getCurrentTextColor());
        assertThat(baseAndroidText.getCurrentTextColor())
                .isEqualTo(lightAndroidText.getCurrentTextColor());

        // 3. Base context's theme was never mutated or polluted by sibling ContextThemeWrappers.
        assertThat(
                        baseLightContext
                                .getTheme()
                                .resolveAttribute(R.attr.compilerTestDimen, probe, true))
                .isFalse();
        assertThat(baseCompiled.getPaddingLeft()).isZero();
        assertThat(baseCompiled.getForeground()).isNull();
        // Base context still inflates standard layouts (e.g. compiler_grammar_widgets) with parity.
        final LinearLayout baseWidgetsInflated =
                (LinearLayout)
                        LayoutInflater.from(baseLightContext)
                                .inflate(R.layout.compiler_grammar_widgets, baseParent, false);
        final LinearLayout baseWidgetsCompiled =
                (LinearLayout)
                        CompilerGrammarWidgetsFactory.INSTANCE.createView(
                                baseLightContext, baseParent, 0);
        assertAllTextSizesMatch(baseWidgetsCompiled, baseWidgetsInflated);

        // 4. AsyncPoolWarmer with themeResId wraps host context in ContextThemeWrapper during
        // off-main factory creation, keys SharedRowPool by host context identity, and leaves
        // hostContext's theme completely unpolluted.
        final ManualBackgroundExecutor executor = new ManualBackgroundExecutor();
        final SharedRowPool pool = new SharedRowPool(4);
        final List<Context> factoryContexts = Collections.synchronizedList(new ArrayList<>());
        final List<View> warmedViews = Collections.synchronizedList(new ArrayList<>());
        try {
            try (final AsyncPoolWarmer warmer =
                    new AsyncPoolWarmer(
                            baseLightContext, R.style.CompilerGrammarTestTheme, executor)) {
                warmer.warm(
                        pool,
                        new RecordingThemeFactory(
                                CompilerGrammarThemeAttrsFactory.INSTANCE,
                                factoryContexts,
                                warmedViews),
                        0,
                        2);
                executor.drainAllOnBackgroundThread();
                shadowOf(Looper.getMainLooper()).idle();
            }

            assertThat(warmedViews).hasSize(2);
            assertThat(factoryContexts).hasSize(2);
            for (final Context seen : factoryContexts) {
                assertThat(seen).isInstanceOf(ContextThemeWrapper.class);
                assertThat(((ContextThemeWrapper) seen).getBaseContext())
                        .isSameAs(baseLightContext);
                assertThat(seen).isNotSameAs(baseLightContext);
            }
            // Host context theme remains completely unpolluted after themed AsyncPoolWarmer run.
            assertThat(
                            baseLightContext
                                    .getTheme()
                                    .resolveAttribute(R.attr.compilerTestDimen, probe, true))
                    .isFalse();

            // Mount a ListView constructed with baseLightContext + SharedRowPoolProvider:
            // it must adopt the warmed themed views keyed by baseLightContext identity.
            final CompiledThemeListAdapter adapter =
                    new CompiledThemeListAdapter(
                            10, CompilerGrammarThemeAttrsFactory.INSTANCE, pool);
            final ListView<CompiledThemeListAdapter> listView = new ListView<>(baseLightContext);
            listView.setAdapter(adapter);
            layoutExact(listView, 360, 400);

            assertThat(listView.getChildCount()).isGreaterThanOrEqualTo(2);
            final Set<View> warmedSet = identitySet(warmedViews);
            int adoptedCount = 0;
            for (int index = 0; index < listView.getChildCount(); index++) {
                final View child = listView.getChildAt(index);
                if (warmedSet.contains(child)) {
                    adoptedCount++;
                    assertThemeAttrsStructureParity((FrameLayout) child, customInflated);
                    assertThat(child.getContext()).isInstanceOf(ContextThemeWrapper.class);
                    assertThat(((ContextThemeWrapper) child.getContext()).getBaseContext())
                            .isSameAs(baseLightContext);
                }
            }
            assertThat(adoptedCount).isEqualTo(2);
        } finally {
            pool.close();
        }

        // 5. Generated factory singletons are strictly stateless: no Context/Theme/Resources
        // caches.
        assertStatelessFactoryClass(ArchivePrintRowFactory.class);
        assertStatelessFactoryClass(PrintSelectionTileFactory.class);
        assertStatelessFactoryClass(RecyclingCardFactory.class);
        assertStatelessFactoryClass(CompilerGrammarThemeAttrsFactory.class);
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void darkModeUiModeNightYesMatchesLayoutInflaterResourceResolutionAndPixels() {
        final Context appContext = ApplicationProvider.getApplicationContext();
        assertThat(
                        appContext.getResources().getConfiguration().uiMode
                                & Configuration.UI_MODE_NIGHT_MASK)
                .isEqualTo(Configuration.UI_MODE_NIGHT_YES);

        // Compare DayNight platform theme under UI_MODE_NIGHT_YES vs explicit UI_MODE_NIGHT_NO.
        // Overlay custom grammar attrs with force=false so DayNight's light/dark attributes remain
        // authoritative for both LayoutInflater and CompilerGrammarThemeAttrsFactory.
        final Context nightDayNightContext =
                new ContextThemeWrapper(appContext, android.R.style.Theme_DeviceDefault_DayNight);
        nightDayNightContext.getTheme().applyStyle(R.style.CompilerGrammarTestTheme, false);
        final Configuration dayConfig =
                new Configuration(appContext.getResources().getConfiguration());
        dayConfig.uiMode =
                (dayConfig.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                        | Configuration.UI_MODE_NIGHT_NO;
        final Context dayDayNightContext =
                new ContextThemeWrapper(
                        appContext.createConfigurationContext(dayConfig),
                        android.R.style.Theme_DeviceDefault_DayNight);
        dayDayNightContext.getTheme().applyStyle(R.style.CompilerGrammarTestTheme, false);

        final FrameLayout nightParent = new FrameLayout(nightDayNightContext);
        final FrameLayout nightInflated =
                (FrameLayout)
                        LayoutInflater.from(nightDayNightContext)
                                .inflate(R.layout.compiler_grammar_theme_attrs, nightParent, false);
        final FrameLayout nightCompiled =
                (FrameLayout)
                        CompilerGrammarThemeAttrsFactory.INSTANCE.createView(
                                nightDayNightContext, nightParent, 0);

        final FrameLayout dayParent = new FrameLayout(dayDayNightContext);
        final FrameLayout dayInflated =
                (FrameLayout)
                        LayoutInflater.from(dayDayNightContext)
                                .inflate(R.layout.compiler_grammar_theme_attrs, dayParent, false);
        final FrameLayout dayCompiled =
                (FrameLayout)
                        CompilerGrammarThemeAttrsFactory.INSTANCE.createView(
                                dayDayNightContext, dayParent, 0);

        final TextView nightAndroidCompiled =
                nightCompiled.findViewById(R.id.grammar_theme_text_android);
        final TextView nightAndroidInflated =
                nightInflated.findViewById(R.id.grammar_theme_text_android);
        final TextView dayAndroidCompiled =
                dayCompiled.findViewById(R.id.grammar_theme_text_android);
        final TextView dayAndroidInflated =
                dayInflated.findViewById(R.id.grammar_theme_text_android);

        // Prove UI_MODE_NIGHT_YES genuinely changes DayNight textColorPrimary vs UI_MODE_NIGHT_NO!
        assertThat(nightAndroidCompiled.getCurrentTextColor())
                .isNotEqualTo(dayAndroidCompiled.getCurrentTextColor());
        assertSameColorStateList(
                nightAndroidCompiled.getTextColors(), nightAndroidInflated.getTextColors());
        assertSameColorStateList(
                dayAndroidCompiled.getTextColors(), dayAndroidInflated.getTextColors());
        assertThat(nightAndroidCompiled.getCurrentTextColor())
                .isEqualTo(nightAndroidInflated.getCurrentTextColor());
        measureLayoutAndAssertTreeParity(nightCompiled, nightInflated, 360, 800, true);
        measureLayoutAndAssertTreeParity(dayCompiled, dayInflated, 360, 800, true);

        // Also verify programmatic createConfigurationContext(UI_MODE_NIGHT_YES) with sample
        // AppTheme across ArchivePrintRowFactory, PrintSelectionTileFactory, and
        // RecyclingCardFactory.
        final Configuration explicitNight =
                new Configuration(appContext.getResources().getConfiguration());
        explicitNight.uiMode =
                (explicitNight.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                        | Configuration.UI_MODE_NIGHT_YES;
        final Context nightAppContext =
                new ContextThemeWrapper(
                        appContext.createConfigurationContext(explicitNight), R.style.AppTheme);
        assertThat(
                        nightAppContext.getResources().getConfiguration().uiMode
                                & Configuration.UI_MODE_NIGHT_MASK)
                .isEqualTo(Configuration.UI_MODE_NIGHT_YES);

        assertSampleFactoriesParity(nightAppContext, true);
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp-420dpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void fontScale2xMatchesLayoutInflaterTextSizesLayoutAndPixelsAt420dpi() {
        final Context appContext = ApplicationProvider.getApplicationContext();
        final Context scale1AppContext = new ContextThemeWrapper(appContext, R.style.AppTheme);
        final Context scale1GrammarContext =
                new ContextThemeWrapper(appContext, R.style.CompilerGrammarTestTheme);

        // Capture baseline 1.0x text sizes before switching to fontScale = 2.0f.
        final FrameLayout baseParent = new FrameLayout(scale1AppContext);
        final LinearLayout archive1x =
                (LinearLayout)
                        ArchivePrintRowFactory.INSTANCE.createView(scale1AppContext, baseParent, 0);
        final float archiveTitle1x =
                archive1x.<TextView>findViewById(R.id.archive_print_title).getTextSize();
        final LinearLayout rounding1x =
                (LinearLayout)
                        CompilerGrammarTextRoundingFactory.INSTANCE.createView(
                                scale1GrammarContext, new FrameLayout(scale1GrammarContext), 0);
        final float sp14At1x =
                rounding1x.<TextView>findViewById(R.id.rounding_literal_14sp).getTextSize();
        final float dp13At1x =
                rounding1x.<TextView>findViewById(R.id.rounding_literal_13dp).getTextSize();

        // Apply Configuration.fontScale = 2.0f via createConfigurationContext AND
        // RuntimeEnvironment.
        final Configuration config2x =
                new Configuration(appContext.getResources().getConfiguration());
        config2x.fontScale = 2.0f;
        final Context config2xApp =
                new ContextThemeWrapper(
                        appContext.createConfigurationContext(config2x), R.style.AppTheme);
        final Context config2xGrammar =
                new ContextThemeWrapper(
                        appContext.createConfigurationContext(config2x),
                        R.style.CompilerGrammarTestTheme);
        assertThat(config2xApp.getResources().getConfiguration().fontScale).isEqualTo(2.0f);

        // 1. Sample production factories at fontScale = 2.0f (structure, text sizes, pixels).
        assertSampleFactoriesParity(config2xApp, true);
        final LinearLayout archive2x =
                (LinearLayout)
                        ArchivePrintRowFactory.INSTANCE.createView(
                                config2xApp, new FrameLayout(config2xApp), 0);
        final float archiveTitle2x =
                archive2x.<TextView>findViewById(R.id.archive_print_title).getTextSize();
        assertThat(archiveTitle2x).isGreaterThan(archiveTitle1x * 1.8f);

        // 2. Grammar factories (sp scaling + dp invariance + theme attr text sizes + widgets).
        final FrameLayout grammarParent = new FrameLayout(config2xGrammar);
        final LayoutInflater grammarInflater = LayoutInflater.from(config2xGrammar);

        final LinearLayout roundingInflated2x =
                (LinearLayout)
                        grammarInflater.inflate(
                                R.layout.compiler_grammar_text_rounding, grammarParent, false);
        final LinearLayout roundingCompiled2x =
                (LinearLayout)
                        CompilerGrammarTextRoundingFactory.INSTANCE.createView(
                                config2xGrammar, grammarParent, 0);
        assertAllTextSizesMatch(roundingCompiled2x, roundingInflated2x);
        final float sp14At2x =
                roundingCompiled2x.<TextView>findViewById(R.id.rounding_literal_14sp).getTextSize();
        final float dp13At2x =
                roundingCompiled2x.<TextView>findViewById(R.id.rounding_literal_13dp).getTextSize();
        assertThat(sp14At2x).isGreaterThan(sp14At1x * 1.8f);
        assertThat(dp13At2x).isEqualTo(dp13At1x);
        measureLayoutAndAssertTreeParity(roundingCompiled2x, roundingInflated2x, 1080, 5000, true);

        final FrameLayout themeInflated2x =
                (FrameLayout)
                        grammarInflater.inflate(
                                R.layout.compiler_grammar_theme_attrs, grammarParent, false);
        final FrameLayout themeCompiled2x =
                (FrameLayout)
                        CompilerGrammarThemeAttrsFactory.INSTANCE.createView(
                                config2xGrammar, grammarParent, 0);
        assertAllTextSizesMatch(themeCompiled2x, themeInflated2x);
        measureLayoutAndAssertTreeParity(themeCompiled2x, themeInflated2x, 1080, 2000, true);

        final LinearLayout widgetsInflated2x =
                (LinearLayout)
                        grammarInflater.inflate(
                                R.layout.compiler_grammar_widgets, grammarParent, false);
        final LinearLayout widgetsCompiled2x =
                (LinearLayout)
                        CompilerGrammarWidgetsFactory.INSTANCE.createView(
                                config2xGrammar, grammarParent, 0);
        assertAllTextSizesMatch(widgetsCompiled2x, widgetsInflated2x);
        measureLayoutAndAssertTreeParity(widgetsCompiled2x, widgetsInflated2x, 1080, 3000, true);

        // 3. Global RuntimeEnvironment.setFontScale(2.0f) inside a real mounted ListView.
        RuntimeEnvironment.setFontScale(2.0f);
        final ActivityController<Activity> controller =
                Robolectric.buildActivity(Activity.class).setup();
        try {
            final Activity activity = controller.get();
            activity.setTheme(R.style.AppTheme);
            assertThat(activity.getResources().getConfiguration().fontScale).isEqualTo(2.0f);

            final CompiledArchiveListAdapter adapter =
                    new CompiledArchiveListAdapter(20, ArchivePrintRowFactory.INSTANCE, null);
            final ListView<CompiledArchiveListAdapter> listView = new ListView<>(activity);
            listView.setAdapter(adapter);
            activity.setContentView(listView, new FrameLayout.LayoutParams(1080, 1200));
            layoutExact(listView, 1080, 1200);
            shadowOf(Looper.getMainLooper()).idle();

            final LinearLayout inflatedReference =
                    (LinearLayout)
                            LayoutInflater.from(activity)
                                    .inflate(R.layout.archive_print_row, listView, false);
            assertThat(listView.getChildCount()).isPositive();
            for (int index = 0; index < listView.getChildCount(); index++) {
                final View child = listView.getChildAt(index);
                assertAllTextSizesMatch(child, inflatedReference);
            }
        } finally {
            controller.pause().stop().destroy();
        }
    }

    private static void assertSampleFactoriesParity(
            final Context context, final boolean verifyPixels) {
        final FrameLayout parent = new FrameLayout(context);
        final LayoutInflater inflater = LayoutInflater.from(context);

        // ArchivePrintRowFactory
        final LinearLayout archiveInflated =
                (LinearLayout) inflater.inflate(R.layout.archive_print_row, parent, false);
        final LinearLayout archiveCompiled =
                (LinearLayout) ArchivePrintRowFactory.INSTANCE.createView(context, parent, 0);
        bindArchiveRow(archiveInflated, "Plate 01");
        bindArchiveRow(archiveCompiled, "Plate 01");
        assertAllTextSizesMatch(archiveCompiled, archiveInflated);
        measureLayoutAndAssertTreeParity(archiveCompiled, archiveInflated, 720, 600, verifyPixels);

        // PrintSelectionTileFactory
        final FrameLayout tileInflated =
                (FrameLayout) inflater.inflate(R.layout.print_selection_tile, parent, false);
        final FrameLayout tileCompiled =
                (FrameLayout) PrintSelectionTileFactory.INSTANCE.createView(context, parent, 0);
        bindTileRow(tileInflated, "Fog Arch", "01");
        bindTileRow(tileCompiled, "Fog Arch", "01");
        assertAllTextSizesMatch(tileCompiled, tileInflated);
        measureLayoutAndAssertTreeParity(tileCompiled, tileInflated, 360, 480, verifyPixels);

        // RecyclingCardFactory
        final ViewGroup cardInflated =
                (ViewGroup) inflater.inflate(R.layout.recycling_card, parent, false);
        final ViewGroup cardCompiled =
                (ViewGroup) RecyclingCardFactory.INSTANCE.createView(context, parent, 0);
        bindRecyclingCard(cardInflated, "Day 01", "Card 1 · 1 bind");
        bindRecyclingCard(cardCompiled, "Day 01", "Card 1 · 1 bind");
        assertAllTextSizesMatch(cardCompiled, cardInflated);
        measureLayoutAndAssertTreeParity(cardCompiled, cardInflated, 320, 600, verifyPixels);
    }

    private static void bindArchiveRow(final View row, final String title) {
        row.<TextView>findViewById(R.id.archive_print_title).setText(title);
    }

    private static void bindTileRow(final View tile, final String caption, final String indexText) {
        tile.<TextView>findViewById(R.id.demo_caption).setText(caption);
        tile.<TextView>findViewById(R.id.demo_index).setText(indexText);
    }

    private static void bindRecyclingCard(
            final View card, final String day, final String bindLabel) {
        card.<TextView>findViewById(R.id.recycling_day).setText(day);
        card.<TextView>findViewById(R.id.recycling_label).setText(bindLabel);
    }

    private static void assertArchiveRowIntact(final View row, final int expectedPosition) {
        assertThat(row).isInstanceOf(LinearLayout.class);
        final TextView title = row.findViewById(R.id.archive_print_title);
        assertThat(title).isNotNull();
        assertThat(title.getText().toString()).isEqualTo("Print #" + expectedPosition);
        assertThat(row.<View>findViewById(R.id.archive_grip)).isNotNull();
        assertThat(row.<View>findViewById(R.id.archive_toggle)).isNotNull();
        assertThat(row.<View>findViewById(R.id.archive_confirm)).isNotNull();
        assertThat(row.getWidth()).isPositive();
        assertThat(row.getHeight()).isPositive();
    }

    private static void assertTileIntact(final View tile) {
        assertThat(tile).isInstanceOf(FrameLayout.class);
        final TextView caption = tile.findViewById(R.id.demo_caption);
        final TextView index = tile.findViewById(R.id.demo_index);
        assertThat(caption).isNotNull();
        assertThat(caption.getText().toString()).startsWith("Tile #");
        assertThat(index).isNotNull();
        assertThat(tile.<View>findViewById(R.id.demo_artwork)).isNotNull();
        assertThat(tile.<View>findViewById(R.id.print_selection_mark)).isNotNull();
        assertThat(tile.getWidth()).isPositive();
        assertThat(tile.getHeight()).isPositive();
    }

    private static List<View> collectBoundTiles(final GridPatternView<?> patternView) {
        final List<View> tiles = new ArrayList<>();
        for (int groupIndex = 0; groupIndex < patternView.getChildCount(); groupIndex++) {
            final View child = patternView.getChildAt(groupIndex);
            if (child.findViewById(R.id.demo_caption) != null) {
                tiles.add(child);
            } else if (child instanceof ViewGroup) {
                final ViewGroup group = (ViewGroup) child;
                for (int tileIndex = 0; tileIndex < group.getChildCount(); tileIndex++) {
                    final View tile = group.getChildAt(tileIndex);
                    if (tile.findViewById(R.id.demo_caption) != null) {
                        tiles.add(tile);
                    }
                }
            }
        }
        return tiles;
    }

    private static void assertThemeAttrsStructureParity(
            final FrameLayout compiled, final FrameLayout inflated) {
        assertThat(compiled.getPaddingLeft()).isEqualTo(inflated.getPaddingLeft());
        assertThat(compiled.getPaddingTop()).isEqualTo(inflated.getPaddingTop());
        assertThat(compiled.getPaddingRight()).isEqualTo(inflated.getPaddingRight());
        assertThat(compiled.getPaddingBottom()).isEqualTo(inflated.getPaddingBottom());
        assertThat(compiled.getForeground() != null).isEqualTo(inflated.getForeground() != null);

        final TextView compiledCustom = compiled.findViewById(R.id.grammar_theme_text_custom);
        final TextView inflatedCustom = inflated.findViewById(R.id.grammar_theme_text_custom);
        assertThat(compiledCustom.getTextSize()).isEqualTo(inflatedCustom.getTextSize());
        assertThat(compiledCustom.getElevation()).isEqualTo(inflatedCustom.getElevation());
        assertThat(compiledCustom.getLineSpacingExtra())
                .isEqualTo(inflatedCustom.getLineSpacingExtra());
        assertSameColorStateList(compiledCustom.getTextColors(), inflatedCustom.getTextColors());

        final TextView compiledAndroid = compiled.findViewById(R.id.grammar_theme_text_android);
        final TextView inflatedAndroid = inflated.findViewById(R.id.grammar_theme_text_android);
        assertThat(compiledAndroid.getTextSize()).isEqualTo(inflatedAndroid.getTextSize());
        assertSameColorStateList(compiledAndroid.getTextColors(), inflatedAndroid.getTextColors());
    }

    private static void assertStatelessFactoryClass(final Class<?> factoryClass) {
        for (final Field field : factoryClass.getDeclaredFields()) {
            final Class<?> fieldType = field.getType();
            assertThat(Context.class.isAssignableFrom(fieldType)).isFalse();
            assertThat(Resources.class.isAssignableFrom(fieldType)).isFalse();
            assertThat(Resources.Theme.class.isAssignableFrom(fieldType)).isFalse();
            assertThat(View.class.isAssignableFrom(fieldType)).isFalse();
            if (!Modifier.isStatic(field.getModifiers())) {
                assertThat(field.isSynthetic()).isTrue();
            }
        }
    }

    private static void assertAllTextSizesMatch(final View compiled, final View inflated) {
        assertThat(compiled.getClass()).isEqualTo(inflated.getClass());
        if (compiled instanceof TextView) {
            final TextView compiledText = (TextView) compiled;
            final TextView inflatedText = (TextView) inflated;
            assertThat(compiledText.getTextSize()).isEqualTo(inflatedText.getTextSize());
            assertThat(compiledText.getLineSpacingExtra())
                    .isEqualTo(inflatedText.getLineSpacingExtra());
        }
        if (compiled instanceof ViewGroup) {
            final ViewGroup compiledGroup = (ViewGroup) compiled;
            final ViewGroup inflatedGroup = (ViewGroup) inflated;
            assertThat(compiledGroup.getChildCount()).isEqualTo(inflatedGroup.getChildCount());
            for (int index = 0; index < compiledGroup.getChildCount(); index++) {
                assertAllTextSizesMatch(
                        compiledGroup.getChildAt(index), inflatedGroup.getChildAt(index));
            }
        }
    }

    private static void assertSameColorStateList(
            final ColorStateList compiled, final ColorStateList inflated) {
        assertThat(compiled).isNotNull();
        assertThat(inflated).isNotNull();
        assertThat(compiled.getDefaultColor()).isEqualTo(inflated.getDefaultColor());
        assertThat(compiled.getColorForState(STATE_ENABLED, 0))
                .isEqualTo(inflated.getColorForState(STATE_ENABLED, 0));
        assertThat(compiled.getColorForState(STATE_PRESSED, 0))
                .isEqualTo(inflated.getColorForState(STATE_PRESSED, 0));
        assertThat(compiled.getColorForState(STATE_DISABLED, 0))
                .isEqualTo(inflated.getColorForState(STATE_DISABLED, 0));
    }

    private static void measureLayoutAndAssertTreeParity(
            final View compiled,
            final View inflated,
            final int widthPx,
            final int maxHeightPx,
            final boolean verifyPixels) {
        final int widthSpec = View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY);
        final int heightSpec =
                View.MeasureSpec.makeMeasureSpec(maxHeightPx, View.MeasureSpec.AT_MOST);
        inflated.measure(widthSpec, heightSpec);
        compiled.measure(widthSpec, heightSpec);
        assertThat(compiled.getMeasuredWidth()).isEqualTo(inflated.getMeasuredWidth());
        assertThat(compiled.getMeasuredHeight()).isEqualTo(inflated.getMeasuredHeight());

        inflated.layout(0, 0, inflated.getMeasuredWidth(), inflated.getMeasuredHeight());
        compiled.layout(0, 0, compiled.getMeasuredWidth(), compiled.getMeasuredHeight());
        assertTreeBoundsMatch(compiled, inflated);

        if (verifyPixels && inflated.getWidth() > 0 && inflated.getHeight() > 0) {
            final Bitmap inflatedBitmap = drawToBitmap(inflated);
            final Bitmap compiledBitmap = drawToBitmap(compiled);
            assertThat(compiledBitmap.sameAs(inflatedBitmap)).isTrue();
        }
    }

    private static void assertTreeBoundsMatch(final View compiled, final View inflated) {
        assertThat(compiled.getClass()).isEqualTo(inflated.getClass());
        assertThat(compiled.getId()).isEqualTo(inflated.getId());
        assertThat(compiled.getVisibility()).isEqualTo(inflated.getVisibility());
        assertThat(compiled.getLeft()).isEqualTo(inflated.getLeft());
        assertThat(compiled.getTop()).isEqualTo(inflated.getTop());
        assertThat(compiled.getRight()).isEqualTo(inflated.getRight());
        assertThat(compiled.getBottom()).isEqualTo(inflated.getBottom());
        if (compiled instanceof ViewGroup) {
            final ViewGroup compiledGroup = (ViewGroup) compiled;
            final ViewGroup inflatedGroup = (ViewGroup) inflated;
            assertThat(compiledGroup.getChildCount()).isEqualTo(inflatedGroup.getChildCount());
            for (int index = 0; index < compiledGroup.getChildCount(); index++) {
                assertTreeBoundsMatch(
                        compiledGroup.getChildAt(index), inflatedGroup.getChildAt(index));
            }
        }
    }

    private static Bitmap drawToBitmap(final View view) {
        final Bitmap bitmap =
                Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(bitmap);
        view.draw(canvas);
        return bitmap;
    }

    private static void layoutExact(final View view, final int width, final int height) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private static Set<View> identitySet(final List<View> views) {
        final Set<View> set = Collections.newSetFromMap(new IdentityHashMap<>());
        set.addAll(views);
        return set;
    }

    private static final class TrackingFactory implements TypedViewFactory {
        private final TypedViewFactory mDelegate;
        final List<View> mCreatedViews = Collections.synchronizedList(new ArrayList<>());
        final List<Thread> mCreationThreads = Collections.synchronizedList(new ArrayList<>());

        TrackingFactory(final TypedViewFactory delegate) {
            mDelegate = delegate;
        }

        @NonNull
        @Override
        public View createView(
                @NonNull final Context context, final ViewGroup parent, final int viewType) {
            mCreationThreads.add(Thread.currentThread());
            final View created = mDelegate.createView(context, parent, viewType);
            mCreatedViews.add(created);
            return created;
        }
    }

    private static final class RecordingThemeFactory implements TypedViewFactory {
        private final TypedViewFactory mDelegate;
        private final List<Context> mSeenContexts;
        private final List<View> mCreatedViews;

        RecordingThemeFactory(
                final TypedViewFactory delegate,
                final List<Context> seenContexts,
                final List<View> createdViews) {
            mDelegate = delegate;
            mSeenContexts = seenContexts;
            mCreatedViews = createdViews;
        }

        @NonNull
        @Override
        public View createView(
                @NonNull final Context context, final ViewGroup parent, final int viewType) {
            mSeenContexts.add(context);
            final View created = mDelegate.createView(context, parent, viewType);
            mCreatedViews.add(created);
            return created;
        }
    }

    private static final class CompiledArchiveListAdapter extends BaseAdapter
            implements TypedViewFactory, SharedRowPoolProvider {
        private final int mCount;
        private final TypedViewFactory mFactory;
        private final SharedRowPool mSharedPool;
        final AtomicInteger mCreateCount = new AtomicInteger(0);
        final List<View> mCreatedViews = Collections.synchronizedList(new ArrayList<>());
        final List<Thread> mCreationThreads = Collections.synchronizedList(new ArrayList<>());

        CompiledArchiveListAdapter(
                final int count, final TypedViewFactory factory, final SharedRowPool sharedPool) {
            mCount = count;
            mFactory = factory;
            mSharedPool = sharedPool;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public SharedRowPool getSharedRowPool(final int viewType) {
            return mSharedPool;
        }

        @NonNull
        @Override
        public View createView(
                @NonNull final Context context, final ViewGroup parent, final int viewType) {
            mCreateCount.incrementAndGet();
            mCreationThreads.add(Thread.currentThread());
            final View created = mFactory.createView(context, parent, viewType);
            mCreatedViews.add(created);
            return created;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View row =
                    convertView != null ? convertView : createView(parent.getContext(), parent, 0);
            bindArchiveRow(row, "Print #" + position);
            return row;
        }
    }

    private static final class CompiledTileGridAdapter extends BaseAdapter
            implements TypedViewFactory, SharedRowPoolProvider {
        private final int mCount;
        private final TypedViewFactory mFactory;
        private final SharedRowPool mSharedPool;
        final AtomicInteger mCreateCount = new AtomicInteger(0);
        final List<View> mCreatedViews = Collections.synchronizedList(new ArrayList<>());

        CompiledTileGridAdapter(
                final int count, final TypedViewFactory factory, final SharedRowPool sharedPool) {
            mCount = count;
            mFactory = factory;
            mSharedPool = sharedPool;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public SharedRowPool getSharedRowPool(final int viewType) {
            return mSharedPool;
        }

        @NonNull
        @Override
        public View createView(
                @NonNull final Context context, final ViewGroup parent, final int viewType) {
            mCreateCount.incrementAndGet();
            final View created = mFactory.createView(context, parent, viewType);
            mCreatedViews.add(created);
            return created;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View tile =
                    convertView != null ? convertView : createView(parent.getContext(), parent, 0);
            bindTileRow(tile, "Tile #" + position, String.valueOf(position + 1));
            return tile;
        }
    }

    private static final class CompiledThemeListAdapter extends BaseAdapter
            implements TypedViewFactory, SharedRowPoolProvider {
        private final int mCount;
        private final TypedViewFactory mFactory;
        private final SharedRowPool mSharedPool;

        CompiledThemeListAdapter(
                final int count, final TypedViewFactory factory, final SharedRowPool sharedPool) {
            mCount = count;
            mFactory = factory;
            mSharedPool = sharedPool;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public SharedRowPool getSharedRowPool(final int viewType) {
            return mSharedPool;
        }

        @NonNull
        @Override
        public View createView(
                @NonNull final Context context, final ViewGroup parent, final int viewType) {
            return mFactory.createView(context, parent, viewType);
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            return convertView != null ? convertView : createView(parent.getContext(), parent, 0);
        }
    }

    private static final class ManualBackgroundExecutor implements Executor {
        private final ArrayDeque<Runnable> mQueue = new ArrayDeque<>();

        @Override
        public void execute(final Runnable command) {
            synchronized (mQueue) {
                mQueue.addLast(command);
            }
        }

        void drainAllOnBackgroundThread() {
            final ExecutorService worker = Executors.newSingleThreadExecutor();
            final AtomicReference<Throwable> failure = new AtomicReference<>();
            final CountDownLatch done = new CountDownLatch(1);
            try {
                worker.execute(new DrainWorkerRunnable(mQueue, failure, done));
                assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted draining warm tasks", interrupted);
            } finally {
                worker.shutdownNow();
            }
            if (failure.get() != null) {
                throw new AssertionError("Background warm task failed", failure.get());
            }
        }
    }

    private static final class DrainWorkerRunnable implements Runnable {
        private final ArrayDeque<Runnable> mQueue;
        private final AtomicReference<Throwable> mFailure;
        private final CountDownLatch mDone;

        DrainWorkerRunnable(
                final ArrayDeque<Runnable> queue,
                final AtomicReference<Throwable> failure,
                final CountDownLatch done) {
            mQueue = queue;
            mFailure = failure;
            mDone = done;
        }

        @Override
        public void run() {
            try {
                while (true) {
                    final Runnable task;
                    synchronized (mQueue) {
                        task = mQueue.pollFirst();
                    }
                    if (task == null) {
                        return;
                    }
                    task.run();
                }
            } catch (final Throwable error) {
                mFailure.compareAndSet(null, error);
            } finally {
                mDone.countDown();
            }
        }
    }
}
