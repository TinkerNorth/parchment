// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Modifier;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.Test;

public final class ConsumerCompilationTest {
    private static final String RESTRICT_TO_ENTRY = "androidx/annotation/RestrictTo.class";
    private static final String REQUIRES_API_ENTRY = "androidx/annotation/RequiresApi.class";
    private static final String LIBRARY_PACKAGE_PREFIX = "mobi.parchment.";
    private static final String ENGINE_SPI_PACKAGE_PREFIX = "mobi.parchment.engine.";
    private static final String CLASS_SUFFIX = ".class";
    private static final int MIN_PUBLIC_LIBRARY_TYPES = 100;
    private static final int BUFFER_SIZE = 4096;
    private static final String PARALLAX_PROJECTION =
            "mobi.parchment.widget.adapterview.ParallaxOptions.Projection";
    private static final String LINEAR_BRIDGE =
            "mobi.parchment.widget.adapterview.LinearExtentBridge";
    private static final String PATTERN_BRIDGE =
            "mobi.parchment.widget.adapterview.PatternTileBridge";
    private static final Set<String> RESTRICTED_BRIDGE_TYPES =
            Collections.unmodifiableSet(
                    new HashSet<>(
                            Arrays.asList(
                                    "mobi.parchment.widget.adapterview.FocusKeylineController",
                                    "mobi.parchment.widget.adapterview.MediaForecastBridge",
                                    "mobi.parchment.widget.adapterview.MediaForecastBridge.Source",
                                    LINEAR_BRIDGE,
                                    PARALLAX_PROJECTION,
                                    PATTERN_BRIDGE,
                                    "mobi.parchment.widget.adapterview.TileExposureBridge",
                                    "mobi.parchment.widget.adapterview.TileExposureBridge.Source",
                                    "mobi.parchment.widget.adapterview.VerticalHingeLayout",
                                    "mobi.parchment.widget.adapterview.ViewportObservers",
                                    "mobi.parchment.widget.adapterview.ViewportObservers.Source")));

