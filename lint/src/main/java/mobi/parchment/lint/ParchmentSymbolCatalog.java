// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Single source of truth for Parchment FQCN sets, derived simple-name tables, and Compose/UAST
 * symbol sets used across all Parchment Android Lint detectors.
 *
 * <p>Every FQCN table here is verified against actual production sources by {@code
 * ParchmentLintCatalogSyncTest}. Simple-name lookup sets are derived programmatically from FQCN
 * sets so there is zero hand-duplicated FQN vs simple-name state.
 */
final class ParchmentSymbolCatalog {

    private static final String PKG_COMPOSE = "mobi.parchment.compose.";
    private static final String PKG_LAZY = "mobi.parchment.compose.lazy.";
    private static final String PKG_ADAPTERVIEW = "mobi.parchment.widget.adapterview.";
    private static final String PKG_PATTERN = "mobi.parchment.widget.adapterview.gridpatternview.";

    static final String COMPOSABLE_ANNOTATION = "androidx.compose.runtime.Composable";
    static final String COMPOSER_FQCN = "androidx.compose.runtime.Composer";
    static final String TV_MATERIAL3_PACKAGE_PREFIX = "androidx.tv.material3.";
    static final String TV_MATERIAL3_PACKAGE = "androidx.tv.material3";
    static final String TV_MATERIAL3_CAROUSEL_IMPORT = "androidx.tv.material3.Carousel";

    static final String SHELF_STATE_STORE_FQCN = PKG_ADAPTERVIEW + "ShelfStateStore";
    static final String PARCHMENT_PATTERN_FQCN = PKG_LAZY + "ParchmentPattern";
    static final String PARCHMENT_PARALLAX_STAGE_FQCN = PKG_LAZY + "ParchmentParallaxStage";
    static final String PARALLAX_LAYERS_FQCN = PKG_COMPOSE + "ParallaxLayers";
    static final String ADPF_SINK_FQCN = "mobi.parchment.adpf.AdpfWorkloadHintSink";

    static final Set<String> COMPOSE_BRIDGE_HOST_FQCNS =
            prefixed(
                    PKG_COMPOSE,
                    "ParchmentShelf,ParchmentList,ParchmentGrid,ParchmentPatternGrid,"
                            + "ParchmentMasonryGrid,ParchmentJustifiedGrid,"
                            + "ParchmentCarousel,ParchmentParallax");

    static final Set<String> COMPOSE_BRIDGE_HOSTS = simpleNamesOf(COMPOSE_BRIDGE_HOST_FQCNS);

    static final Set<String> NATIVE_LAZY_HOST_FQCNS =
            prefixed(
                    PKG_LAZY,
                    "LazyParchmentPattern,LazyHorizontalParchmentPattern,LazyParchmentList,"
                            + "LazyParchmentShelf,LazyParchmentGrid,LazyParchmentMasonryGrid,"
                            + "LazyParchmentJustifiedGrid,LazyParchmentCarousel,"
                            + "LazyParchmentPager,LazyParchmentCardDeck");

    static final Set<String> NATIVE_LAZY_HOSTS = simpleNamesOf(NATIVE_LAZY_HOST_FQCNS);

    static final Set<String> PARCHMENT_COMPOSABLE_CONTAINER_FQCNS =
            prefixed(PKG_LAZY, "ParchmentMorphContainer,ParchmentDepthBackdrop,ParchmentDragHost");

    static final Set<String> ALL_COMPOSE_HOSTS =
            union(
                    COMPOSE_BRIDGE_HOSTS,
                    NATIVE_LAZY_HOSTS,
                    Collections.singleton(simpleNameOf(PARCHMENT_PARALLAX_STAGE_FQCN)));

    static final Set<String> COMPOSE_BRIDGE_CONTROLLER_FQCNS =
            prefixed(
                    PKG_COMPOSE,
                    "ParchmentHostController,ParchmentListController,ParchmentShelfController,"
                            + "ParchmentGridController,ParchmentPatternGridController,"
                            + "ParchmentMasonryGridController,ParchmentJustifiedGridController,"
                            + "ParchmentCarouselController,ParchmentParallaxController");

    static final Set<String> SINGLE_OWNER_CONTROLLER_FQCNS =
            union(
                    COMPOSE_BRIDGE_CONTROLLER_FQCNS,
                    prefixed(PKG_LAZY, "ParchmentState,ParchmentCardDeckState"));

    static final Set<String> SINGLE_OWNER_CONTROLLER_TYPES =
            withSimpleNames(SINGLE_OWNER_CONTROLLER_FQCNS);

    static final Set<String> PARCHMENT_SCOPE_FQCNS =
            prefixed(PKG_LAZY, "ParchmentPatternScope,ParchmentListScope,ParchmentCardDeckScope");

    static final Set<String> PARCHMENT_SCOPE_TYPES = withSimpleNames(PARCHMENT_SCOPE_FQCNS);

