// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static com.android.tools.lint.checks.infrastructure.TestFiles.bytes;
import static com.android.tools.lint.checks.infrastructure.TestFiles.java;
import static com.android.tools.lint.checks.infrastructure.TestFiles.kotlin;
import static com.android.tools.lint.checks.infrastructure.TestFiles.manifest;

import com.android.tools.lint.checks.infrastructure.TestFile;
import com.android.tools.lint.checks.infrastructure.TestLintTask;
import java.util.Base64;

/**
 * Shared UAST/Kotlin/Java/Manifest stubs and Kotlin 1.9 + 2.0 execution helper for all Parchment
 * Lint detector test suites.
 */
final class LintTestStubs {

    private static final String[] KOTLIN_LANGUAGE_LEVELS = {"1.9", "2.0"};

    interface LintCase {
        void verify(TestLintTask lint);
    }

    private LintTestStubs() {}

    static void runAcrossKotlinModes(final LintCase lintCase) {
        for (int i = 0; i < KOTLIN_LANGUAGE_LEVELS.length; i++) {
            final String level = KOTLIN_LANGUAGE_LEVELS[i];
            try {
                lintCase.verify(TestLintTask.lint().kotlinLanguageLevel(level));
            } catch (final AssertionError error) {
                throw new AssertionError(
                        "Kotlin language level " + level + ": " + error.getMessage(), error);
            }
        }
    }

    static final TestFile COMPOSE_STUBS =
            kotlin(
                    "package androidx.compose.runtime\n"
                        + "annotation class Composable\n"
                        + "@Composable fun <T> remember(block: () -> T): T = block()\n"
                        + "@Composable fun <T> rememberSaveable(block: () -> T): T = block()\n"
                        + "@Composable fun LaunchedEffect(key: Any?, block: () -> Unit) {}\n"
                        + "@Composable fun DisposableEffect(key: Any?, effect: DisposableScope.()"
                        + " -> Unit) {}\n"
                        + "@Composable fun CompositionLocalProvider(value: Any?, content:"
                        + " @Composable () -> Unit) { content() }\n"
                        + "class DisposableScope { fun onDispose(block: () -> Unit) {} }\n");

    static final TestFile UI_STUBS =
            kotlin(
                    "package androidx.compose.ui\n"
                            + "interface Modifier { companion object : Modifier }\n");

    static final TestFile LAYOUT_STUBS =
            kotlin(
                    "package androidx.compose.foundation.layout\n"
                        + "import androidx.compose.runtime.Composable\n"
                        + "import androidx.compose.ui.Modifier\n"
                        + "@Composable fun Column(content: @Composable () -> Unit) { content() }\n"
                        + "@Composable fun Box(modifier: Modifier = Modifier, content: @Composable"
                        + " () -> Unit = {}) { content() }\n"
                        + "@Composable fun BoxWithConstraints(content: @Composable () -> Unit) {"
                        + " content() }\n"
                        + "@Composable fun Surface(content: @Composable () -> Unit) { content() }\n"
                        + "@Composable fun Card(content: @Composable () -> Unit) { content() }\n"
                        + "@Composable fun Scaffold(content: @Composable () -> Unit) { content()"
                        + " }\n"
                        + "@Composable fun Button(onClick: () -> Unit, content: @Composable () ->"
                        + " Unit) { content() }\n"
                        + "@Composable fun HorizontalPager(count: Int, content: @Composable (Int)"
                        + " -> Unit) {}\n"
                        + "@Composable fun VerticalPager(count: Int, content: @Composable (Int) ->"
                        + " Unit) {}\n");

    static final TestFile SHELF_STORE_STUB =
            java(
                    "package mobi.parchment.widget.adapterview;\n"
                            + "import android.widget.Adapter;\n"
                            + "public final class ShelfStateStore {\n"
                            + "    public <A extends Adapter> void bind(final long key,"
                            + " final Object shelf, final A adapter) {}\n"
                            + "}\n");

    static final TestFile PARCHMENT_COMPOSE_STUBS =
            kotlin(
                    "package mobi.parchment.compose\n"
                        + "import android.widget.Adapter\n"
                        + "import androidx.compose.runtime.Composable\n"
                        + "import mobi.parchment.widget.adapterview.ShelfStateStore\n"
                        + "open class ParchmentHostController(val state: ShelfStateStore)\n"
                        + "class ParchmentListController(state: ShelfStateStore) :"
                        + " ParchmentHostController(state)\n"
                        + "class ParchmentShelfController(state: ShelfStateStore) :"
                        + " ParchmentHostController(state)\n"
                        + "class ParallaxLayers(val bg: Adapter, val fg: Adapter)\n"
                        + "@Composable fun ParchmentList(listId: Long, adapter: Adapter, state:"
                        + " ShelfStateStore) {}\n"
                        + "@Composable fun ParchmentList(listId: Long, adapter: Adapter,"
                        + " controller: ParchmentListController) {}\n"
                        + "@Composable fun ParchmentShelf(shelfId: Long, adapter: Adapter, state:"
                        + " ShelfStateStore) {}\n"
                        + "@Composable fun ParchmentParallax(pairId: Long, layers: ParallaxLayers,"
                        + " state: ShelfStateStore) {}\n");