    private static final String CONSUMER_SOURCE =
            "import android.content.Context;\n"
                + "import android.graphics.Canvas;\n"
                + "import android.util.AttributeSet;\n"
                + "import android.view.View;\n"
                + "import android.view.ViewGroup;\n"
                + "import android.widget.BaseAdapter;\n"
                + "import java.util.Collections;\n"
                + "import java.util.concurrent.Executor;\n"
                + "import mobi.parchment.widget.adapterview.AbstractAdapterView;\n"
                + "import mobi.parchment.widget.adapterview.AdapterViewInitializer;\n"
                + "import mobi.parchment.widget.adapterview.AsyncListAdapter;\n"
                + "import mobi.parchment.widget.adapterview.AsyncPoolWarmer;\n"
                + "import mobi.parchment.widget.adapterview.BlurEffects;\n"
                + "import mobi.parchment.widget.adapterview.CheckedItemsState;\n"
                + "import mobi.parchment.widget.adapterview.IncrementalAdapter;\n"
                + "import mobi.parchment.widget.adapterview.ItemContentAdapter;\n"
                + "import mobi.parchment.widget.adapterview.MaskedCarouselView;\n"
                + "import mobi.parchment.widget.adapterview.MediaForecastSubscription;\n"
                + "import mobi.parchment.widget.adapterview.MediaTarget;\n"
                + "import mobi.parchment.widget.adapterview.OnTileExposureListener;\n"
                + "import mobi.parchment.widget.adapterview.OnUpcomingMediaListener;\n"
                + "import mobi.parchment.widget.adapterview.OnViewportChangedListener;\n"
                + "import mobi.parchment.widget.adapterview.OnWorkingRangeListener;\n"
                + "import mobi.parchment.widget.adapterview.ParallaxOptions;\n"
                + "import mobi.parchment.widget.adapterview.ParallaxView;\n"
                + "import mobi.parchment.widget.adapterview.SectionAdapter;\n"
                + "import mobi.parchment.widget.adapterview.SectionScrubber;\n"
                + "import mobi.parchment.widget.adapterview.SharedRowPool;\n"
                + "import mobi.parchment.widget.adapterview.ShelfStateStore;\n"
                + "import mobi.parchment.widget.adapterview.StagedAdapter;\n"
                + "import mobi.parchment.widget.adapterview.TileExposure;\n"
                + "import mobi.parchment.widget.adapterview.TileExposureSubscription;\n"
                + "import mobi.parchment.widget.adapterview.TypedViewFactory;\n"
                + "import mobi.parchment.widget.adapterview.ViewportState;\n"
                + "import mobi.parchment.widget.adapterview.WorkloadHintSink;\n"
                + "import mobi.parchment.widget.adapterview.WorkingRangeSnapshot;\n"
                + "import mobi.parchment.widget.adapterview.WorkingRangeSpec;\n"
                + "import mobi.parchment.widget.adapterview.WorkingRangeSubscription;\n"
                + "import mobi.parchment.widget.adapterview.WorkingRangeTier;\n"
                + "import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;\n"
                + "import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup;\n"
                + "import mobi.parchment.widget.adapterview.gridview.GridView;\n"
                + "import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView;\n"
                + "import mobi.parchment.widget.adapterview.listview.ListView;\n"
                + "import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView;\n"
                + "\n"
                + "public final class ExternalConsumer {\n"
                + "    public static void exercise(\n"
                + "            final Context context, final BaseAdapter adapter) {\n"
                + "        final ListView<BaseAdapter> list = new ListView<>(context);\n"
                + "        list.setAdapter(adapter);\n"
                + "        list.setFocusable(0);\n"
                + "        list.setTouchPredictionEnabled(true);\n"
                + "        final boolean touchPredEnabled = list.isTouchPredictionEnabled();\n"
                + "        final float visualDragPred = list.getVisualDragPredictionOffsetPx();\n"
                + "        list.setTouchPredictionEnabled(false);\n"
                + "        list.setFlingLayerCachingEnabled(true);\n"
                + "        final boolean flingCacheEnabled = list.isFlingLayerCachingEnabled();\n"
                + "        final int cachedFlingLayers = list.getCachedFlingLayerCount();\n"
                + "        list.setFlingLayerCachingEnabled(false);\n"
                + "        final WorkloadHintSink hintSink = new HintWatch();\n"
                + "        list.setWorkloadHintSink(hintSink);\n"
                + "        final WorkloadHintSink activeHintSink = list.getWorkloadHintSink();\n"
                + "        final WorkloadHintSink.Reason[] hintReasons =\n"
                + "                WorkloadHintSink.Reason.values();\n"
                + "        list.setWorkloadHintSink(null);\n"
                + "        final boolean restoredFocus = list.restoreDefaultFocus();\n"
                + "        final boolean restoreRequired = list.isCheckedItemRestoreRequired();\n"
                + "        list.restoreCheckedItemIds(new long[0]);\n"
                + "        final GridView<BaseAdapter> grid = new GridView<>(context);\n"
                + "        grid.setSpanSizeLookup(new Lookup());\n"
                + "        final GridPatternView<BaseAdapter> pattern =\n"
                + "                new GridPatternView<>(context);\n"
                + "        final JustifiedGridView<BaseAdapter> justified =\n"
                + "                new JustifiedGridView<>(context);\n"
                + "        final MasonryGridView<BaseAdapter> masonry =\n"
                + "                new MasonryGridView<>(context);\n"
                + "        final MaskedCarouselView<BaseAdapter> carousel =\n"
                + "                new MaskedCarouselView<>(context);\n"
                + "        carousel.setCardCornerRadius(16f);\n"
                + "        final float cardRadius = carousel.getCardCornerRadius();\n"
                + "        carousel.setHardwareShaderMaskingEnabled(false);\n"
                + "        final boolean agslEnabled = carousel.isHardwareShaderMaskingEnabled();\n"
                + "        final boolean agslActive = carousel.isHardwareShaderMaskingActive();\n"
                + "        final boolean blurSupported = BlurEffects.isBlurSupported();\n"
                + "        final boolean blurApplied = BlurEffects.apply(carousel, 8f);\n"
                + "        BlurEffects.clear(carousel);\n"
                + "        final BlurEffects.DownsampledBlur downsampled =\n"
                + "                new"
                + " BlurEffects.DownsampledBlur(BlurEffects.DEFAULT_DOWNSAMPLE_SCALE);\n"
                + "        final float blurScale = downsampled.getScale();\n"
                + "        final boolean blurDrawn = downsampled.draw(new Canvas(), carousel,"
                + " 8f);\n"
                + "        if (!blurDrawn) {\n"
                + "            downsampled.discard();\n"
                + "        }\n"
                + "        downsampled.close();\n"
                + "        final ParallaxView parallax = new ParallaxView(context);\n"
                + "        parallax.setOptions(new ParallaxOptions.Builder().build());\n"
                + "        parallax.setHardwareBackgroundPlaneEnabled(false);\n"
                + "        final boolean hwcParallaxEnabled =\n"
                + "                parallax.isHardwareBackgroundPlaneEnabled();\n"
                + "        final boolean hwcParallaxActive =\n"
                + "                parallax.isHardwareBackgroundPlaneActive();\n"
                + "        final SectionScrubber scrubber = new SectionScrubber(context);\n"
                + "        final SharedRowPool pool = new SharedRowPool(8);\n"
                + "        final ShelfStateStore store = new ShelfStateStore();\n"
                + "        final ViewportState state = list.getViewportState();\n"
                + "        final int first = state.getFirstVisiblePosition();\n"
                + "        list.addOnViewportChangedListener(new ViewportWatch());\n"
                + "        final TileExposureSubscription exposure =\n"
                + "                list.observeTileExposure(0.5, 100, new ExposureWatch());\n"
                + "        exposure.close();\n"
                + "        final MediaForecastSubscription media =\n"
                + "                list.observeUpcomingMedia(new MediaWatch());\n"
                + "        media.close();\n"
                + "        final WorkingRangeSpec spec =\n"
                + "                new WorkingRangeSpec.Builder()\n"
                + "                        .preloadLeadingScreens(3.0f)\n"
                + "                        .displayLeadingScreens(1.5f)\n"
                + "                        .trailingScreens(0.5f)\n"
                + "                        .displayListWarmupEnabled(true)\n"
                + "                        .maxConcurrentPreparations(4)\n"
                + "                        .build();\n"
                + "        list.setWorkingRangeSpec(spec);\n"
                + "        final WorkingRangeSpec activeSpec = list.getWorkingRangeSpec();\n"
                + "        final WorkingRangeSubscription range =\n"
                + "                list.observeWorkingRange(new RangeWatch());\n"
                + "        final boolean closedBefore = range.isClosed();\n"
                + "        range.close();\n"
                + "        final WorkingRangeSnapshot emptySnapshot = WorkingRangeSnapshot.EMPTY;\n"
                + "        final TypedViewFactory factory = new StagedConsumerAdapter();\n"
                + "        final AsyncPoolWarmer warmer = new AsyncPoolWarmer(context);\n"
                + "        warmer.warm(pool, factory, 0, 2);\n"
                + "        warmer.warm(list, factory, 0, 1);\n"
                + "        warmer.cancel();\n"
                + "        warmer.close();\n"
                + "        final CustomView custom = new CustomView(context);\n"
                + "        final Rows rows = new Rows(Runnable::run);\n"
                + "        list.setAdapter(rows);\n"
                + "        rows.submitList(Collections.singletonList(42L), outcome -> {\n"
                + "            if (outcome == AsyncListAdapter.SubmitOutcome.COMMITTED) {\n"
                + "                list.setSelection(rows.positionForStableId(42L));\n"
                + "            }\n"
                + "        });\n"
                + "        final Class<?> incremental = IncrementalAdapter.class;\n"
                + "        final Class<?> section = SectionAdapter.class;\n"
                + "        final Class<?> content = ItemContentAdapter.class;\n"
                + "        final Class<?> checkedState = CheckedItemsState.class;\n"
                + "        final Class<?> staged = StagedAdapter.class;\n"
                + "        if (first < 0\n"
                + "                && !touchPredEnabled\n"
                + "                && visualDragPred == 0f\n"
                + "                && !flingCacheEnabled\n"
                + "                && cachedFlingLayers == 0\n"
                + "                && activeHintSink == null\n"
                + "                && hintReasons.length == 0\n"
                + "                && !restoredFocus\n"
                + "                && !restoreRequired\n"
                + "                && !closedBefore\n"
                + "                && activeSpec == null\n"
                + "                && emptySnapshot.isEmpty()\n"
                + "                && pattern == null\n"
                + "                && justified == null\n"
                + "                && masonry == null\n"
                + "                && carousel == null\n"
                + "                && cardRadius < 0f\n"
                + "                && !agslEnabled\n"
                + "                && !agslActive\n"
                + "                && !blurSupported\n"
                + "                && !blurApplied\n"
                + "                && blurScale <= 0f\n"
                + "                && !blurDrawn\n"
                + "                && parallax == null\n"
                + "                && !hwcParallaxEnabled\n"
                + "                && !hwcParallaxActive\n"
                + "                && scrubber == null\n"
                + "                && pool == null\n"
                + "                && store == null\n"
                + "                && custom == null\n"
                + "                && incremental == null\n"
                + "                && section == null\n"
                + "                && content == null\n"
                + "                && checkedState == null\n"
                + "                && staged == null) {\n"
                + "            throw new IllegalStateException();\n"
                + "        }\n"
                + "    }\n"
                + "\n"
                + "    private static final class Rows extends AsyncListAdapter<Long> {\n"
                + "        Rows(final Executor worker) { super(worker); }\n"
                + "        @Override protected long getStableId(final Long row) { return row; }\n"
                + "        @Override protected boolean areContentsTheSame(\n"
                + "                final Long before, final Long after) {\n"
                + "            return before.equals(after);\n"
                + "        }\n"
                + "        @Override public View getView(\n"
                + "                final int position, final View recycled, final ViewGroup parent)"
                + " {\n"
                + "            final View row = recycled == null ? new View(parent.getContext()) :"
                + " recycled;\n"
                + "            row.setTag(getItem(position));\n"
                + "            return row;\n"
                + "        }\n"
                + "    }\n"
                + "\n"
                + "    private static final class CustomView\n"
                + "            extends AbstractAdapterView<BaseAdapter, Object> {\n"
                + "        CustomView(final Context context) {\n"
                + "            super(context);\n"
                + "        }\n"
                + "\n"
                + "        @Override\n"
                + "        protected AdapterViewInitializer<Object> getAdapterViewInitializer(\n"
                + "                final Context context, final AttributeSet attributeSet) {\n"
                + "            return null;\n"
                + "        }\n"
                + "    }\n"
                + "\n"
                + "    private static final class Lookup implements GridSpanSizeLookup {\n"
                + "        @Override\n"
                + "        public int getSpanSize(final int position, final int spanCount) {\n"
                + "            return 1;\n"
                + "        }\n"
                + "    }\n"
                + "\n"
                + "    private static final class ViewportWatch implements"
                + " OnViewportChangedListener {\n"
                + "        @Override\n"
                + "        public void onViewportChanged(\n"
                + "                final View host, final ViewportState state) {}\n"
                + "    }\n"
                + "\n"
                + "    private static final class ExposureWatch implements OnTileExposureListener"
                + " {\n"
                + "        @Override\n"
                + "        public void onTileEntered(final TileExposure tile) {}\n"
                + "\n"
                + "        @Override\n"
                + "        public void onTileExited(final TileExposure tile) {}\n"
                + "    }\n"
                + "\n"
                + "    private static final class MediaWatch implements OnUpcomingMediaListener {\n"
                + "        @Override\n"
                + "        public void onMediaRequested(final MediaTarget target) {}\n"
                + "\n"
                + "        @Override\n"
                + "        public void onMediaCancelled(final MediaTarget target) {}\n"
                + "    }\n"
                + "\n"
                + "    private static final class HintWatch implements WorkloadHintSink {\n"
                + "        @Override\n"
                + "        public void notifyWorkloadIncrease(\n"
                + "                final boolean cpu,\n"
                + "                final boolean gpu,\n"
                + "                final WorkloadHintSink.Reason reason) {}\n"
                + "    }\n"
                + "\n"
                + "    private static final class RangeWatch implements OnWorkingRangeListener {\n"
                + "        @Override\n"
                + "        public void onWorkingRangeChanged(\n"
                + "                final View view, final WorkingRangeSnapshot snapshot) {}\n"
                + "\n"
                + "        @Override\n"
                + "        public void onItemEnteredRange(\n"
                + "                final int position, final WorkingRangeTier tier) {}\n"
                + "\n"
                + "        @Override\n"
                + "        public void onItemExitedRange(\n"
                + "                final int position, final WorkingRangeTier tier) {}\n"
                + "    }\n"
                + "\n"
                + "    private static final class StagedConsumerAdapter extends BaseAdapter\n"
                + "            implements StagedAdapter {\n"
                + "        @Override\n"
                + "        public int getCount() {\n"
                + "            return 0;\n"
                + "        }\n"
                + "\n"
                + "        @Override\n"
                + "        public Object getItem(final int position) {\n"
                + "            return null;\n"
                + "        }\n"
                + "\n"
                + "        @Override\n"
                + "        public long getItemId(final int position) {\n"
                + "            return position;\n"
                + "        }\n"
                + "\n"
                + "        @Override\n"
                + "        public View getView(\n"
                + "                final int position, final View convertView, final ViewGroup"
                + " parent) {\n"
                + "            final View view = convertView != null\n"
                + "                    ? convertView\n"
                + "                    : createView(parent.getContext(), parent, 0);\n"
                + "            bindView(position, view, parent);\n"
                + "            return view;\n"
                + "        }\n"
                + "\n"
                + "        @Override\n"
                + "        public View createView(\n"
                + "                final Context context, final ViewGroup parent, final int"
                + " viewType) {\n"
                + "            return new View(context);\n"
                + "        }\n"
                + "\n"
                + "        @Override\n"
                + "        public void bindView(\n"
                + "                final int position, final View view, final ViewGroup parent)"
                + " {}\n"
                + "    }\n"
                + "}\n";