    // Note: Wave C1 may rename StickyHeaderState -> ParchmentStickyHeaderState and/or remove
    // ParchmentSlotDecorationState; updating this single list keeps both the detector and
    // ParchmentLintCatalogSyncTest synchronized automatically.
    static final Set<String> COMPOSE_NATIVE_STATE_FQCNS =
            prefixed(
                    PKG_LAZY,
                    "ParchmentState,ParchmentSelectionState,ParchmentPattern,"
                            + "ParchmentCardDeckState,ParchmentAccordionState,"
                            + "ParchmentBackReturnState,ParchmentChromeScrollState,"
                            + "ParchmentCrossCollectionDragState,ParchmentItemGestureState,"
                            + "ParchmentPinchZoomState,ParchmentPlaybackFocusState,"
                            + "ParchmentViewabilityTracker,ParchmentAutoPlayController,"
                            + "ParchmentHapticDetentController,StickyHeaderState,"
                            + "ParchmentSlotDecorationState");

    static final Set<String> TRACKED_STATE_FQCNS =
            union(
                    COMPOSE_NATIVE_STATE_FQCNS,
                    COMPOSE_BRIDGE_CONTROLLER_FQCNS,
                    Collections.singleton(SHELF_STATE_STORE_FQCN));

    static final Set<String> TRACKED_STATE_TYPES = withSimpleNames(TRACKED_STATE_FQCNS);

    static final Set<String> PARCHMENT_COLLECTION_FQCNS =
            prefixed(
                    PKG_ADAPTERVIEW,
                    "AbstractAdapterView,ParallaxStage,ParallaxView,RecyclerParallaxView,"
                            + "listview.ListView,gridview.GridView,"
                            + "gridpatternview.GridPatternView,masonrygridview.MasonryGridView,"
                            + "justifiedgridview.JustifiedGridView,MaskedCarouselView");

    static final Set<String> SHELF_STORE_TYPES =
            withSimpleNames(Collections.singleton(SHELF_STATE_STORE_FQCN));

    static final Set<String> PATTERN_TYPES =
            withSimpleNames(Collections.singleton(PARCHMENT_PATTERN_FQCN));

    static final Set<String> PATTERN_DEFINITION_FQCNS =
            Collections.singleton(PKG_PATTERN + "GridPatternGroupDefinition");

    static final Set<String> PATTERN_DEFINITION_TYPES = withSimpleNames(PATTERN_DEFINITION_FQCNS);

    static final Set<String> PATTERN_REGISTRATION_CONSTRUCTOR_FQCNS =
            splitSet(PKG_PATTERN + "PatternLayoutManager," + PARCHMENT_PATTERN_FQCN);

    static final Set<String> PATTERN_REGISTRATION_CONSTRUCTOR_TYPES =
            withSimpleNames(PATTERN_REGISTRATION_CONSTRUCTOR_FQCNS);

    static final Set<String> ADAPTER_TRACKED_TYPES =
            withSimpleNames(
                    splitSet(
                            "android.widget.Adapter,android.widget.BaseAdapter,"
                                    + "android.widget.ListAdapter,"
                                    + PARALLAX_LAYERS_FQCN));

    static final Set<String> ADPF_SINK_TYPES =
            withSimpleNames(Collections.singleton(ADPF_SINK_FQCN));

    static final Set<String> ALL_PARCHMENT_FQCNS =
            union(
                    COMPOSE_BRIDGE_HOST_FQCNS,
                    NATIVE_LAZY_HOST_FQCNS,
                    Collections.singleton(PARCHMENT_PARALLAX_STAGE_FQCN),
                    PARCHMENT_COMPOSABLE_CONTAINER_FQCNS,
                    SINGLE_OWNER_CONTROLLER_FQCNS,
                    PARCHMENT_SCOPE_FQCNS,
                    TRACKED_STATE_FQCNS,
                    PARCHMENT_COLLECTION_FQCNS,
                    PATTERN_DEFINITION_FQCNS,
                    PATTERN_REGISTRATION_CONSTRUCTOR_FQCNS,
                    Collections.singleton(PARALLAX_LAYERS_FQCN),
                    Collections.singleton(ADPF_SINK_FQCN));

    static final Set<String> ID_PARAMETER_NAMES =
            splitSet("shelfId,listId,gridId,carouselId,pairId,id");

    static final Set<String> SHELF_BIND_KEY_PARAMETER_NAMES =
            union(Collections.singleton("key"), ID_PARAMETER_NAMES);

    static final Set<String> ADAPTER_BIND_METHODS =
            splitSet("getView,onBindViewHolder,onBindRowViewHolder");

    static final Set<String> PATTERN_REGISTRATION_METHODS =
            splitSet("addGridPatternGroupDefinition,mosaic,PatternLayoutManager,ParchmentPattern");

    static final Set<String> PATTERN_FACTORY_METHODS = splitSet("vertical,horizontal,groups");

    static final Set<String> REPEATING_LAMBDA_METHODS =
            splitSet(
                    "items,itemsIndexed,forEach,forEachIndexed,repeat,"
                            + "HorizontalPager,VerticalPager,LazyParchmentPager");