    static final TestFile PARCHMENT_NATIVE_STUBS =
            kotlin(
                    "package mobi.parchment.compose.lazy\n"
                            + "import androidx.compose.runtime.Composable\n"
                            + "import androidx.compose.ui.Modifier\n"
                            + "class ParchmentState\n"
                            + "class ParchmentSelectionState\n"
                            + "class ParchmentCardDeckState\n"
                            + "class ParchmentAccordionState\n"
                            + "class ParchmentBackReturnState\n"
                            + "class ParchmentChromeScrollState\n"
                            + "class ParchmentCrossCollectionDragState\n"
                            + "class ParchmentItemGestureState\n"
                            + "class ParchmentPinchZoomState\n"
                            + "class ParchmentPlaybackFocusState\n"
                            + "class ParchmentViewabilityTracker\n"
                            + "class ParchmentAutoPlayController\n"
                            + "class ParchmentHapticDetentController\n"
                            + "class StickyHeaderState(val key: Long = 0L, val index: Int = 0,"
                            + " val pinProgress: Float = 0f)\n"
                            + "class ParchmentPattern(val items: List<Any>) {\n"
                            + "    companion object {\n"
                            + "        fun vertical(items: List<Any>): ParchmentPattern ="
                            + " ParchmentPattern(items)\n"
                            + "    }\n"
                            + "}\n"
                            + "fun parchmentPattern(block: () -> Unit): ParchmentPattern ="
                            + " ParchmentPattern(emptyList())\n"
                            + "interface ParchmentItemScope {\n"
                            + "    fun Modifier.animateItem(): Modifier = this\n"
                            + "}\n"
                            + "interface ParchmentPatternScope {\n"
                            + "    fun items(\n"
                            + "        count: Int,\n"
                            + "        key: ((Int) -> Long)? = null,\n"
                            + "        contentType: (Int) -> Any? = { null },\n"
                            + "        itemContent: @Composable ParchmentItemScope.(Int) -> Unit,\n"
                            + "    )\n"
                            + "}\n"
                            + "interface ParchmentListScope : ParchmentPatternScope\n"
                            + "class ParchmentCardDeckScope {\n"
                            + "    fun items(\n"
                            + "        count: Int,\n"
                            + "        key: ((Int) -> Long)? = null,\n"
                            + "        contentType: (Int) -> Any? = { null },\n"
                            + "        itemContent: @Composable ParchmentItemScope.(Int) -> Unit,\n"
                            + "    ) {}\n"
                            + "}\n"
                            + "fun <T> ParchmentCardDeckScope.items(\n"
                            + "    items: List<T>,\n"
                            + "    key: ((T) -> Long)? = null,\n"
                            + "    contentType: (T) -> Any? = { null },\n"
                            + "    itemContent: @Composable ParchmentItemScope.(T) -> Unit,\n"
                            + ") {}\n"
                            + "fun <T> ParchmentCardDeckScope.itemsIndexed(\n"
                            + "    items: List<T>,\n"
                            + "    key: ((Int, T) -> Long)? = null,\n"
                            + "    contentType: (Int, T) -> Any? = { _, _ -> null },\n"
                            + "    itemContent: @Composable ParchmentItemScope.(Int, T) -> Unit,\n"
                            + ") {}\n"
                            + "fun <T> ParchmentPatternScope.items(\n"
                            + "    items: List<T>,\n"
                            + "    key: ((T) -> Long)? = null,\n"
                            + "    contentType: (T) -> Any? = { null },\n"
                            + "    itemContent: @Composable ParchmentItemScope.(T) -> Unit,\n"
                            + ") {}\n"
                            + "fun <T> ParchmentPatternScope.itemsIndexed(\n"
                            + "    items: List<T>,\n"
                            + "    key: ((Int, T) -> Long)? = null,\n"
                            + "    contentType: (Int, T) -> Any? = { _, _ -> null },\n"
                            + "    itemContent: @Composable ParchmentItemScope.(Int, T) -> Unit,\n"
                            + ") {}\n"
                            + "@Composable fun LazyParchmentList(\n"
                            + "    state: ParchmentState,\n"
                            + "    content: ParchmentListScope.() -> Unit = {},\n"
                            + ") {}\n"
                            + "@Composable fun LazyParchmentShelf(\n"
                            + "    state: ParchmentState,\n"
                            + "    content: ParchmentListScope.() -> Unit = {},\n"
                            + ") {}\n"
                            + "@Composable fun LazyParchmentGrid(\n"
                            + "    state: ParchmentState,\n"
                            + "    content: ParchmentPatternScope.() -> Unit = {},\n"
                            + ") {}\n"
                            + "@Composable fun LazyParchmentPattern(\n"
                            + "    pattern: ParchmentPattern,\n"
                            + "    state: ParchmentState,\n"
                            + "    content: ParchmentPatternScope.() -> Unit = {},\n"
                            + ") {}\n"
                            + "@Composable fun LazyParchmentPager(\n"
                            + "    state: ParchmentState,\n"
                            + "    content: ParchmentPatternScope.() -> Unit = {},\n"
                            + ") {}\n"
                            + "@Composable fun LazyParchmentCardDeck(\n"
                            + "    state: ParchmentCardDeckState,\n"
                            + "    content: ParchmentCardDeckScope.() -> Unit = {},\n"
                            + ") {}\n"
                            + "@Composable fun ParchmentMorphContainer(\n"
                            + "    content: @Composable () -> Unit = {},\n"
                            + ") { content() }\n"
                            + "@Composable fun ParchmentDepthBackdrop(\n"
                            + "    content: @Composable () -> Unit = {},\n"
                            + ") { content() }\n"
                            + "@Composable fun ParchmentDragHost(\n"
                            + "    content: @Composable () -> Unit = {},\n"
                            + ") { content() }\n");

    static final TestFile ADAPTER_STUBS =
            java("package android.widget;\n" + "public interface Adapter {}\n");

    static final TestFile BASE_ADAPTER_STUBS =
            java(
                    "package android.widget;\n"
                            + "public abstract class BaseAdapter implements Adapter {}\n");

    static final TestFile PATTERN_ITEM_STUB =
            java(
                    "package mobi.parchment.widget.adapterview.gridpatternview;\n"
                        + "public final class GridPatternItemDefinition {\n"
                        + "    public GridPatternItemDefinition(int top, int left, int h, int w)"
                        + " {}\n"
                        + "}\n");

    static final TestFile PATTERN_STUBS =
            java(
                    "package mobi.parchment.widget.adapterview.gridpatternview;\n"
                            + "import java.util.List;\n"
                            + "public final class GridPatternGroupDefinition {\n"
                            + "    public GridPatternGroupDefinition() {}\n"
                            + "    public GridPatternGroupDefinition(boolean vertical,"
                            + " List<GridPatternItemDefinition> items) {}\n"
                            + "    public void addGridPatternItemDefinition("
                            + "GridPatternItemDefinition item) {}\n"
                            + "}\n");

    static final TestFile PATTERN_VIEW_STUBS =
            java(
                    "package mobi.parchment.widget.adapterview.gridpatternview;\n"
                            + "public final class GridPatternView {\n"
                            + "    public void addGridPatternGroupDefinition("
                            + "GridPatternGroupDefinition def) {}\n"
                            + "}\n");

    static final TestFile PATTERN_LAYOUT_MANAGER_STUBS =
            java(
                    "package mobi.parchment.widget.adapterview.gridpatternview;\n"
                            + "import java.util.List;\n"
                            + "public final class GridPatternLayoutManager {\n"
                            + "    public void addGridPatternGroupDefinition("
                            + "GridPatternGroupDefinition def) {}\n"
                            + "}\n");