    private static final String ANDROIDX_PROBE_SOURCE =
            "import androidx.annotation.RequiresApi;\n"
                    + "import androidx.annotation.RestrictTo;\n"
                    + "@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)\n"
                    + "public final class AndroidXProbe {\n"
                    + "    @RequiresApi(26)\n"
                    + "    public static void check() {}\n"
                    + "}\n";

    private static final String ANDROIDX_REQUIRES_API_PROBE_SOURCE =
            "import androidx.annotation.RequiresApi;\n"
                    + "public final class AndroidXRequiresApiProbe {\n"
                    + "    @RequiresApi(26)\n"
                    + "    public static void check() {}\n"
                    + "}\n";

    private static final String RESTRICTED_BRIDGE_SOURCE =
            "import mobi.parchment.widget.adapterview.ViewportObservers;\n"
                    + "public final class RestrictedBridgeProbe {\n"
                    + "    public static final Class<?> TYPE = ViewportObservers.class;\n"
                    + "}\n";

    @Test
    public void pureViewsConsumerCompilesWithZeroWarningsWithoutAndroidXAnnotations()
            throws IOException, InterruptedException {
        final File javac = locateJavac();
        assertThat(javac).exists();
        final String classpath = classpathWithoutAndroidXAnnotations();
        assertThat(classpath).isNotEmpty();

        final Path workDir = Files.createTempDirectory("parchment-consumer-compile");
        try {
            final Path outDir = Files.createDirectory(workDir.resolve("out"));
            final CompileResult probe =
                    compile(
                            javac,
                            classpath,
                            workDir,
                            outDir,
                            "AndroidXProbe.java",
                            ANDROIDX_PROBE_SOURCE);
            assertThat(probe.mExitCode).isNotZero();

            final CompileResult requiresApiProbe =
                    compile(
                            javac,
                            classpath,
                            workDir,
                            outDir,
                            "AndroidXRequiresApiProbe.java",
                            ANDROIDX_REQUIRES_API_PROBE_SOURCE);
            assertThat(requiresApiProbe.mExitCode).isNotZero();

            final CompileResult restricted =
                    compile(
                            javac,
                            classpath,
                            workDir,
                            outDir,
                            "RestrictedBridgeProbe.java",
                            RESTRICTED_BRIDGE_SOURCE);
            assertThat(restricted.mExitCode).isNotZero();
            assertThat(restricted.mOutput).contains("Scope.LIBRARY_GROUP");

            // Only the nested engine adapter is restricted. Loading the shared options and
            // constructing them from a plain Java client must remain warning-free.
            final CompileResult projection =
                    compile(
                            javac,
                            classpath,
                            workDir,
                            outDir,
                            "AllPublicTypesConsumer.java",
                            buildExhaustiveConsumerSource(
                                    Collections.singletonList(PARALLAX_PROJECTION)));
            assertThat(projection.mExitCode).isNotZero();
            assertThat(projection.mOutput).contains("Scope.LIBRARY_GROUP");

            for (final String bridge : Arrays.asList(PATTERN_BRIDGE, LINEAR_BRIDGE)) {
                final CompileResult restrictedBridge =
                        compile(
                                javac,
                                classpath,
                                workDir,
                                outDir,
                                "AllPublicTypesConsumer.java",
                                buildExhaustiveConsumerSource(Collections.singletonList(bridge)));
                assertThat(restrictedBridge.mExitCode).isNotZero();
                assertThat(restrictedBridge.mOutput)
                        .contains("Scope.LIBRARY")
                        .doesNotContain("Scope.LIBRARY_GROUP");
            }

            final CompileResult consumer =
                    compile(
                            javac,
                            classpath,
                            workDir,
                            outDir,
                            "ExternalConsumer.java",
                            CONSUMER_SOURCE);
            assertThat(consumer.mOutput).isEmpty();
            assertThat(consumer.mExitCode).isZero();

            final List<String> allPublicTypes = discoverAllPublicLibraryTypes();
            assertThat(allPublicTypes).containsAll(RESTRICTED_BRIDGE_TYPES);
            final List<String> publicLibraryTypes = new ArrayList<>();
            final List<String> engineSpiTypes = new ArrayList<>();
            for (final String type : allPublicTypes) {
                if (type.startsWith(ENGINE_SPI_PACKAGE_PREFIX)) {
                    engineSpiTypes.add(type);
                } else if (!RESTRICTED_BRIDGE_TYPES.contains(type)) {
                    publicLibraryTypes.add(type);
                }
            }
            assertThat(engineSpiTypes).isNotEmpty();
            final CompileResult engineRestricted =
                    compile(
                            javac,
                            classpath,
                            workDir,
                            outDir,
                            "EngineSpiProbe.java",
                            buildExhaustiveConsumerSource(engineSpiTypes));
            assertThat(engineRestricted.mExitCode).isNotZero();
            assertThat(engineRestricted.mOutput).contains("Scope.LIBRARY_GROUP");
            assertThat(publicLibraryTypes.size()).isGreaterThanOrEqualTo(MIN_PUBLIC_LIBRARY_TYPES);
            assertThat(publicLibraryTypes)
                    .contains(
                            CheckedItemsState.class.getCanonicalName(),
                            ParallaxOptions.class.getCanonicalName(),
                            ParallaxOptions.Builder.class.getCanonicalName(),
                            ParallaxSceneMap.class.getCanonicalName());
            final CompileResult exhaustive =
                    compile(
                            javac,
                            classpath,
                            workDir,
                            outDir,
                            "AllPublicTypesConsumer.java",
                            buildExhaustiveConsumerSource(publicLibraryTypes));
            assertThat(exhaustive.mOutput).isEmpty();
            assertThat(exhaustive.mExitCode).isZero();
        } finally {
            deleteRecursively(workDir.toFile());
        }
    }