    static final Set<String> REMEMBER_FUNCTIONS =
            splitSet("remember,rememberSaveable,rememberUpdatedState");

    static final Set<String> REMEMBER_WRAPPER_LAMBDAS = splitSet("remember,rememberSaveable,lazy");

    static final Set<String> NON_COMPOSABLE_EFFECT_OR_REMEMBER_FUNCTIONS =
            splitSet(
                    "remember,rememberSaveable,rememberUpdatedState,derivedStateOf,"
                            + "LaunchedEffect,DisposableEffect,SideEffect,produceState,onDispose");

    static final Set<String> RECEIVER_SCOPE_FUNCTIONS = splitSet("apply,run");
    static final Set<String> PARAMETER_SCOPE_FUNCTIONS = splitSet("let,also");
    static final Set<String> RECEIVER_PRESERVING_SCOPE_FUNCTIONS = splitSet("also,apply");

    static final Set<String> TRANSPARENT_INLINE_FUNCTIONS =
            splitSet("forEach,forEachIndexed,repeat,with,let,run,apply,also");

    static final Set<String> KNOWN_COMPOSABLE_CONTAINERS =
            union(
                    ALL_COMPOSE_HOSTS,
                    simpleNamesOf(PARCHMENT_COMPOSABLE_CONTAINER_FQCNS),
                    splitSet(
                            "setContent,Column,Row,Box,Surface,Card,Scaffold,ConstraintLayout,"
                                    + "CompositionLocalProvider,BoxWithConstraints,LazyColumn,"
                                    + "LazyRow,LazyVerticalGrid,LazyHorizontalGrid,TvLazyColumn,"
                                    + "TvLazyRow,TvLazyVerticalGrid,TvLazyHorizontalGrid,"
                                    + "NavigationDrawer,ModalNavigationDrawer,ImmersiveList,"
                                    + "HorizontalPager,VerticalPager"));

    static final Set<String> NESTED_LAZY_BOUNDARIES =
            union(
                    NATIVE_LAZY_HOSTS,
                    splitSet(
                            "items,itemsIndexed,item,snapshot,LazyColumn,LazyRow,"
                                    + "LazyVerticalGrid,LazyHorizontalGrid,TvLazyColumn,"
                                    + "TvLazyRow,TvLazyVerticalGrid,TvLazyHorizontalGrid,"
                                    + "NavigationDrawer,ModalNavigationDrawer,ImmersiveList"));

    static final Set<String> TEARDOWN_CALLBACK_CALLS =
            splitSet("onDispose,doOnDetach,invokeOnCompletion,awaitClose");

    static final Set<String> TEARDOWN_CALLBACK_REGISTRATIONS =
            splitSet("DisposableEffect,addOnAttachStateChangeListener,addObserver");

    static final Set<String> TEARDOWN_LIFECYCLE_METHODS =
            splitSet(
                    "onDestroy,onDestroyView,onStop,onPause,onDetachedFromWindow,"
                            + "onViewDetachedFromWindow,onDispose,onCleared,onUnbindViewHolder,"
                            + "onViewRecycled,onRelease,onClose,close,dispose,release,teardown,"
                            + "cleanup,onStateChanged");

    private ParchmentSymbolCatalog() {}

    static String simpleNameOf(final String fqcn) {
        final int dot = fqcn.lastIndexOf('.');
        return dot >= 0 ? fqcn.substring(dot + 1) : fqcn;
    }

    static Set<String> simpleNamesOf(final Set<String> fqcns) {
        final Set<String> result = new HashSet<String>(fqcns.size() * 2);
        for (final String fqcn : fqcns) {
            result.add(simpleNameOf(fqcn));
        }
        return Collections.unmodifiableSet(result);
    }

    static Set<String> withSimpleNames(final Set<String> fqcns) {
        final Set<String> result = new HashSet<String>(fqcns.size() * 4);
        for (final String fqcn : fqcns) {
            result.add(fqcn);
            result.add(simpleNameOf(fqcn));
        }
        return Collections.unmodifiableSet(result);
    }

    private static Set<String> prefixed(final String prefix, final String csv) {
        final String[] parts = csv.split(",");
        final Set<String> result = new HashSet<String>(parts.length * 2);
        for (int i = 0; i < parts.length; i++) {
            result.add(prefix + parts[i]);
        }
        return Collections.unmodifiableSet(result);
    }

    private static Set<String> splitSet(final String csv) {
        final String[] parts = csv.split(",");
        final Set<String> result = new HashSet<String>(parts.length * 2);
        Collections.addAll(result, parts);
        return Collections.unmodifiableSet(result);
    }

    @SafeVarargs
    private static Set<String> union(final Set<String>... sets) {
        final Set<String> result = new HashSet<String>();
        for (final Set<String> set : sets) {
            result.addAll(set);
        }
        return Collections.unmodifiableSet(result);
    }
}