    static final TestFile RV_PATTERN_LAYOUT_MANAGER_STUB =
            java(
                    "package mobi.parchment.widget.adapterview.gridpatternview;\n"
                            + "import java.util.List;\n"
                            + "public final class PatternLayoutManager {\n"
                            + "    public PatternLayoutManager(int orientation, int spacing,"
                            + " float ratio, List<GridPatternGroupDefinition> groups) {}\n"
                            + "}\n");

    static final TestFile SECTION_LAYOUT_STUBS =
            java(
                    "package mobi.parchment.widget.adapterview.gridpatternview;\n"
                        + "public final class SectionLayout {\n"
                        + "    public static Object mosaic(GridPatternGroupDefinition... defs) {"
                        + " return null; }\n"
                        + "}\n");

    static final TestFile ADPF_STUBS =
            java(
                    "package mobi.parchment.adpf;\n"
                            + "public final class AdpfWorkloadHintSink implements AutoCloseable {\n"
                            + "    public static AdpfWorkloadHintSink create() { return new"
                            + " AdpfWorkloadHintSink(); }\n"
                            + "    @Override public void close() {}\n"
                            + "}\n");

    static final TestFile VIEW_GROUP_STUB =
            java(
                    "package android.view;\n"
                            + "public class ViewGroup {\n"
                            + "    public static final int FOCUS_BEFORE_DESCENDANTS = 0x20000;\n"
                            + "    public static final int FOCUS_AFTER_DESCENDANTS = 0x40000;\n"
                            + "    public static final int FOCUS_BLOCK_DESCENDANTS = 0x60000;\n"
                            + "    public void setDescendantFocusability(int focusability) {}\n"
                            + "    public int getDescendantFocusability() { return 0; }\n"
                            + "}\n");

    static final TestFile FRAMEWORK_LIST_STUB =
            java(
                    "package android.widget;\n"
                            + "import android.view.ViewGroup;\n"
                            + "public class ListView extends ViewGroup {}\n");

    static final TestFile ABSTRACT_ADAPTER_VIEW_STUB =
            java(
                    "package mobi.parchment.widget.adapterview;\n"
                            + "import android.view.ViewGroup;\n"
                            + "public abstract class AbstractAdapterView extends ViewGroup {}\n");

    static final TestFile PARCHMENT_LIST_STUB =
            java(
                    "package mobi.parchment.widget.adapterview.listview;\n"
                            + "import mobi.parchment.widget.adapterview.AbstractAdapterView;\n"
                            + "public class ListView extends AbstractAdapterView {}\n");

    static final TestFile PARCHMENT_GRID_STUB =
            java(
                    "package mobi.parchment.widget.adapterview.gridview;\n"
                            + "import mobi.parchment.widget.adapterview.AbstractAdapterView;\n"
                            + "public class GridView extends AbstractAdapterView {}\n");

    static final TestFile PARCHMENT_PATTERN_STUB =
            java(
                    "package mobi.parchment.widget.adapterview.gridpatternview;\n"
                            + "import mobi.parchment.widget.adapterview.AbstractAdapterView;\n"
                            + "public class GridPatternView extends AbstractAdapterView {}\n");

    static final TestFile PARCHMENT_CAROUSEL_STUB =
            java(
                    "package mobi.parchment.widget.adapterview;\n"
                            + "public class MaskedCarouselView extends AbstractAdapterView {}\n");

    static final TestFile PARALLAX_VIEW_STUB =
            java(
                    "package mobi.parchment.widget.adapterview;\n"
                            + "import android.view.ViewGroup;\n"
                            + "public final class ParallaxView extends ViewGroup {}\n");

    static final TestFile RECYCLER_PARALLAX_VIEW_STUB =
            java(
                    "package mobi.parchment.widget.adapterview;\n"
                            + "import android.view.ViewGroup;\n"
                            + "public final class RecyclerParallaxView extends ViewGroup {}\n");

    static final TestFile TV_LEANBACK_MANIFEST =
            manifest(
                    "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                            + "    package=\"sample.tv\">\n"
                            + "    <uses-feature android:name=\"android.software.leanback\""
                            + " android:required=\"false\" />\n"
                            + "</manifest>\n");

    static final TestFile PHONE_ONLY_MANIFEST =
            manifest(
                    "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                            + "    package=\"sample.phone\">\n"
                            + "    <uses-feature android:name=\"android.hardware.touchscreen\""
                            + " android:required=\"true\" />\n"
                            + "</manifest>\n");