    private static List<String> discoverAllPublicLibraryTypes() throws IOException {
        final File classesLocation = libraryClassesLocation();
        final List<String> names = new ArrayList<>();
        if (classesLocation.isDirectory()) {
            collectPublicTypesFromDirectory(classesLocation, classesLocation, names);
        } else {
            collectPublicTypesFromJar(classesLocation, names);
        }
        Collections.sort(names);
        return names;
    }

    private static File libraryClassesLocation() {
        final URL location =
                AbstractAdapterView.class.getProtectionDomain().getCodeSource().getLocation();
        assertThat(location).isNotNull();
        try {
            final File locationFile = new File(location.toURI());
            assertThat(locationFile).exists();
            return locationFile;
        } catch (final URISyntaxException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void collectPublicTypesFromDirectory(
            final File root, final File current, final List<String> results) {
        final File[] children = current.listFiles();
        if (children == null) return;
        for (final File child : children) {
            if (child.isDirectory()) {
                collectPublicTypesFromDirectory(root, child, results);
                continue;
            }
            final String fileName = child.getName();
            if (!fileName.endsWith(CLASS_SUFFIX)) continue;
            final String relative = root.toPath().relativize(child.toPath()).toString();
            addPublicConsumerType(relative.replace(File.separatorChar, '/'), results);
        }
    }

    private static void collectPublicTypesFromJar(final File jarFile, final List<String> results)
            throws IOException {
        try (final ZipFile zip = new ZipFile(jarFile)) {
            final Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                final ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) continue;
                final String name = entry.getName();
                if (!name.endsWith(CLASS_SUFFIX)) continue;
                addPublicConsumerType(name, results);
            }
        }
    }

    private static void addPublicConsumerType(
            final String classEntryPath, final List<String> results) {
        final String binaryName =
                classEntryPath
                        .substring(0, classEntryPath.length() - CLASS_SUFFIX.length())
                        .replace('/', '.');
        if (!binaryName.startsWith(LIBRARY_PACKAGE_PREFIX)) return;
        final Class<?> loaded = loadType(binaryName);
        if (!isPublicConsumerType(loaded)) return;
        final String canonical = loaded.getCanonicalName();
        if (canonical != null) results.add(canonical);
    }

    private static Class<?> loadType(final String binaryName) {
        try {
            return Class.forName(binaryName, false, ConsumerCompilationTest.class.getClassLoader());
        } catch (final ClassNotFoundException error) {
            throw new IllegalStateException(error);
        }
    }

    private static boolean isPublicConsumerType(final Class<?> type) {
        if (type.isSynthetic() || type.isAnonymousClass() || type.isLocalClass()) return false;
        Class<?> current = type;
        while (current != null) {
            if (!Modifier.isPublic(current.getModifiers())) return false;
            current = current.getEnclosingClass();
        }
        return true;
    }

    private static String buildExhaustiveConsumerSource(final List<String> types) {
        final StringBuilder source = new StringBuilder();
        source.append("public final class AllPublicTypesConsumer {\n");
        source.append("    public static Class<?>[] types() {\n");
        source.append("        return new Class<?>[] {\n");
        for (final String type : types) {
            source.append("            ").append(type).append(".class,\n");
        }
        source.append("        };\n");
        source.append("    }\n");
        source.append("}\n");
        return source.toString();
    }