    // Pre-compiled Kotlin 2.2 JAR for mobi.parchment.compose.lazy.{ParchmentItemScope,
    // ParchmentPatternScope, LazyParchmentList} whose .class files expose JVM synthetic
    // parameter names (p0, p1, p2, ...) while Kotlin callers pass named or positional arguments.
    static final TestFile COMPILED_LAZY_SCOPE_JAR =
            bytes(
                    "libs/compiled-parchment-lazy.jar",
                    Base64.getDecoder()
                            .decode(
                                    "UEsDBBQACAgIAAAAIQAAAAAAAAAAAAAAAAAUAA0ATUVUQS1JTkYvTUFOSUZFU1QuTUZVVAUAAQCmzh"
                                        + "L+ygAA803My0xLLS7RDUstKs7Mz7NSMNQz4OVyLkpNLElN0XWqtFLwSi1xKkrMzCtW8M4vycnM"
                                        + "4+Xi5QIAUEsHCK8TKa85AAAANwAAAFBLAwQUAAgICAAAACEAAAAAAAAAAAAAAAAANAAJAG1v"
                                        + "YmkvcGFyY2htZW50L2NvbXBvc2UvbGF6eS9QYXJjaG1lbnRJdGVtU2NvcGUuY2xhc3NVVAUA"
                                        + "AQCmzhKVUDtPw0AM/nyFFsKrvAuMIAQMpFRsiIEFEVQeohIL0yUccG1yVyXXCpj6uxhQJTZ+"
                                        + "FMKpihAwIZ3tz/Znn+33j5dXAIdYJewmNtR+W6bRQ6KM8yObtG2m/Fg+P/mXX+HAqaQR2bYq"
                                        + "gQjlpuxKZph7/yJsqsiVUCBMSKMT6VTOJWxu1X+zDrb/hgjrdZve+03lwlRqk/nSGOuk05bx"
                                        + "uXXnnThm1my9ZV2sjX+mnLyVTnJMJN0CryFyBQK1csDjiUedoyqj2z3CTr/neaIiPFFm1O+N"
                                        + "3VX6vZqo0ulkWayy3WE52XzrFQt5RY1Qrf/vKDwL/19quE6423KEtauOcTpRgenqTIexOvrei"
                                        + "bDxO8sNZaKcSn/QvIbtpJE61rEirAxrrv/0K/LMGMHgBCOEURTZX2KvmI/EdpmlRENHoDLQi"
                                        + "1hhu8/RMS4Zv0EhgDd4E5gMMIXpADMo34AyzGKO8xnmMyxkGP0EUEsHCCbR+ShmAQAAPQIA"
                                        + "AFBLAwQUAAgICAAAACEAAAAAAAAAAAAAAAAANwAJAG1vYmkvcGFyY2htZW50L2NvbXBvc2Uv"
                                        + "bGF6eS9QYXJjaG1lbnRQYXR0ZXJuU2NvcGUuY2xhc3NVVAUAAQCmzhK1Vd1vG0UQ/+3Z57Md"
                                        + "u3ENCXZKy0FNmrRJ7Lh8tQ5BVUjFIceNcBIJ5QGdzxvnEvvOut0LCQ8o/waviCfe4AUBEkQg"
                                        + "9YE/CjF7thsLoqYBYd3NzP5uvnZmdv3Hnz/9AuB9fMCw3PNbbrlvB85+j3uy7Pi9vi94uWt/"
                                        + "cVLeHMGbtpQ88JqO3+cGGEPuwD6yScnrlJ+0DrgjDcQYdFfynmBoz1n1Q192Xa98cNQr74We"
                                        + "I13fE+XHQ2m59t++V2vzO4wZl4ZZWayfJ2p5knd4UBuD6r7Xqa1elsyFXu7V/16CSx1VydEL"
                                        + "lduiMka1rl2Y/zDItueqmFQJlOp+0CkfcNkKbJci2p7nS3sQvRF2u3ary2sMt5+n5kulSVrZ"
                                        + "qIulNt+zw65k+HbuxbIeH5La/z4A1j/rrypx5xzd9kTY7/uB5O0nfR5E+1w/dnhfCQYyDJvN"
                                        + "kD6Yjt3tCvNzV+6bw02bdtAJ1Z6ESRUyn/kxXc+U+64wJSlwuWCOMntoRkVL4hpDYsWlzqwy"
                                        + "TM2N5diUgUvDNr+TQQ7X08giz/DgyoUtDZqzbOBlhqTVaG49aqytM9Su3qORq1oG03glhSkU"
                                        + "GG49vy0GZjLQkZiAhlcZro+6tMGl3balTeOj9Y5idLtoioCBHSqBrgzt2FVShaT2MsM3Z6dL"
                                        + "aa2gpbXc2WmaHi2nDVgyYtGXVFpLagN58Cb3CmenVa3CPv4sp81olVg1kYsT16vTSS2XmMnl"
                                        + "43laRTRZYBUjwlPP8EQ+TqjCb+bSM8UIzYzZxCoTv32d0JLZj2Z/P03EVK5Vhvv/4gAwtXnd"
                                        + "8UOPjlDskJ8w5EfVOp9yhgnHp3Ptya2TPqeV6snaALnAoEoGlaveIdTUkZ/1Y3IsyNHIoYpK"
                                        + "CqtXH54PByfF6vW7wsB9hsw4wmA0ZdhaOqRdpJpux7NlGND+Sp9QPdwet7wjV7h0K5Fzu8fJ"
                                        + "7aPzu4ghvua3STvblLZzuGH3t9QFxjBZdz3eCHstHgyRjOV5PFjr2kJwsks3/TBw+GNXfSsO"
                                        + "Y+0MIo0FSFBfEVfzCS3O1DzT+l21goH3iE/Fo9lNRjQ1orkU0pgg+QEhnMwM4tVi4imyPyP7"
                                        + "aX7yB7z065Suf/kVdLYxpRskpL9H8Qw3GndvLCwW4z/ipo7vokAPieqITSazqJE4TQsFTJPT"
                                        + "AvHXKPisUsAK4XkyeIvet1GkY6p+Bfr7Vm7ewSrxbUrqlrLaRcyCGT2v4w0Lt1Gy8CZmd8EE"
                                        + "7mBuF9cE5gXuCugRvRfRBYHFSFgSKAtUBJYFqn8BUEsHCM3QsKDBAwAAKAgAAFBLAwQUAAgI"
                                        + "CAAAACEAAAAAAAAAAAAAAAAAPwAJAG1vYmkvcGFyY2htZW50L2NvbXBvc2UvbGF6eS9QYXJj"
                                        + "aG1lbnRQYXR0ZXJuU2NvcGUkaXRlbXMkMS5jbGFzc1VUBQABAKbOEqVSbU8TQRB+ti20lEPe"
                                        + "lBdf8AXEFpSjqCSmaCQEkksqEkuaGD9trwssvdttenuN+pP8JDGBRBPjZ3+UcfZaMYoxQZO7"
                                        + "2cmzM7MzzzNfv338DOAxVhkehbou3RZv+wehUMb1ddjSkXAD/vaNu/MD3uHGiLaq+rol5qQR"
                                        + "YTRXyoIxjBzyDqdgte8+rx8K32SRZphpahNI5R52QncvVr6RWkXuVs+jzD6G/jWppHnCkC4U"
                                        + "aw6yyOWRwQBDxhzIiKFc+efOylRdqo5uCobxgles/GyypmWDrlPSMDCPYb5Q+X2CcvEs9Mug"
                                        + "23FYF+0sxhhyUpkaD2KRjOE5uIhLeYxjwsEQLuSRwhQ91ioxjP2paG7NDxIWbCSNnvO2q7vr"
                                        + "2xubDmbgDBB4nWG00mPzmTC8wQ23/YedNCmYsgY0SdM6RHzqtSSvb5mhdG72sigyDHUpbIg9"
                                        + "HgfE0bvC+WUoe5W/61/+v/sVeuCsaLRDi7jLkK2auL7UpN4zG7ohLPPa50GNtyWvB2LXGobh"
                                        + "ilSiK2QPcTylRHsj4FEkaP2GN5Uf6EiqfaL9QDcY8lUdt32xJW309ItYGRmKmowkpa8rpQ1P"
                                        + "2sQyyZYhUfrpn7Y6kjQZ+mnDCXHJm7WS0dm3cIL8UaLgMlmnC2IwSRm1G9RLWKUzZfVm761F"
                                        + "iWx/Ep1LMie6t71M6w1jBGxknWqM9mo8JdRGOQuLXzB+jMljTP+tmnNazcFlXKH7HK6ejjCZ"
                                        + "xACDn5B6eYJrH3DjKAEyWCGb7zUMTOF+gi7gHh4kzy3hIZ0zFHETadx6hbSH2eSbw20P87jj"
                                        + "ofAdUEsHCG3BvKNjAgAAowQAAFBLAwQUAAgICAAAACEAAAAAAAAAAAAAAAAARAAJAG1vYmkv"
                                        + "cGFyY2htZW50L2NvbXBvc2UvbGF6eS9QYXJjaG1lbnRQYXR0ZXJuU2NvcGUkRGVmYXVsdElt"
                                        + "cGxzLmNsYXNzVVQFAAEAps4SpVBNSwMxFJx0q2trq/XbKnjyoKKu9VoUpCIs1A+sePGU3UZN"
                                        + "u0nKbraoP8mbN/HgD/BHiW9XBfEmQniZTObx5s3b+8srgD0sMewrE0hvwOPwVgltvdCogUmE"
                                        + "F/GHe+/smz7j1opYd0IzEKuH4pqnkfXVIEpcMIZajw85degb7zToidC6cBiq0gqVrHY/1QyP"
                                        + "a+0/z2r67b6xkdReb6i861SHVhqdeEdfqNH83/8uDfhtvrl+ydD4s1UXbgUjGB3HGEoMU9+D"
                                        + "j4XlXW55k6Gghg7lXsgKGFg/A5RU4U4ScnYYKj+zZXA7Ng22+xResWW6gmGyLbU4SVUg4gse"
                                        + "RMRUfK1F3Ip4kgjqKHdMGofiSGZ/9fNUW6nEpUwkiQ+0NpbnAaCBAorIfdRKmW3yM0evDdAe"
                                        + "dE9sLG9u1YtzI/XRZ5Sfcr/zVMvUB9JXCTlYyBlagHaeQR2L2XaYJQSsED9OmsoVHB/V/Exg"
                                        + "0kcNUz6mPwBQSwcIN3m5snABAACEAgAAUEsDBBQACAgIAAAAIQAAAAAAAAAAAAAAAAAoAAkA"
                                        + "bW9iaS9wYXJjaG1lbnQvY29tcG9zZS9sYXp5L1N0dWJLdC5jbGFzc1VUBQABAKbOEtVUzVPb"
                                        + "VhD/PflDshEgRE2w2wRC3AZsiIzT9CN2SCmFxlPjZmqXCydZCBCWJcaSmdBDh3+j1x56b09p"
                                        + "Dx2mx576F3W6T5KJCRlMPy6dsXf3/d6+fb9d7dvf//zlVwBP8Ixhoeu2Le1Y7xmHXdPxNcPt"
                                        + "Hrueqdn6N6da0++3v/BFMAblSD/RCXUOtC/bR6ZBaIwhYflm12P4YbF+XZznA/i57vtmz2ka"
                                        + "7rFZqQch+75la3XL8yv1juvblqMdnXS1/b5j+JbreNpWZK3+y/1yZWmHsUfV1uP666lU1v4D"
                                        + "+tViq1VZG0WyukJeQwTqrnNww1PFN/AelXN15WaJ1egzhlkF/KKgXzsWv4Pqhnt1t3egHZl+"
                                        + "u6dbdIPuOK6vh7c1XL/Rt+0KQ/46L3LR27ZJbsmqf2h5axLSDHeGErAcXl3d1mqO36PzluGJ"
                                        + "kBkyxqFpdKJriLPeNcmR4f7i1ZIMIU0e5IDoy5jAZBrjUCQkGMYMly5y/NbpsSlhmgDexRsh"
                                        + "KCFDQJ4TzEfN/fAfNAc9mNfbmyHWMU8Z5kf18UiXMrmMB+Tye+a+3rd9hp//Dy+wdvV78eYq"
                                        + "jJ5B4bfIr4qYY5BqjWZrvbGxybB8bdaXz1Zk3MVCCvO4d7nv3pCKiHdlJJBMQ8B9hqk6hbuo"
                                        + "Ia8VPYnFUeXgue2P8rrpE7384a6+UNEYNPAy5xs5bJu+vqf7OnWM0D2J0dQXuAAD6xD0wuKr"
                                        + "Ell7qwx/nJ+V0+dnaUERAjUrkDn/ykyFmyQG0OAvCbku4TmhxBbi0vmZIhSEUqwsc0xS46rw"
                                        + "TCjFyzOSoCRySrjmsiTOslIywKULPKnGCU0RfltJ57KBnzx0hpXGfvs+KUjjuTllgt9YvqVM"
                                        + "5qaDvVjkkQw9eF5lFmTbYlAHRRl+aldA/rhKf3dqUj8N4my+oK/gUaBBQD5myEHkzfigQ40T"
                                        + "33D3TIbJuuWYjX63bfZafDByLq6h2zt6z+LrCEw1rQNH9/s9svNf9R3f6po158TyLNq+GIbr"
                                        + "ryYtzYamrxudbf04CiHXHMfsbdi655m0nW66/Z5hbll8LxuF3AkDDsXBKvV+nDcLYsjyx0D6"
                                        + "Ka1swhOkcwV17CWmiqpKckV9i2Q2rs6Q+pH3GT4hmaTaZzGFdbLfD0/hFmaDqDlaZ2mfWzm8"
                                        + "TSe4NU1WLLAyeIfu/zSIJWKD9FyC3KWgfUOZGrJJKincxh2yOc0mhRdJ380kEt9+R4N/O5MQ"
                                        + "yUj/hPw53msUissr2fhLLIZsPyMZh5AaD3jPBFxlCjBBl8hQMEm8ZeK7hEJUB14fzl4sqCtX"
                                        + "kk5CDZKWQxcsU1qIkikGyYgsoh7DJsk0reaDusxiK3Bbw+ekdwl/QGy0XcRqKAW/VZRJ42GN"
                                        + "avqIHDx8gA93oXhIePjIw8ceZgMj5+FxYEwHMuOh4qHq4YmHJQ/LfwFQSwcI3Ljj6zAEAAAJ"
                                        + "CgAAUEsDBBQACAgIAAAAIQAAAAAAAAAAAAAAAAAwAAkAbW9iaS9wYXJjaG1lbnQvY29tcG9z"
                                        + "ZS9sYXp5L1N0dWJLdCRpdGVtcyQxLmNsYXNzVVQFAAEAps4SpVNtTxNBEH62LW0pxQKKiC+o"
                                        + "ULEU5cAPfrBoQggkjbUS2zQxftpeF1h6t9vc7TXqr5KYSNTEH+CPMs5eD2OUgInJ7dzkmZnn"
                                        + "ZubZ+/7jyzcAT7HBUPV1VzoDHriHvlDGcbU/0KFwPP7+ndMyUfe5KUsj/LC8kQNjmDriQ05R"
                                        + "deC87B4J1+SQZljoa+NJ5RwNfWc/Uq6RWoXObuJR5RhDdlMqaZ4xpCsrnSJyyBeQwThDxhzK"
                                        + "kOFB499bqRGdVEPdFwzlSuPPnmorv0EdLXuUP1tpt8/CU9IwzPxNwbB8AXECFTGJSwWkcJnI"
                                        + "BrTS/KbrxaNakObL15ut9lZze6eIayiOEzjPMN1IVvZCGN7jhttW/GGadElZAwbWtw5tN/VW"
                                        + "kje2zrB48YpyWGKYHO2pJ/Z55NF8nyvnLnfvFN7jxohAtVw9ELXRqJGRntOQoak1zhf5P+OP"
                                        + "avUz1k0X5R6WGXJ2uLU+jZLZ1j1hFdMu9zo8kLzribY1DKWGVKIZ+V0RJMh4Sx4obqKA/GJd"
                                        + "KRFsezwMBd230o5yPR1KdUASHOoeQ6Glo8AVu9JWzr+KlJG+6MhQEtWWUtrwuGWsk4QZEihL"
                                        + "Z95qSjJl6NCVJmSFvCUrH73HqicoHMdqVskWRyAm4pJpe3GIyhY8pkjKas8+WItVstk4uxRX"
                                        + "Xh1Fk0rrTVE9/TSxX5raIq6Z5ONPCLHZ2erqJ1w5jy/7iy+L2ZgvT5HTIebiHGDiK1KvTzD3"
                                        + "EdePYyCDh2QLScugDazFaBn34cSfq9COgAXKuIE0br5Buo5b8bOA23Xcwd06Fn8CUEsHCACc"
                                        + "V3ZeAgAAhwQAAFBLAwQUAAgICAAAACEAAAAAAAAAAAAAAAAAGwAJAE1FVEEtSU5GL21haW4u"
                                        + "a290bGluX21vZHVsZVVUBQABAKbOEmNgYGBmYGBggmIw4FLlks7NT8rUK0gsSs7ITc0r0UvO"
                                        + "zy3IL07Vy0msqhRiCy4pTfIuUWLQYgAAUEsHCPK+jw44AAAAPwAAAFBLAQIUABQACAgIAAAA"
                                        + "IQCvEymvOQAAADcAAAAUAA0AAAAAAAAAAAAAAAAAAABNRVRBLUlORi9NQU5JRkVTVC5NRlVU"
                                        + "BQABAKbOEv7KAABQSwECFAAUAAgICAAAACEAJtH5KGYBAAA9AgAANAAJAAAAAAAAAAAAAACI"
                                        + "AAAAbW9iaS9wYXJjaG1lbnQvY29tcG9zZS9sYXp5L1BhcmNobWVudEl0ZW1TY29wZS5jbGFz"
                                        + "c1VUBQABAKbOElBLAQIUABQACAgIAAAAIQDN0LCgwQMAACgIAAA3AAkAAAAAAAAAAAAAAFkC"
                                        + "AABtb2JpL3BhcmNobWVudC9jb21wb3NlL2xhenkvUGFyY2htZW50UGF0dGVyblNjb3BlLmNs"
                                        + "YXNzVVQFAAEAps4SUEsBAhQAFAAICAgAAAAhAG3BvKNjAgAAowQAAD8ACQAAAAAAAAAAAAAA"
                                        + "iAYAAG1vYmkvcGFyY2htZW50L2NvbXBvc2UvbGF6eS9QYXJjaG1lbnRQYXR0ZXJuU2NvcGUk"
                                        + "aXRlbXMkMS5jbGFzc1VUBQABAKbOElBLAQIUABQACAgIAAAAIQA3ebmycAEAAIQCAABEAAkA"
                                        + "AAAAAAAAAAAAAGEJAABtb2JpL3BhcmNobWVudC9jb21wb3NlL2xhenkvUGFyY2htZW50UGF0"
                                        + "dGVyblNjb3BlJERlZmF1bHRJbXBscy5jbGFzc1VUBQABAKbOElBLAQIUABQACAgIAAAAIQDc"
                                        + "uOPrMAQAAAkKAAAoAAkAAAAAAAAAAAAAAEwLAABtb2JpL3BhcmNobWVudC9jb21wb3NlL2xh"
                                        + "enkvU3R1Ykt0LmNsYXNzVVQFAAEAps4SUEsBAhQAFAAICAgAAAAhAACcV3ZeAgAAhwQAADAA"
                                        + "CQAAAAAAAAAAAAAA2w8AAG1vYmkvcGFyY2htZW50L2NvbXBvc2UvbGF6eS9TdHViS3QkaXRl"
                                        + "bXMkMS5jbGFzc1VUBQABAKbOElBLAQIUABQACAgIAAAAIQDyvo8OOAAAAD8AAAAbAAkAAAAA"
                                        + "AAAAAAAAAKASAABNRVRBLUlORi9tYWluLmtvdGxpbl9tb2R1bGVVVAUAAQCmzhJQSwUGAAAA"
                                        + "AAgACAAxAwAAKhMAAAAA"));