    private static File locateJavac() {
        final File javaHome = new File(System.getProperty("java.home"));
        final File unix = new File(javaHome, "bin/javac");
        if (unix.exists()) return unix;
        return new File(javaHome, "bin/javac.exe");
    }

    private static CompileResult compile(
            final File javac,
            final String classpath,
            final Path workDir,
            final Path outDir,
            final String fileName,
            final String source)
            throws IOException, InterruptedException {
        final Path sourceFile = workDir.resolve(fileName);
        Files.write(sourceFile, source.getBytes(StandardCharsets.UTF_8));
        final Path argFile = workDir.resolve(fileName + ".args");
        final String args =
                "-Xlint:all,-options,-this-escape\n"
                        + "-Werror\n"
                        + "-cp\n"
                        + quoteArg(classpath)
                        + "\n"
                        + "-d\n"
                        + quoteArg(outDir.toString())
                        + "\n"
                        + quoteArg(sourceFile.toString())
                        + "\n";
        Files.write(argFile, args.getBytes(StandardCharsets.UTF_8));

        final ProcessBuilder builder =
                new ProcessBuilder(javac.getAbsolutePath(), "@" + argFile.toAbsolutePath());
        builder.redirectErrorStream(true);
        final Process process = builder.start();
        final String output = readAll(process.getInputStream());
        final int exitCode = process.waitFor();
        return new CompileResult(exitCode, output);
    }

    private static String quoteArg(final String value) {
        final String escaped = value.replace("\\", "\\\\").replace("\"", "\\\"");
        return "\"" + escaped + "\"";
    }

    private static String readAll(final InputStream stream) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final byte[] buffer = new byte[BUFFER_SIZE];
        int count = stream.read(buffer);
        while (count >= 0) {
            out.write(buffer, 0, count);
            count = stream.read(buffer);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8).trim();
    }

    private static String classpathWithoutAndroidXAnnotations() throws IOException {
        final String raw = System.getProperty("java.class.path", "");
        final String[] entries = raw.split(Pattern.quote(File.pathSeparator));
        final StringBuilder filtered = new StringBuilder();
        for (final String entry : entries) {
            if (entry.isEmpty()) continue;
            final File file = new File(entry);
            if (!file.exists()) continue;
            if (containsAndroidXAnnotations(file)) continue;
            if (filtered.length() > 0) filtered.append(File.pathSeparatorChar);
            filtered.append(entry);
        }
        return filtered.toString();
    }

    private static boolean containsAndroidXAnnotations(final File entry) throws IOException {
        if (entry.isDirectory()) {
            final boolean hasRestrictTo = new File(entry, RESTRICT_TO_ENTRY).exists();
            final boolean hasRequiresApi = new File(entry, REQUIRES_API_ENTRY).exists();
            return hasRestrictTo || hasRequiresApi;
        }
        final String name = entry.getName().toLowerCase(Locale.ROOT);
        if (!name.endsWith(".jar")) return false;
        try (final ZipFile zip = new ZipFile(entry)) {
            final boolean hasRestrictTo = zip.getEntry(RESTRICT_TO_ENTRY) != null;
            final boolean hasRequiresApi = zip.getEntry(REQUIRES_API_ENTRY) != null;
            return hasRestrictTo || hasRequiresApi;
        }
    }

    private static void deleteRecursively(final File root) {
        if (!root.exists()) return;
        final File[] children = root.listFiles();
        if (children != null) {
            for (final File child : children) deleteRecursively(child);
        }
        root.delete();
    }

    private static final class CompileResult {
        private final int mExitCode;
        private final String mOutput;

        CompileResult(final int exitCode, final String output) {
            mExitCode = exitCode;
            mOutput = output;
        }
    }
}