    // Pre-compiled Kotlin 2.2 JAR for mobi.parchment.compose.ParchmentShelf overloads
    // (shelfId: Long, adapter, state, modifier = ...) and (maxItems: Int, adapter, modifier = ...)
    // whose .class files expose JVM synthetic parameter names (p0, p1, ...) to verify mixed
    // positional + named argument resolution against compiled Kotlin AARs.
    static final TestFile COMPILED_COMPOSE_HOST_JAR =
            bytes(
                    "libs/compiled-parchment-compose.jar",
                    Base64.getDecoder()
                            .decode(
                                    "UEsDBBQACAgIAAAAIQAAAAAAAAAAAAAAAAAUAA0ATUVUQS1JTkYvTUFOSUZFU1QuTUZVVAUAAQCm"
                                        + "zhL+ygAA803My0xLLS7RDUstKs7Mz7NSMNQz4OVyLkpNLElN0XWqtFLwSi1xKkrMzCtW8M4vycnM"
                                        + "4+Xi5QIAUEsHCK8TKa85AAAANwAAAFBLAwQUAAgICAAAACEAAAAAAAAAAAAAAAAALQAJAG1vYmkv"
                                        + "cGFyY2htZW50L2NvbXBvc2UvQ29tcGlsZWRNb2RpZmllci5jbGFzc1VUBQABAKbOEpVSTW8TMRB9"
                                        + "4y35WFJICR8J5aOlkUovbFs4UYRURSBWSoNEql568m7c4mRjV2sn4pi/BNw4oEjc+FGI2QXBgUux"
                                        + "LM/Mm/Ebz5O///jyFcAzdAnbU5vo6ELm6fupMj5K7fTCOhX12OpMjY7sSJ9plVdBhOZYzmWUSXMe"
                                        + "vU3GKvVVBITaizTTRvuXhODxzglh75Kc3QKQRltTRZUQdrvxYHh8OOi9Ijzt/zfJQQN1hHXUcJVQ"
                                        + "/wM3sFqgAtcIW32bn0dj5ZNcauMiaYz10nOViwbWD2ZZdkBY60+s55GiI+XlSHrJmJjOA9ZMFAcI"
                                        + "NCkclkR80IW3y95oj7C5XIShaItQNNlbLmpn7eViQ+yLXXpO4tuiEhSF+4Sdy87Hvblfq/cr/cY6"
                                        + "P/SzxD2ZeML6u5nxeqpiM9dOJ5k6/DsPYaVnR4rQiI1ReS+TzilGw6Gd5al6zT0Ind8EJ/9cr/A7"
                                        + "sVLO2ikEZPuQowrbZonWcKWMNjhqsS1W9RMan3H9YxkE2OQzLEsFU3TwqBAQD7BVfj7WmSlunCKI"
                                        + "0Sr3TdyKcRt3YrTROQU53MU65x3uOdx3WP0JUEsHCCrzKjmyAQAAuQIAAFBLAwQUAAgICAAAACEA"
                                        + "AAAAAAAAAAAAAAAANwAJAG1vYmkvcGFyY2htZW50L2NvbXBvc2UvQ29tcGlsZWRNb2RpZmllciRD"
                                        + "b21wYW5pb24uY2xhc3NVVAUAAQCmzhKVUctu00AUPTN2E8c1NG15pLwfoVAWuClILKiQSgQiUppK"
                                        + "pIqEspo4A53G9lSeScWyKz6EP6hYVAIJVV3yUYg7Duq6+HHvnTPnHs89/v3nxy8AL7DK0Mr0SMUH"
                                        + "okj2MpnbONHZgTYyblNWqRxv67H6pGTRdIDIlc6rYAz1fXEo4lTkn+Od0b5MbBUew+MLilUxx1DZ"
                                        + "VLmyrxm8J2uDCFUEIXzUGHy7pwzD8+5/H+0VQ7CZpKVuCO7Ewmaz0+vvbvXabyMsIKoRXGdY7E60"
                                        + "JWK8La0YCyuolWeHHtnCXQADm7iCZuVflKvWqRq3GFZPj6KQN/jsDXhw9tVrnB5t8HX2phbws28V"
                                        + "P+B1z7E3GNYuOgUdoHY+CMNye8Z7r43t2+nIPJtYsqatx5Jhoaty2ZtmI1nsilFKyFJXJyIdiEK5"
                                        + "9T8w6uS5LNqpMEaSoWFfT4tEvlNub+XDNLcqkwNlFJG38lxbYenTBi2yyCcDKmD1hvPMmUI3/SFC"
                                        + "79EqdvZQnnt6gvC43L5PsVKCPh5QjGYEzJftAS6dN18ntrvmf4J/PMHl71g8LgEPDymGROMkdQcr"
                                        + "aJbSd/GI8kvCl0hweQivgyvlcxXXOqTX6BD3xhDM4CZuDeEbRAa3DaoGwV9QSwcIus9n3N0BAADt"
                                        + "AgAAUEsDBBQACAgIAAAAIQAAAAAAAAAAAAAAAAAsAAkAbW9iaS9wYXJjaG1lbnQvY29tcG9zZS9D"
                                        + "b21waWxlZEFkYXB0ZXIuY2xhc3NVVAUAAQCmzhKNjs9Kw0AQxr/daFvjv9Yq1BcQT25bvHkqBbFQ"
                                        + "ESx4yWmTrLpNshuym+Kxz+VBCt58KHHSvoAzw8wH8zG/+fn9/AJwiwuGq8LGWpSySt4LZbxIbFFa"
                                        + "p8SUps5VOkll6VXVBmPoLuVKilyaN/EUL1Xi2wgYevPM+lwb8ai8TKWXdwy8WAVE4E0DA8saQRf4"
                                        + "h27UkFQ6YrjcrDshH/CQd0m9DjbrMR+y73UraAxjhuv5/94jJGH60932wTq/8HXsbjLPEC5sXSXq"
                                        + "nuxEfK6N14V60U7HuZoYY7302hrXIiT2sAuO/raf4ZzmiG7vU7YiBDO0t9XBwQwhDmc4wnEE5nCC"
                                        + "0wjcoevQ+wNQSwcI3lXpUggBAABiAQAAUEsDBBQACAgIAAAAIQAAAAAAAAAAAAAAAAAvAAkAbW9i"
                                        + "aS9wYXJjaG1lbnQvY29tcG9zZS9Db21waWxlZFNoZWxmU3RvcmUuY2xhc3NVVAUAAQCmzhKNUMtK"
                                        + "AzEUPcm00zpWre/6WrjzAY6K4EIRtCAWqoKVbrrKTKONnUlkkorLfot/4EpwIcWlHyUmox8ghHPv"
                                        + "OeeSnNyv7/cPAAdYI9hMVSTCR5bFvZRLE8YqfVSah3VbRcK7rR5P7lpGZbwEQlB9YE8sTJi8D6+j"
                                        + "Bx6bEjwC/1hIYU4IvI3NdgVF+AEKKBEUTE9ogu3mv185Iphu9pVJhAwvuWFdZpjVaPrk2cjUAQhI"
                                        + "3zU2D30Wrtu1XXePYH00rAS0RgNaHQ0DWqa10XCf7pKz0ueLXyjTqucG94m7Y7b+G+JCadMyg0jv"
                                        + "9I1NXFddTjDVFJJfDdKIZ7csSqwy01QxS9osE47/iUFLDbKYnwtHlm4G0oiUt4UW1j2VUhlmhJIa"
                                        + "e6B2IX/Z3X4s1iwLcw4Ut95QfnUfxJJFPxfLWLZY+R3AGILcX8lxEau2Hlpv3HqVDrwGJvIziakG"
                                        + "qphuYAazHRCNOcx3UNAINBY0ihr+D1BLBwhav/bscAEAAAECAABQSwMEFAAICAgAAAAhAAAAAAAA"
                                        + "AAAAAAAAAC8ACQBtb2JpL3BhcmNobWVudC9jb21wb3NlL0NvbXBvc2VIb3N0U3R1YnNLdC5jbGFz"
                                        + "c1VUBQABAKbOEsVVW08bRxT+Zm3j9WLDYgzBbqC0uMUEkwWS3uKmUYoUZRNDqrrlhb6M1wMs3gva"
                                        + "WaNIlSr+Q5/6M9on1IeK5/6oqmfGLoEUNURqVdk635kzZ8585+Lx73/8+huA+3jEsBLGXd855ol3"
                                        + "GIoodbw4PI6lcLaG+DSWaScddOXzNA/GYB/xE+4EPDpwXnSPhEfWDMPEV3+d7xyKYJ/htPGs/Q+B"
                                        + "/UD0Hvf4cSqS1pv8dMROGifija7bcc/f9ynmyi7DUjtODpwjkXYT7kfS4VEUpzz1Y9J34nRnEAQt"
                                        + "hjwf0jBhMiz04zTwI+foJHT8iKwRDxw3ShM673syD4thxjsUXn8UgNLmoSBHhuVG+/XStC5ZOirI"
                                        + "ARErooiShXFMMOQkERImbAYzHHE3USZWUiXt9hjYM4bGTUvJsPoW1aTe37igDLNXW1zviX0+CFKG"
                                        + "H//fVrt/L7vq/vINz+fxDkNBWXlEo8Fw76Y31y8OtYqYx0IBt/FuETmMWTDwHsO3DfffKsyVwTZD"
                                        + "/tJNRShpOlyGw//gmmuLqnJbUrktM0y1Rz+VbZHSLyjlNCFGeJKhV8VQAsStT6aXvlqtk9bbYPj+"
                                        + "/LRunZ9ahm0MoaBhzrgGbLPWsM9Pa8Y62xyzDcIMYZYwRzhGmN80TeVmrBdqi69cLcLxC9cLF0Vh"
                                        + "kyliG2/d4DzuM0y//iLe7dP0Z7finmCYbPuR2BmEXZF8w7sBWcrt2OPBLk98tR4Z618PotQPhRud"
                                        + "+NIn08UD8vjV68RQ6qTc62/z49GxohtFItkKuJSCtq1OPEg88cRXe9VRyN1hwEtxsEG9yqpmkKyq"
                                        + "waT1J7T6jjBHWGmWC2eYXCtPkaxmy9MEP6sO4lOSY1SqaUziM9Lv6DgV+szoeBWYmCU/pdm4hYzW"
                                        + "ypgjvwekz2T1COSvSrtANGqkKxJfEgW1U53J2eYPP2H8Fyye4/aD7EJzrZo9w/tDJi2SGTBbU5rQ"
                                        + "F1l0+QRda+mklkZJPSdUu6VVnVTzmmyKxF5lszh0RB0f6GxKOhumNZWDoXOYzFzD/sMR+4cUQpdw"
                                        + "Pk/crSH37dpq8wyNK8RLl4hPEYsK3TFFq891Igwf0asxT4Ef6kMf4wvCF2RfofB39pBxsaq/TawR"
                                        + "4q4LB+t7YKq7m3soSvoTwT2JipamxKyELXFLoiwxJ1En+59QSwcILo8XB3ADAADvBwAAUEsDBBQA"
                                        + "CAgIAAAAIQAAAAAAAAAAAAAAAAAbAAkATUVUQS1JTkYvbWFpbi5rb3RsaW5fbW9kdWxlVVQFAAEA"
                                        + "ps4SY2BgYGZgYGCCYjDg0uESy81PytQrSCxKzshNzSvRS87PLcgvThUScoYwPPKLS4JLSpOKvUuU"
                                        + "GLQYAFBLBwh+/OXUOgAAAEYAAABQSwECFAAUAAgICAAAACEArxMprzkAAAA3AAAAFAANAAAAAAAA"
                                        + "AAAAAAAAAAAATUVUQS1JTkYvTUFOSUZFU1QuTUZVVAUAAQCmzhL+ygAAUEsBAhQAFAAICAgAAAAh"
                                        + "ACrzKjmyAQAAuQIAAC0ACQAAAAAAAAAAAAAAiAAAAG1vYmkvcGFyY2htZW50L2NvbXBvc2UvQ29t"
                                        + "cGlsZWRNb2RpZmllci5jbGFzc1VUBQABAKbOElBLAQIUABQACAgIAAAAIQC6z2fc3QEAAO0CAAA3"
                                        + "AAkAAAAAAAAAAAAAAJ4CAABtb2JpL3BhcmNobWVudC9jb21wb3NlL0NvbXBpbGVkTW9kaWZpZXIk"
                                        + "Q29tcGFuaW9uLmNsYXNzVVQFAAEAps4SUEsBAhQAFAAICAgAAAAhAN5V6VIIAQAAYgEAACwACQAA"
                                        + "AAAAAAAAAAAA6QQAAG1vYmkvcGFyY2htZW50L2NvbXBvc2UvQ29tcGlsZWRBZGFwdGVyLmNsYXNz"
                                        + "VVQFAAEAps4SUEsBAhQAFAAICAgAAAAhAFq/9uxwAQAAAQIAAC8ACQAAAAAAAAAAAAAAVAYAAG1v"
                                        + "YmkvcGFyY2htZW50L2NvbXBvc2UvQ29tcGlsZWRTaGVsZlN0b3JlLmNsYXNzVVQFAAEAps4SUEsB"
                                        + "AhQAFAAICAgAAAAhAC6PFwdwAwAA7wcAAC8ACQAAAAAAAAAAAAAAKggAAG1vYmkvcGFyY2htZW50"
                                        + "L2NvbXBvc2UvQ29tcG9zZUhvc3RTdHVic0t0LmNsYXNzVVQFAAEAps4SUEsBAhQAFAAICAgAAAAh"
                                        + "AH785dQ6AAAARgAAABsACQAAAAAAAAAAAAAAAAwAAE1FVEEtSU5GL21haW4ua290bGluX21vZHVs"
                                        + "ZVVUBQABAKbOElBLBQYAAAAABwAHAKICAACMDAAAAAA="));
}
