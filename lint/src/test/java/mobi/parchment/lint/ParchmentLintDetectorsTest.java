// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static com.android.tools.lint.checks.infrastructure.TestFiles.bytes;
import static com.android.tools.lint.checks.infrastructure.TestFiles.java;
import static com.android.tools.lint.checks.infrastructure.TestFiles.kotlin;
import static com.android.tools.lint.checks.infrastructure.TestFiles.manifest;
import static com.android.tools.lint.checks.infrastructure.TestFiles.xml;
import static com.android.tools.lint.checks.infrastructure.TestLintTask.lint;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.android.tools.lint.checks.infrastructure.TestFile;
import com.android.tools.lint.client.api.LintClient;
import com.android.tools.lint.detector.api.ApiKt;
import com.android.tools.lint.detector.api.Issue;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiCompiledElement;
import com.intellij.psi.PsiField;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

public final class ParchmentLintDetectorsTest {

    private static final TestFile COMPOSE_STUBS =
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

    private static final TestFile UI_STUBS =
            kotlin(
                    "package androidx.compose.ui\n"
                            + "interface Modifier { companion object : Modifier }\n");

    private static final TestFile LAYOUT_STUBS =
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

    private static final TestFile SHELF_STORE_STUB =
            java(
                    "package mobi.parchment.widget.adapterview;\n"
                            + "import android.widget.Adapter;\n"
                            + "public final class ShelfStateStore {\n"
                            + "    public <A extends Adapter> void bind(final long key,"
                            + " final Object shelf, final A adapter) {}\n"
                            + "}\n");

    private static final TestFile PARCHMENT_COMPOSE_STUBS =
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

    private static final TestFile PARCHMENT_NATIVE_STUBS =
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
                            + "    content: ParchmentPatternScope.() -> Unit = {},\n"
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

    private static final TestFile ADAPTER_STUBS =
            java("" + "package android.widget;\n" + "public interface Adapter {}\n");

    private static final TestFile BASE_ADAPTER_STUBS =
            java(
                    ""
                            + "package android.widget;\n"
                            + "public abstract class BaseAdapter implements Adapter {}\n");

    private static final TestFile PATTERN_ITEM_STUB =
            java(
                    "package mobi.parchment.widget.adapterview.gridpatternview;\n"
                        + "public final class GridPatternItemDefinition {\n"
                        + "    public GridPatternItemDefinition(int top, int left, int h, int w)"
                        + " {}\n"
                        + "}\n");

    private static final TestFile PATTERN_STUBS =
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

    private static final TestFile PATTERN_VIEW_STUBS =
            java(
                    "package mobi.parchment.widget.adapterview.gridpatternview;\n"
                            + "public final class GridPatternView {\n"
                            + "    public void addGridPatternGroupDefinition("
                            + "GridPatternGroupDefinition def) {}\n"
                            + "}\n");

    private static final TestFile PATTERN_LAYOUT_MANAGER_STUBS =
            java(
                    "package mobi.parchment.widget.adapterview.gridpatternview;\n"
                            + "import java.util.List;\n"
                            + "public final class GridPatternLayoutManager {\n"
                            + "    public void addGridPatternGroupDefinition("
                            + "GridPatternGroupDefinition def) {}\n"
                            + "}\n");

    private static final TestFile RV_PATTERN_LAYOUT_MANAGER_STUB =
            java(
                    "package mobi.parchment.widget.adapterview.gridpatternview;\n"
                            + "import java.util.List;\n"
                            + "public final class PatternLayoutManager {\n"
                            + "    public PatternLayoutManager(int orientation, int spacing,"
                            + " float ratio, List<GridPatternGroupDefinition> groups) {}\n"
                            + "}\n");

    private static final TestFile SECTION_LAYOUT_STUBS =
            java(
                    "package mobi.parchment.widget.adapterview.gridpatternview;\n"
                        + "public final class SectionLayout {\n"
                        + "    public static Object mosaic(GridPatternGroupDefinition... defs) {"
                        + " return null; }\n"
                        + "}\n");

    private static final TestFile ADPF_STUBS =
            java(
                    "package mobi.parchment.adpf;\n"
                            + "public final class AdpfWorkloadHintSink implements AutoCloseable {\n"
                            + "    public static AdpfWorkloadHintSink create() { return new"
                            + " AdpfWorkloadHintSink(); }\n"
                            + "    @Override public void close() {}\n"
                            + "}\n");

    // Pre-compiled Kotlin 2.2 JAR for mobi.parchment.compose.lazy.{ParchmentItemScope,
    // ParchmentPatternScope, LazyParchmentList} whose .class files expose JVM synthetic
    // parameter names (p0, p1, p2, ...) while Kotlin callers pass named or positional arguments.
    private static final TestFile COMPILED_LAZY_SCOPE_JAR =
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

    @Test
    public void registryExposesAllEightIssuesAndVendorMetadata() {
        LintClient.setClientName(LintClient.CLIENT_UNIT_TESTS);
        final ParchmentIssueRegistry registry = new ParchmentIssueRegistry();
        assertEquals(8, registry.getIssues().size());
        final Set<String> ids = new HashSet<String>();
        for (final Issue issue : registry.getIssues()) {
            ids.add(issue.getId());
        }
        assertTrue(ids.contains("ParchmentUnrememberedAdapter"));
        assertTrue(ids.contains("ParchmentUnrememberedState"));
        assertTrue(ids.contains("ParchmentConstantShelfId"));
        assertTrue(ids.contains("ParchmentMutatedPatternDefinition"));
        assertTrue(ids.contains("ParchmentUnclosedAdpfSink"));
        assertTrue(ids.contains("ParchmentDuplicateHostController"));
        assertTrue(ids.contains("ParchmentMissingStableKey"));
        assertTrue(ids.contains("ParchmentTvBlocksDescendants"));
        assertEquals(ApiKt.CURRENT_API, registry.getApi());
        assertNotNull(registry.getVendor());
        assertEquals("Parchment", registry.getVendor().getVendorName());
    }

    @Test
    public void compiledPsiElementsNeverInvokeTextOffsetOrNavigation() {
        final PsiClass owner =
                (PsiClass)
                        Proxy.newProxyInstance(
                                PsiClass.class.getClassLoader(),
                                new Class<?>[] {PsiClass.class, PsiCompiledElement.class},
                                new InvocationHandler() {
                                    @Override
                                    public Object invoke(
                                            final Object proxy,
                                            final Method method,
                                            final Object[] args) {
                                        final String name = method.getName();
                                        if ("getQualifiedName".equals(name)) {
                                            return "androidx.recyclerview.widget.RecyclerView.State";
                                        }
                                        if ("getName".equals(name)) {
                                            return "State";
                                        }
                                        if ("getTextOffset".equals(name)
                                                || "getTextRange".equals(name)
                                                || "getText".equals(name)
                                                || "getNavigationElement".equals(name)) {
                                            throw new AssertionError(
                                                    "Must not decompile compiled PSI via " + name);
                                        }
                                        return null;
                                    }
                                });
        final PsiField compiledField =
                (PsiField)
                        Proxy.newProxyInstance(
                                PsiField.class.getClassLoader(),
                                new Class<?>[] {PsiField.class, PsiCompiledElement.class},
                                new InvocationHandler() {
                                    @Override
                                    public Object invoke(
                                            final Object proxy,
                                            final Method method,
                                            final Object[] args) {
                                        final String name = method.getName();
                                        if ("getName".equals(name)) {
                                            return "mTargetPosition";
                                        }
                                        if ("getContainingClass".equals(name)) {
                                            return owner;
                                        }
                                        if ("getTextOffset".equals(name)
                                                || "getTextRange".equals(name)
                                                || "getText".equals(name)
                                                || "getNavigationElement".equals(name)) {
                                            throw new AssertionError(
                                                    "Must not decompile compiled PSI via " + name);
                                        }
                                        return null;
                                    }
                                });
        assertTrue(ParchmentLintSupport.isCompiledPsi(compiledField));
        assertEquals(-1, ParchmentLintSupport.elementOffset(compiledField));
        assertEquals(
                "compiled:androidx.recyclerview.widget.RecyclerView.State#mTargetPosition",
                ParchmentLintSupport.psiElementKey(compiledField, "mTargetPosition"));
    }

    @Test
    public void mutatedPatternDefinitionHandlesCompiledClasspathFieldAssignments() {
        lint().files(
                        PATTERN_ITEM_STUB,
                        PATTERN_STUBS,
                        PATTERN_VIEW_STUBS,
                        java(
                                "package sample;\n"
                                        + "import java.io.StreamTokenizer;\n"
                                        + "import mobi.parchment.widget.adapterview.gridpatternview"
                                        + ".GridPatternGroupDefinition;\n"
                                        + "import mobi.parchment.widget.adapterview.gridpatternview"
                                        + ".GridPatternItemDefinition;\n"
                                        + "import mobi.parchment.widget.adapterview.gridpatternview"
                                        + ".GridPatternView;\n"
                                        + "public final class CompiledFieldAssignment {\n"
                                        + "    public void configure(\n"
                                        + "            final GridPatternView view,\n"
                                        + "            final StreamTokenizer tokenizer) {\n"
                                        + "        tokenizer.nval = 1.0;\n"
                                        + "        final GridPatternItemDefinition item = new"
                                        + " GridPatternItemDefinition(0, 0, 1, 1);\n"
                                        + "        final GridPatternGroupDefinition group = new"
                                        + " GridPatternGroupDefinition();\n"
                                        + "        group.addGridPatternItemDefinition(item);\n"
                                        + "        view.addGridPatternGroupDefinition(group);\n"
                                        + "        tokenizer.nval = 2.0;\n"
                                        + "        tokenizer.sval = \"ok\";\n"
                                        + "    }\n"
                                        + "}\n"))
                .issues(ParchmentMutatedPatternDefinitionDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectClean();
    }

    @Test
    public void unrememberedAdapterFlagsPositionalAndNamedAllocationsInComposable() {
        lint().files(
                        ADAPTER_STUBS,
                        BASE_ADAPTER_STUBS,
                        COMPOSE_STUBS,
                        SHELF_STORE_STUB,
                        PARCHMENT_COMPOSE_STUBS,
                        kotlin(
                                "package sample\n"
                                        + "import android.widget.BaseAdapter\n"
                                        + "import androidx.compose.runtime.Composable\n"
                                        + "import mobi.parchment.compose.ParallaxLayers\n"
                                        + "import mobi.parchment.compose.ParchmentList\n"
                                        + "import mobi.parchment.compose.ParchmentParallax\n"
                                        + "import"
                                        + " mobi.parchment.widget.adapterview.ShelfStateStore\n"
                                        + "class DemoAdapter : BaseAdapter()\n"
                                        + "@Composable\n"
                                        + "fun BadScreen(store: ShelfStateStore) {\n"
                                        + "    val localAdapter = DemoAdapter()\n"
                                        + "    ParchmentList(1L, DemoAdapter(), store)\n"
                                        + "    ParchmentList(2L, localAdapter, store)\n"
                                        + "    ParchmentList(listId = 3L, adapter = DemoAdapter(),"
                                        + " state = store)\n"
                                        + "    ParchmentList(listId = 4L, adapter = localAdapter,"
                                        + " state = store)\n"
                                        + "    ParchmentParallax(pairId = 5L, layers ="
                                        + " ParallaxLayers(localAdapter, localAdapter), state ="
                                        + " store)\n"
                                        + "}\n"))
                .issues(ParchmentUnrememberedAdapterDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectWarningCount(5);
    }

    @Test
    public void unrememberedAdapterAllowsRememberedHoistedShadowedAndNonComposableLambdas() {
        lint().files(
                        ADAPTER_STUBS,
                        BASE_ADAPTER_STUBS,
                        COMPOSE_STUBS,
                        UI_STUBS,
                        LAYOUT_STUBS,
                        SHELF_STORE_STUB,
                        PARCHMENT_COMPOSE_STUBS,
                        kotlin(
                                "package sample\n"
                                    + "import android.widget.Adapter\n"
                                    + "import android.widget.BaseAdapter\n"
                                    + "import androidx.compose.foundation.layout.Button\n"
                                    + "import androidx.compose.runtime.Composable\n"
                                    + "import androidx.compose.runtime.DisposableEffect\n"
                                    + "import androidx.compose.runtime.LaunchedEffect\n"
                                    + "import androidx.compose.runtime.remember\n"
                                    + "import androidx.compose.runtime.rememberSaveable\n"
                                    + "import mobi.parchment.compose.ParchmentList\n"
                                    + "import mobi.parchment.widget.adapterview.ShelfStateStore\n"
                                    + "class DemoAdapter : BaseAdapter()\n"
                                    + "fun setContent(body: @Composable () -> Unit) {}\n"
                                    + "fun mountHost(store: ShelfStateStore) {\n"
                                    + "    val hoistedOutside = DemoAdapter()\n"
                                    + "    setContent { ParchmentList(3L, hoistedOutside, store)"
                                    + " }\n"
                                    + "}\n"
                                    + "@Composable\n"
                                    + "fun GoodScreen(hoisted: Adapter, store: ShelfStateStore,"
                                    + " flag: Boolean) {\n"
                                    + "    val adapter = remember { DemoAdapter() }\n"
                                    + "    val saved = rememberSaveable { DemoAdapter() }\n"
                                    + "    if (flag) {\n"
                                    + "        val adapter = DemoAdapter()\n"
                                    + "        adapter.hashCode()\n"
                                    + "    }\n"
                                    + "    LaunchedEffect(Unit) {\n"
                                    + "        val adapter = DemoAdapter()\n"
                                    + "        adapter.hashCode()\n"
                                    + "    }\n"
                                    + "    DisposableEffect(Unit) {\n"
                                    + "        val adapter = DemoAdapter()\n"
                                    + "        onDispose { adapter.hashCode() }\n"
                                    + "    }\n"
                                    + "    Button(onClick = {\n"
                                    + "        val adapter = DemoAdapter()\n"
                                    + "        adapter.hashCode()\n"
                                    + "    }) {\n"
                                    + "        ParchmentList(listId = 1L, adapter = adapter, state"
                                    + " = store)\n"
                                    + "    }\n"
                                    + "    ParchmentList(2L, saved, store)\n"
                                    + "    ParchmentList(4L, hoisted, store)\n"
                                    + "}\n"))
                .issues(ParchmentUnrememberedAdapterDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectClean();
    }

    @Test
    public void unrememberedStateFlagsDirectStatePatternAndControllerAllocations() {
        lint().files(
                        COMPOSE_STUBS,
                        UI_STUBS,
                        LAYOUT_STUBS,
                        SHELF_STORE_STUB,
                        PARCHMENT_COMPOSE_STUBS,
                        PARCHMENT_NATIVE_STUBS,
                        kotlin(
                                "package sample\n"
                                    + "import androidx.compose.foundation.layout.Column\n"
                                    + "import androidx.compose.runtime.Composable\n"
                                    + "import mobi.parchment.compose.ParchmentListController\n"
                                    + "import mobi.parchment.compose.lazy.ParchmentPattern\n"
                                    + "import mobi.parchment.compose.lazy.ParchmentSelectionState\n"
                                    + "import mobi.parchment.compose.lazy.ParchmentState\n"
                                    + "import mobi.parchment.compose.lazy.parchmentPattern\n"
                                    + "import mobi.parchment.widget.adapterview.ShelfStateStore\n"
                                    + "@Composable\n"
                                    + "fun BadStates() {\n"
                                    + "    val state = ParchmentState()\n"
                                    + "    val store = ShelfStateStore()\n"
                                    + "    val selection = ParchmentSelectionState()\n"
                                    + "    val controller = ParchmentListController(store)\n"
                                    + "    Column {\n"
                                    + "        val p1 = ParchmentPattern(emptyList())\n"
                                    + "        val p2 = ParchmentPattern.vertical(emptyList())\n"
                                    + "        val p3 = parchmentPattern {}\n"
                                    + "    }\n"
                                    + "}\n"))
                .issues(ParchmentUnrememberedStateDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectWarningCount(7);
    }

    @Test
    public void unrememberedStateAllowsRememberedHoistedAndNonComposableLambdas() {
        lint().files(
                        COMPOSE_STUBS,
                        UI_STUBS,
                        LAYOUT_STUBS,
                        SHELF_STORE_STUB,
                        PARCHMENT_COMPOSE_STUBS,
                        PARCHMENT_NATIVE_STUBS,
                        kotlin(
                                "package sample\n"
                                        + "import androidx.compose.foundation.layout.Button\n"
                                        + "import androidx.compose.runtime.Composable\n"
                                        + "import androidx.compose.runtime.DisposableEffect\n"
                                        + "import androidx.compose.runtime.LaunchedEffect\n"
                                        + "import androidx.compose.runtime.remember\n"
                                        + "import androidx.compose.runtime.rememberSaveable\n"
                                        + "import mobi.parchment.compose.ParchmentListController\n"
                                        + "import mobi.parchment.compose.lazy.ParchmentPattern\n"
                                        + "import"
                                        + " mobi.parchment.compose.lazy.ParchmentSelectionState\n"
                                        + "import mobi.parchment.compose.lazy.ParchmentState\n"
                                        + "import mobi.parchment.compose.lazy.parchmentPattern\n"
                                        + "import"
                                        + " mobi.parchment.widget.adapterview.ShelfStateStore\n"
                                        + "fun outsideHelper(): ParchmentState = ParchmentState()\n"
                                        + "@Composable\n"
                                        + "fun GoodStates(cache: MutableMap<Long,"
                                        + " ParchmentState>) {\n"
                                        + "    val state = rememberSaveable { ParchmentState() }\n"
                                        + "    val store = rememberSaveable { ShelfStateStore()"
                                        + " }\n"
                                        + "    val sel = remember { ParchmentSelectionState() }\n"
                                        + "    val ctrl = remember(store) {"
                                        + " ParchmentListController(store) }\n"
                                        + "    val pat = remember { parchmentPattern {} }\n"
                                        + "    val cached = cache.getOrPut(1L) { ParchmentState()"
                                        + " }\n"
                                        + "    LaunchedEffect(Unit) { ParchmentState() }\n"
                                        + "    DisposableEffect(Unit) {\n"
                                        + "        ShelfStateStore()\n"
                                        + "        onDispose {}\n"
                                        + "    }\n"
                                        + "    Button(onClick = { ParchmentPattern(emptyList()) })"
                                        + " {}\n"
                                        + "}\n"))
                .issues(ParchmentUnrememberedStateDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectClean();
    }

    @Test
    public void constantShelfIdFlagsLoopItemsPagersAndAdapterBindMethods() {
        lint().files(
                        ADAPTER_STUBS,
                        COMPOSE_STUBS,
                        UI_STUBS,
                        LAYOUT_STUBS,
                        SHELF_STORE_STUB,
                        PARCHMENT_COMPOSE_STUBS,
                        PARCHMENT_NATIVE_STUBS,
                        kotlin(
                                "package sample\n"
                                    + "import android.widget.Adapter\n"
                                    + "import androidx.compose.foundation.layout.HorizontalPager\n"
                                    + "import androidx.compose.foundation.layout.VerticalPager\n"
                                    + "import androidx.compose.runtime.Composable\n"
                                    + "import mobi.parchment.compose.ParchmentList\n"
                                    + "import mobi.parchment.compose.ParchmentShelf\n"
                                    + "import mobi.parchment.compose.lazy.LazyParchmentPager\n"
                                    + "import mobi.parchment.compose.lazy.ParchmentState\n"
                                    + "import mobi.parchment.widget.adapterview.ShelfStateStore\n"
                                    + "fun items(count: Int, body: (Int) -> Unit) {}\n"
                                    + "@Composable\n"
                                    + "fun BadLoops(adapter: Adapter, store: ShelfStateStore,"
                                    + " pagerState: ParchmentState) {\n"
                                    + "    for (i in 0..3) {\n"
                                    + "        ParchmentShelf(42L, adapter, store)\n"
                                    + "    }\n"
                                    + "    items(4) { _ ->\n"
                                    + "        ParchmentList(listId = 7L, adapter = adapter, state"
                                    + " = store)\n"
                                    + "    }\n"
                                    + "    HorizontalPager(3) { _ ->\n"
                                    + "        ParchmentShelf(9L, adapter, store)\n"
                                    + "    }\n"
                                    + "    VerticalPager(3) { _ ->\n"
                                    + "        ParchmentList(listId = 10L, adapter = adapter, state"
                                    + " = store)\n"
                                    + "    }\n"
                                    + "    LazyParchmentPager(pagerState) {\n"
                                    + "        items(3) { _ ->\n"
                                    + "            ParchmentShelf(11L, adapter, store)\n"
                                    + "        }\n"
                                    + "    }\n"
                                    + "}\n"),
                        java(
                                "package sample;\n"
                                        + "import android.widget.Adapter;\n"
                                        + "import mobi.parchment.widget.adapterview"
                                        + ".ShelfStateStore;\n"
                                        + "public final class BadViewBind {\n"
                                        + "    private final ShelfStateStore mStore = new"
                                        + " ShelfStateStore();\n"
                                        + "    public Object getView(int pos, Object shelf,"
                                        + " Adapter rowAdapter) {\n"
                                        + "        mStore.bind(1L, shelf, rowAdapter);\n"
                                        + "        return shelf;\n"
                                        + "    }\n"
                                        + "    public void onBindViewHolder(Object shelf,"
                                        + " Adapter rowAdapter, int pos) {\n"
                                        + "        mStore.bind(2L, shelf, rowAdapter);\n"
                                        + "    }\n"
                                        + "}\n"))
                .issues(ParchmentConstantShelfIdDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectErrorCount(7);
    }

    @Test
    public void constantShelfIdAllowsDynamicIdsTopLevelLiteralsAndNonIdOverloads() {
        lint().files(
                        ADAPTER_STUBS,
                        COMPOSE_STUBS,
                        UI_STUBS,
                        LAYOUT_STUBS,
                        SHELF_STORE_STUB,
                        PARCHMENT_COMPOSE_STUBS,
                        kotlin(
                                "package sample\n"
                                    + "import android.widget.Adapter\n"
                                    + "import androidx.compose.foundation.layout.HorizontalPager\n"
                                    + "import androidx.compose.runtime.Composable\n"
                                    + "import mobi.parchment.compose.ParchmentList\n"
                                    + "import mobi.parchment.compose.ParchmentShelf\n"
                                    + "import mobi.parchment.widget.adapterview.ShelfStateStore\n"
                                    + "fun items(count: Int, body: (Int) -> Unit) {}\n"
                                    + "@Composable\n"
                                    + "fun GoodLoops(adapter: Adapter, store: ShelfStateStore) {\n"
                                    + "    ParchmentList(1L, adapter, store)\n"
                                    + "    for (i in 0..3) {\n"
                                    + "        ParchmentShelf(i.toLong(), adapter, store)\n"
                                    + "    }\n"
                                    + "    items(4) { index ->\n"
                                    + "        ParchmentList(listId = index.toLong(), adapter ="
                                    + " adapter, state = store)\n"
                                    + "    }\n"
                                    + "    HorizontalPager(4) { page ->\n"
                                    + "        ParchmentShelf(page.toLong(), adapter, store)\n"
                                    + "        ParchmentList(adapter = adapter, listId ="
                                    + " page.toLong(), state = store)\n"
                                    + "    }\n"
                                    + "}\n"
                                    + "@Composable fun ParchmentShelf(maxItems: Int, adapter:"
                                    + " Adapter) {}\n"
                                    + "@Composable\n"
                                    + "fun GoodNonIdOverload(adapter: Adapter) {\n"
                                    + "    for (i in 0..3) {\n"
                                    + "        ParchmentShelf(42, adapter)\n"
                                    + "        ParchmentShelf(maxItems = 42, adapter = adapter)\n"
                                    + "    }\n"
                                    + "}\n"),
                        java(
                                "package sample;\n"
                                        + "import android.widget.Adapter;\n"
                                        + "import mobi.parchment.widget.adapterview"
                                        + ".ShelfStateStore;\n"
                                        + "public final class GoodViewBind {\n"
                                        + "    private final ShelfStateStore mStore = new"
                                        + " ShelfStateStore();\n"
                                        + "    public void setupOnce(Object shelf,"
                                        + " Adapter adapter) {\n"
                                        + "        mStore.bind(1L, shelf, adapter);\n"
                                        + "    }\n"
                                        + "    public Object getView(int pos, Object shelf,"
                                        + " Adapter rowAdapter) {\n"
                                        + "        mStore.bind(pos, shelf, rowAdapter);\n"
                                        + "        return shelf;\n"
                                        + "    }\n"
                                        + "    public void onBindViewHolder(Object shelf,"
                                        + " Adapter rowAdapter, long itemId) {\n"
                                        + "        mStore.bind(itemId, shelf, rowAdapter);\n"
                                        + "    }\n"
                                        + "}\n"))
                .issues(ParchmentConstantShelfIdDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectClean();
    }

    @Test
    public void mutatedPatternDefinitionFlagsRealMutatorAfterAllRegistrationSites() {
        lint().files(
                        PATTERN_ITEM_STUB,
                        PATTERN_STUBS,
                        PATTERN_VIEW_STUBS,
                        PATTERN_LAYOUT_MANAGER_STUBS,
                        RV_PATTERN_LAYOUT_MANAGER_STUB,
                        SECTION_LAYOUT_STUBS,
                        java(
                                "package sample;\n"
                                        + "import java.util.Arrays;\n"
                                        + "import java.util.Collections;\n"
                                        + "import java.util.List;\n"
                                        + "import mobi.parchment.widget.adapterview.gridpatternview"
                                        + ".GridPatternGroupDefinition;\n"
                                        + "import mobi.parchment.widget.adapterview.gridpatternview"
                                        + ".GridPatternItemDefinition;\n"
                                        + "import mobi.parchment.widget.adapterview.gridpatternview"
                                        + ".GridPatternLayoutManager;\n"
                                        + "import mobi.parchment.widget.adapterview.gridpatternview"
                                        + ".GridPatternView;\n"
                                        + "import mobi.parchment.widget.adapterview.gridpatternview"
                                        + ".PatternLayoutManager;\n"
                                        + "public final class BadJavaPattern {\n"
                                        + "    public void configure(\n"
                                        + "            final GridPatternView view,\n"
                                        + "            final GridPatternLayoutManager lm,\n"
                                        + "            final boolean flag) {\n"
                                        + "        final GridPatternItemDefinition item = new"
                                        + " GridPatternItemDefinition(0, 0, 1, 1);\n"
                                        + "        final GridPatternGroupDefinition g1 = new"
                                        + " GridPatternGroupDefinition();\n"
                                        + "        g1.addGridPatternItemDefinition(item);\n"
                                        + "        view.addGridPatternGroupDefinition(g1);\n"
                                        + "        g1.addGridPatternItemDefinition(item);\n"
                                        + "        final GridPatternGroupDefinition g2 = new"
                                        + " GridPatternGroupDefinition();\n"
                                        + "        lm.addGridPatternGroupDefinition(g2);\n"
                                        + "        if (flag) {\n"
                                        + "            g2.addGridPatternItemDefinition(item);\n"
                                        + "        }\n"
                                        + "        final GridPatternGroupDefinition g3 = new"
                                        + " GridPatternGroupDefinition();\n"
                                        + "        new PatternLayoutManager(1, 0, 1f,"
                                        + " Collections.singletonList(g3));\n"
                                        + "        g3.addGridPatternItemDefinition(item);\n"
                                        + "        final GridPatternGroupDefinition g4 = new"
                                        + " GridPatternGroupDefinition();\n"
                                        + "        new PatternLayoutManager(1, 0, 1f,"
                                        + " Arrays.asList(g4));\n"
                                        + "        g4.addGridPatternItemDefinition(item);\n"
                                        + "        final GridPatternGroupDefinition g5 = new"
                                        + " GridPatternGroupDefinition();\n"
                                        + "        new PatternLayoutManager(1, 0, 1f,"
                                        + " List.of(g5));\n"
                                        + "        g5.addGridPatternItemDefinition(item);\n"
                                        + "    }\n"
                                        + "}\n"),
                        kotlin(
                                "package sample\n"
                                        + "import mobi.parchment.widget.adapterview.gridpatternview"
                                        + ".GridPatternGroupDefinition\n"
                                        + "import mobi.parchment.widget.adapterview.gridpatternview"
                                        + ".GridPatternItemDefinition\n"
                                        + "import mobi.parchment.widget.adapterview.gridpatternview"
                                        + ".PatternLayoutManager\n"
                                        + "import mobi.parchment.widget.adapterview.gridpatternview"
                                        + ".SectionLayout\n"
                                        + "fun badKotlinPattern() {\n"
                                        + "    val item = GridPatternItemDefinition(0, 0, 1, 1)\n"
                                        + "    val g1 = GridPatternGroupDefinition()\n"
                                        + "    SectionLayout.mosaic(g1)\n"
                                        + "    g1.addGridPatternItemDefinition(item)\n"
                                        + "    val g2 = GridPatternGroupDefinition()\n"
                                        + "    PatternLayoutManager(1, 0, 1f, listOf(g2))\n"
                                        + "    g2.addGridPatternItemDefinition(item)\n"
                                        + "    val g3 = GridPatternGroupDefinition()\n"
                                        + "    PatternLayoutManager(1, 0, 1f, mutableListOf(g3))\n"
                                        + "    g3.addGridPatternItemDefinition(item)\n"
                                        + "}\n"))
                .issues(ParchmentMutatedPatternDefinitionDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectWarningCount(8);
    }

    @Test
    public void mutatedPatternDefinitionAllowsBeforeRegistrationReassignmentAndExclusiveBranches() {
        lint().files(
                        PATTERN_ITEM_STUB,
                        PATTERN_STUBS,
                        PATTERN_VIEW_STUBS,
                        SECTION_LAYOUT_STUBS,
                        java(
                                "package sample;\n"
                                    + "import"
                                    + " mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;\n"
                                    + "import"
                                    + " mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;\n"
                                    + "import"
                                    + " mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;\n"
                                    + "public final class GoodJavaPattern {\n"
                                    + "    public void configure(final GridPatternView view, final"
                                    + " boolean flag) {\n"
                                    + "        final GridPatternItemDefinition item = new"
                                    + " GridPatternItemDefinition(0, 0, 1, 1);\n"
                                    + "        GridPatternGroupDefinition group = new"
                                    + " GridPatternGroupDefinition();\n"
                                    + "        group.addGridPatternItemDefinition(item);\n"
                                    + "        view.addGridPatternGroupDefinition(group);\n"
                                    + "        group = new GridPatternGroupDefinition();\n"
                                    + "        group.addGridPatternItemDefinition(item);\n"
                                    + "        final GridPatternGroupDefinition branched = new"
                                    + " GridPatternGroupDefinition();\n"
                                    + "        if (flag) {\n"
                                    + "            view.addGridPatternGroupDefinition(branched);\n"
                                    + "        } else {\n"
                                    + "            branched.addGridPatternItemDefinition(item);\n"
                                    + "        }\n"
                                    + "    }\n"
                                    + "}\n"),
                        kotlin(
                                "package sample\n"
                                    + "import"
                                    + " mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition\n"
                                    + "import"
                                    + " mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition\n"
                                    + "import"
                                    + " mobi.parchment.widget.adapterview.gridpatternview.SectionLayout\n"
                                    + "fun goodWhenBranches(mode: Int) {\n"
                                    + "    val item = GridPatternItemDefinition(0, 0, 1, 1)\n"
                                    + "    val group = GridPatternGroupDefinition()\n"
                                    + "    when (mode) {\n"
                                    + "        0 -> SectionLayout.mosaic(group)\n"
                                    + "        else -> group.addGridPatternItemDefinition(item)\n"
                                    + "    }\n"
                                    + "}\n"
                                    + "class UnrelatedBuilder {\n"
                                    + "    fun addGridPatternItemDefinition(x: Any) {}\n"
                                    + "}\n"
                                    + "fun registerOther(x: Any) {}\n"
                                    + "fun addGridPatternGroupDefinition(x: Any) {}\n"
                                    + "fun goodUnrelatedReceiver() {\n"
                                    + "    val other = UnrelatedBuilder()\n"
                                    + "    addGridPatternGroupDefinition(other)\n"
                                    + "    other.addGridPatternItemDefinition(Unit)\n"
                                    + "}\n"))
                .issues(ParchmentMutatedPatternDefinitionDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectClean();
    }

    @Test
    public void unclosedAdpfSinkFlagsLeaksAcrossFieldsInlineCallsUnrelatedTryAndSuffixNames() {
        lint().files(
                        ADPF_STUBS,
                        COMPOSE_STUBS,
                        java(
                                "package sample;\n"
                                    + "import mobi.parchment.adpf.AdpfWorkloadHintSink;\n"
                                    + "public final class BadAdpfJava {\n"
                                    + "    private AdpfWorkloadHintSink mSink;\n"
                                    + "    public void attach() {\n"
                                    + "        mSink = AdpfWorkloadHintSink.create();\n"
                                    + "    }\n"
                                    + "    public void inlineLeak(final AutoCloseable other) {\n"
                                    + "        consume(AdpfWorkloadHintSink.create());\n"
                                    + "        try { other.close(); } catch (Exception e) {}\n"
                                    + "    }\n"
                                    + "    public void unrelatedTry(final AutoCloseable other)"
                                    + " throws Exception {\n"
                                    + "        try (AutoCloseable res = other) {\n"
                                    + "            final AdpfWorkloadHintSink leaked ="
                                    + " AdpfWorkloadHintSink.create();\n"
                                    + "            consume(leaked);\n"
                                    + "        }\n"
                                    + "    }\n"
                                    + "    public void suffixNameTrap(final AdpfWorkloadHintSink"
                                    + " mySink) {\n"
                                    + "        final AdpfWorkloadHintSink sink ="
                                    + " AdpfWorkloadHintSink.create();\n"
                                    + "        mySink.close();\n"
                                    + "        consume(sink);\n"
                                    + "    }\n"
                                    + "    private void consume(final Object obj) {}\n"
                                    + "}\n"),
                        kotlin(
                                "package sample\n"
                                    + "import androidx.compose.runtime.Composable\n"
                                    + "import androidx.compose.runtime.remember\n"
                                    + "import mobi.parchment.adpf.AdpfWorkloadHintSink\n"
                                    + "class UnclosedProperty {\n"
                                    + "    private val sink = AdpfWorkloadHintSink.create()\n"
                                    + "}\n"
                                    + "@Composable\n"
                                    + "fun BadAdpfKotlin() {\n"
                                    + "    val sink = remember { AdpfWorkloadHintSink.create() }\n"
                                    + "}\n"
                                    + "fun unrelatedUse(other: AutoCloseable) {\n"
                                    + "    other.use {\n"
                                    + "        val leaked = AdpfWorkloadHintSink.create()\n"
                                    + "        leaked.hashCode()\n"
                                    + "    }\n"
                                    + "}\n"))
                .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectWarningCount(7)
                .expectContains("AdpfWorkloadHintSink.create() should be paired with close()");
    }

    @Test
    public void unclosedAdpfSinkAllowsProperLifecyclePropertiesUseReturnsAndDisposableEffect() {
        lint().files(
                        ADPF_STUBS,
                        COMPOSE_STUBS,
                        java(
                                "package sample;\n"
                                        + "import mobi.parchment.adpf.AdpfWorkloadHintSink;\n"
                                        + "public final class GoodAdpfJava {\n"
                                        + "    private final AdpfWorkloadHintSink mInitSink ="
                                        + " AdpfWorkloadHintSink.create();\n"
                                        + "    private AdpfWorkloadHintSink mSink;\n"
                                        + "    public void attach() {\n"
                                        + "        mSink = AdpfWorkloadHintSink.create();\n"
                                        + "    }\n"
                                        + "    public void detach() {\n"
                                        + "        mInitSink.close();\n"
                                        + "        if (mSink != null) { mSink.close(); }\n"
                                        + "    }\n"
                                        + "    public void scoped() {\n"
                                        + "        try (AdpfWorkloadHintSink temp ="
                                        + " AdpfWorkloadHintSink.create()) {}\n"
                                        + "    }\n"
                                        + "    public AdpfWorkloadHintSink createDirect() {\n"
                                        + "        return AdpfWorkloadHintSink.create();\n"
                                        + "    }\n"
                                        + "    public AdpfWorkloadHintSink createViaLocal() {\n"
                                        + "        final AdpfWorkloadHintSink sink ="
                                        + " AdpfWorkloadHintSink.create();\n"
                                        + "        return sink;\n"
                                        + "    }\n"
                                        + "}\n"),
                        kotlin(
                                "package sample\n"
                                    + "import androidx.compose.runtime.Composable\n"
                                    + "import androidx.compose.runtime.DisposableEffect\n"
                                    + "import androidx.compose.runtime.remember\n"
                                    + "import mobi.parchment.adpf.AdpfWorkloadHintSink\n"
                                    + "class PropertyInitOwner {\n"
                                    + "    private val sink = AdpfWorkloadHintSink.create()\n"
                                    + "    fun onDestroy() {\n"
                                    + "        sink.close()\n"
                                    + "    }\n"
                                    + "}\n"
                                    + "class VarPropertyOwner {\n"
                                    + "    private var sink: AdpfWorkloadHintSink? = null\n"
                                    + "    fun onStart() {\n"
                                    + "        sink = AdpfWorkloadHintSink.create()\n"
                                    + "    }\n"
                                    + "    fun onStop() {\n"
                                    + "        sink?.close()\n"
                                    + "    }\n"
                                    + "}\n"
                                    + "fun makeLocalReturn(): AdpfWorkloadHintSink {\n"
                                    + "    val sink = AdpfWorkloadHintSink.create()\n"
                                    + "    return sink\n"
                                    + "}\n"
                                    + "fun directUse() {\n"
                                    + "    AdpfWorkloadHintSink.create().use { it.hashCode() }\n"
                                    + "    val local = AdpfWorkloadHintSink.create()\n"
                                    + "    local.use { it.hashCode() }\n"
                                    + "}\n"
                                    + "@Composable\n"
                                    + "fun GoodAdpfKotlin() {\n"
                                    + "    val sink = remember { AdpfWorkloadHintSink.create() }\n"
                                    + "    DisposableEffect(sink) { onDispose { sink.close() } }\n"
                                    + "}\n"))
                .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectClean();
    }

    @Test
    public void
            duplicateHostControllerFlagsSharedControllerAcrossComposableContainersAndBranches() {
        lint().files(
                        ADAPTER_STUBS,
                        COMPOSE_STUBS,
                        UI_STUBS,
                        LAYOUT_STUBS,
                        SHELF_STORE_STUB,
                        PARCHMENT_COMPOSE_STUBS,
                        PARCHMENT_NATIVE_STUBS,
                        kotlin(
                                "package sample\n"
                                        + "import android.widget.Adapter\n"
                                        + "import androidx.compose.foundation.layout.Box\n"
                                        + "import"
                                        + " androidx.compose.foundation.layout.BoxWithConstraints\n"
                                        + "import androidx.compose.foundation.layout.Card\n"
                                        + "import androidx.compose.foundation.layout.Column\n"
                                        + "import androidx.compose.foundation.layout.Scaffold\n"
                                        + "import androidx.compose.foundation.layout.Surface\n"
                                        + "import androidx.compose.runtime.Composable\n"
                                        + "import"
                                        + " androidx.compose.runtime.CompositionLocalProvider\n"
                                        + "import mobi.parchment.compose.ParchmentList\n"
                                        + "import mobi.parchment.compose.ParchmentListController\n"
                                        + "import mobi.parchment.compose.lazy.LazyParchmentGrid\n"
                                        + "import mobi.parchment.compose.lazy.LazyParchmentList\n"
                                        + "import mobi.parchment.compose.lazy.ParchmentState\n"
                                        + "@Composable\n"
                                        + "fun CustomPane(content: @Composable () -> Unit) {"
                                        + " content() }\n"
                                        + "@Composable\n"
                                        + "fun BadSharing(\n"
                                        + "    adapter: Adapter,\n"
                                        + "    c1: ParchmentListController,\n"
                                        + "    c2: ParchmentListController,\n"
                                        + "    c3: ParchmentListController,\n"
                                        + "    state: ParchmentState,\n"
                                        + "    show: Boolean,\n"
                                        + ") {\n"
                                        + "    Column {\n"
                                        + "        Surface { ParchmentList(1L, adapter, c1) }\n"
                                        + "        Card { CustomPane { ParchmentList(2L, adapter,"
                                        + " c1) } }\n"
                                        + "        Scaffold {\n"
                                        + "            CompositionLocalProvider(Unit) {\n"
                                        + "                BoxWithConstraints {\n"
                                        + "                    ParchmentList(3L, adapter, c2)\n"
                                        + "                }\n"
                                        + "            }\n"
                                        + "            Box { ParchmentList(4L, adapter, c2) }\n"
                                        + "        }\n"
                                        + "        ParchmentList(5L, adapter, c3)\n"
                                        + "        if (show) {\n"
                                        + "            ParchmentList(6L, adapter, c3)\n"
                                        + "        }\n"
                                        + "        LazyParchmentList(state = state)\n"
                                        + "        LazyParchmentGrid(state = state)\n"
                                        + "    }\n"
                                        + "}\n"))
                .issues(ParchmentDuplicateHostControllerDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectErrorCount(4);
    }

    @Test
    public void
            duplicateHostControllerAllowsDistinctExclusiveBranchesShelfStoreAndAdapterNamedController() {
        lint().files(
                        ADAPTER_STUBS,
                        BASE_ADAPTER_STUBS,
                        COMPOSE_STUBS,
                        UI_STUBS,
                        LAYOUT_STUBS,
                        SHELF_STORE_STUB,
                        PARCHMENT_COMPOSE_STUBS,
                        PARCHMENT_NATIVE_STUBS,
                        kotlin(
                                "package sample\n"
                                        + "import android.widget.BaseAdapter\n"
                                        + "import androidx.compose.foundation.layout.Column\n"
                                        + "import androidx.compose.runtime.Composable\n"
                                        + "import mobi.parchment.compose.ParchmentList\n"
                                        + "import mobi.parchment.compose.ParchmentListController\n"
                                        + "import mobi.parchment.compose.lazy.LazyParchmentGrid\n"
                                        + "import mobi.parchment.compose.lazy.LazyParchmentList\n"
                                        + "import mobi.parchment.compose.lazy.ParchmentState\n"
                                        + "import"
                                        + " mobi.parchment.widget.adapterview.ShelfStateStore\n"
                                        + "class FeedController : BaseAdapter()\n"
                                        + "@Composable\n"
                                        + "fun GoodSharing(\n"
                                        + "    feedController: FeedController,\n"
                                        + "    store: ShelfStateStore,\n"
                                        + "    first: ParchmentListController,\n"
                                        + "    second: ParchmentListController,\n"
                                        + "    state: ParchmentState,\n"
                                        + "    asGrid: Boolean,\n"
                                        + ") {\n"
                                        + "    Column {\n"
                                        + "        ParchmentList(1L, feedController, store)\n"
                                        + "        ParchmentList(2L, feedController, store)\n"
                                        + "        ParchmentList(3L, feedController, first)\n"
                                        + "        ParchmentList(4L, feedController, second)\n"
                                        + "        if (asGrid) {\n"
                                        + "            LazyParchmentGrid(state = state)\n"
                                        + "        } else {\n"
                                        + "            LazyParchmentList(state = state)\n"
                                        + "        }\n"
                                        + "    }\n"
                                        + "}\n"
                                        + "fun setContent(body: @Composable () -> Unit) {}\n"
                                        + "fun goodSequentialCompositions(state: ParchmentState)"
                                        + " {\n"
                                        + "    setContent { LazyParchmentList(state = state) }\n"
                                        + "    setContent { LazyParchmentGrid(state = state) }\n"
                                        + "}\n"))
                .issues(ParchmentDuplicateHostControllerDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectClean();
    }

    @Test
    public void missingStableKeyFlagsAnimateItemWithoutKeyInLazyParchmentScopes() {
        lint().files(
                        COMPOSE_STUBS,
                        UI_STUBS,
                        LAYOUT_STUBS,
                        PARCHMENT_NATIVE_STUBS,
                        kotlin(
                                "package sample\n"
                                    + "import androidx.compose.foundation.layout.Box\n"
                                    + "import androidx.compose.runtime.Composable\n"
                                    + "import androidx.compose.ui.Modifier\n"
                                    + "import mobi.parchment.compose.lazy.LazyParchmentGrid\n"
                                    + "import mobi.parchment.compose.lazy.LazyParchmentList\n"
                                    + "import mobi.parchment.compose.lazy.LazyParchmentPattern\n"
                                    + "import mobi.parchment.compose.lazy.ParchmentPattern\n"
                                    + "import mobi.parchment.compose.lazy.ParchmentState\n"
                                    + "import mobi.parchment.compose.lazy.items\n"
                                    + "import mobi.parchment.compose.lazy.itemsIndexed\n"
                                    + "@Composable\n"
                                    + "fun BadAnimatedLists(\n"
                                    + "    s1: ParchmentState,\n"
                                    + "    s2: ParchmentState,\n"
                                    + "    s3: ParchmentState,\n"
                                    + "    s4: ParchmentState,\n"
                                    + "    pattern: ParchmentPattern,\n"
                                    + "    entries: List<Long>,\n"
                                    + ") {\n"
                                    + "    LazyParchmentList(state = s1) {\n"
                                    + "        items(10) { _ ->\n"
                                    + "            Box(Modifier.animateItem())\n"
                                    + "        }\n"
                                    + "    }\n"
                                    + "    LazyParchmentPattern(pattern = pattern, state = s2) {\n"
                                    + "        items(entries) { _ ->\n"
                                    + "            Box(Modifier.animateItem())\n"
                                    + "        }\n"
                                    + "    }\n"
                                    + "    LazyParchmentGrid(state = s3) {\n"
                                    + "        itemsIndexed(entries) { _, _ ->\n"
                                    + "            Box(Modifier.animateItem())\n"
                                    + "        }\n"
                                    + "    }\n"
                                    + "    LazyParchmentList(state = s4) {\n"
                                    + "        items(count = 10, key = null) { _ ->\n"
                                    + "            Box(Modifier.animateItem())\n"
                                    + "        }\n"
                                    + "    }\n"
                                    + "}\n"))
                .issues(ParchmentMissingStableKeyDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectWarningCount(4);
    }

    @Test
    public void missingStableKeyAllowsKeyedItemsStaticItemsAndNestedKeyedChildren() {
        lint().files(
                        COMPOSE_STUBS,
                        UI_STUBS,
                        LAYOUT_STUBS,
                        PARCHMENT_NATIVE_STUBS,
                        kotlin(
                                "package sample\n"
                                    + "import androidx.compose.foundation.layout.Box\n"
                                    + "import androidx.compose.runtime.Composable\n"
                                    + "import androidx.compose.ui.Modifier\n"
                                    + "import mobi.parchment.compose.lazy.LazyParchmentGrid\n"
                                    + "import mobi.parchment.compose.lazy.LazyParchmentList\n"
                                    + "import mobi.parchment.compose.lazy.LazyParchmentPattern\n"
                                    + "import mobi.parchment.compose.lazy.LazyParchmentShelf\n"
                                    + "import mobi.parchment.compose.lazy.ParchmentPattern\n"
                                    + "import mobi.parchment.compose.lazy.ParchmentState\n"
                                    + "import mobi.parchment.compose.lazy.items\n"
                                    + "import mobi.parchment.compose.lazy.itemsIndexed\n"
                                    + "@Composable\n"
                                    + "fun GoodAnimatedLists(\n"
                                    + "    s1: ParchmentState,\n"
                                    + "    s2: ParchmentState,\n"
                                    + "    s3: ParchmentState,\n"
                                    + "    s4: ParchmentState,\n"
                                    + "    nested: ParchmentState,\n"
                                    + "    pattern: ParchmentPattern,\n"
                                    + "    entries: List<Long>,\n"
                                    + ") {\n"
                                    + "    LazyParchmentList(state = s1) {\n"
                                    + "        items(count = 10, key = { it.toLong() }) { _ ->\n"
                                    + "            Box(Modifier.animateItem())\n"
                                    + "        }\n"
                                    + "    }\n"
                                    + "    LazyParchmentPattern(pattern = pattern, state = s2) {\n"
                                    + "        items(entries, key = { it }) { _ ->\n"
                                    + "            Box(Modifier.animateItem())\n"
                                    + "        }\n"
                                    + "    }\n"
                                    + "    LazyParchmentGrid(state = s3) {\n"
                                    + "        itemsIndexed(entries, key = { _, id -> id }) { _, _"
                                    + " ->\n"
                                    + "            Box(Modifier.animateItem())\n"
                                    + "        }\n"
                                    + "    }\n"
                                    + "    LazyParchmentList(state = s4) {\n"
                                    + "        items(10) { _ ->\n"
                                    + "            Box(Modifier)\n"
                                    + "            LazyParchmentShelf(state = nested) {\n"
                                    + "                items(entries, key = { it }) { _ ->\n"
                                    + "                    Box(Modifier.animateItem())\n"
                                    + "                }\n"
                                    + "            }\n"
                                    + "        }\n"
                                    + "    }\n"
                                    + "}\n"))
                .issues(ParchmentMissingStableKeyDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectClean();
    }

    @Test
    public void missingStableKeyHandlesCompiledKotlinJarNamedAndPositionalKeys() {
        lint().files(
                        COMPILED_LAZY_SCOPE_JAR,
                        kotlin(
                                "package sample\n"
                                        + "import mobi.parchment.compose.lazy.LazyParchmentList\n"
                                        + "import mobi.parchment.compose.lazy.items\n"
                                        + "fun compiledJarUsage(entries: List<Long>) {\n"
                                        + "    LazyParchmentList {\n"
                                        + "        items(count = entries.size, key = { entries[it]"
                                        + " }) { _ ->\n"
                                        + "            Unit.animateItem()\n"
                                        + "        }\n"
                                        + "        items(entries, key = { it }) { _ ->\n"
                                        + "            Unit.animateItem()\n"
                                        + "        }\n"
                                        + "        items(entries.size, { entries[it] }) { _ ->\n"
                                        + "            Unit.animateItem()\n"
                                        + "        }\n"
                                        + "        items(entries, { it }) { _ ->\n"
                                        + "            Unit.animateItem()\n"
                                        + "        }\n"
                                        + "        items(count = entries.size) { _ ->\n"
                                        + "            Unit.animateItem()\n"
                                        + "        }\n"
                                        + "        items(count = entries.size, key = null) { _ ->\n"
                                        + "            Unit.animateItem()\n"
                                        + "        }\n"
                                        + "        items(entries) { _ ->\n"
                                        + "            Unit.animateItem()\n"
                                        + "        }\n"
                                        + "        items(count = entries.size, contentType = {"
                                        + " \"card\" }) { _ ->\n"
                                        + "            Unit.animateItem()\n"
                                        + "        }\n"
                                        + "    }\n"
                                        + "}\n"))
                .issues(ParchmentMissingStableKeyDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectWarningCount(4);
    }

    @Test
    public void unrememberedStateFlagsAllComposeNativeStatesTrackersControllersAndContainers() {
        lint().files(
                        COMPOSE_STUBS,
                        UI_STUBS,
                        LAYOUT_STUBS,
                        PARCHMENT_NATIVE_STUBS,
                        kotlin(
                                "package sample\n"
                                    + "import androidx.compose.runtime.Composable\n"
                                    + "import androidx.compose.runtime.remember\n"
                                    + "import mobi.parchment.compose.lazy.ParchmentAccordionState\n"
                                    + "import"
                                    + " mobi.parchment.compose.lazy.ParchmentAutoPlayController\n"
                                    + "import"
                                    + " mobi.parchment.compose.lazy.ParchmentBackReturnState\n"
                                    + "import mobi.parchment.compose.lazy.ParchmentCardDeckState\n"
                                    + "import"
                                    + " mobi.parchment.compose.lazy.ParchmentChromeScrollState\n"
                                    + "import"
                                    + " mobi.parchment.compose.lazy.ParchmentCrossCollectionDragState\n"
                                    + "import mobi.parchment.compose.lazy.ParchmentDepthBackdrop\n"
                                    + "import mobi.parchment.compose.lazy.ParchmentDragHost\n"
                                    + "import"
                                    + " mobi.parchment.compose.lazy.ParchmentHapticDetentController\n"
                                    + "import"
                                    + " mobi.parchment.compose.lazy.ParchmentItemGestureState\n"
                                    + "import mobi.parchment.compose.lazy.ParchmentMorphContainer\n"
                                    + "import mobi.parchment.compose.lazy.ParchmentPinchZoomState\n"
                                    + "import"
                                    + " mobi.parchment.compose.lazy.ParchmentPlaybackFocusState\n"
                                    + "import"
                                    + " mobi.parchment.compose.lazy.ParchmentViewabilityTracker\n"
                                    + "@Composable\n"
                                    + "fun BadComposeNativeStates() {\n"
                                    + "    val deck = ParchmentCardDeckState()\n"
                                    + "    val accordion = ParchmentAccordionState()\n"
                                    + "    val backReturn = ParchmentBackReturnState()\n"
                                    + "    val chrome = ParchmentChromeScrollState()\n"
                                    + "    val drag = ParchmentCrossCollectionDragState()\n"
                                    + "    ParchmentMorphContainer {\n"
                                    + "        val gesture = ParchmentItemGestureState()\n"
                                    + "        val zoom = ParchmentPinchZoomState()\n"
                                    + "    }\n"
                                    + "    ParchmentDepthBackdrop {\n"
                                    + "        val playback = ParchmentPlaybackFocusState()\n"
                                    + "        val viewability = ParchmentViewabilityTracker()\n"
                                    + "    }\n"
                                    + "    ParchmentDragHost {\n"
                                    + "        val autoPlay = ParchmentAutoPlayController()\n"
                                    + "        val haptic = ParchmentHapticDetentController()\n"
                                    + "    }\n"
                                    + "}\n"
                                    + "@Composable\n"
                                    + "fun GoodComposeNativeStates() {\n"
                                    + "    val deck = remember { ParchmentCardDeckState() }\n"
                                    + "    val accordion = remember { ParchmentAccordionState() }\n"
                                    + "    val backReturn = remember { ParchmentBackReturnState()"
                                    + " }\n"
                                    + "    val chrome = remember { ParchmentChromeScrollState() }\n"
                                    + "    val drag = remember {"
                                    + " ParchmentCrossCollectionDragState() }\n"
                                    + "    val gesture = remember { ParchmentItemGestureState() }\n"
                                    + "    val zoom = remember { ParchmentPinchZoomState() }\n"
                                    + "    val playback = remember { ParchmentPlaybackFocusState()"
                                    + " }\n"
                                    + "    val viewability = remember {"
                                    + " ParchmentViewabilityTracker() }\n"
                                    + "    val autoPlay = remember { ParchmentAutoPlayController()"
                                    + " }\n"
                                    + "    val haptic = remember {"
                                    + " ParchmentHapticDetentController() }\n"
                                    + "}\n"))
                .issues(ParchmentUnrememberedStateDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectWarningCount(11);
    }

    @Test
    public void duplicateHostControllerCoversLazyParchmentCardDeckAndNewContainers() {
        lint().files(
                        COMPOSE_STUBS,
                        UI_STUBS,
                        LAYOUT_STUBS,
                        PARCHMENT_NATIVE_STUBS,
                        kotlin(
                                "package sample\n"
                                    + "import androidx.compose.runtime.Composable\n"
                                    + "import mobi.parchment.compose.lazy.LazyParchmentCardDeck\n"
                                    + "import mobi.parchment.compose.lazy.ParchmentCardDeckState\n"
                                    + "import mobi.parchment.compose.lazy.ParchmentDepthBackdrop\n"
                                    + "import mobi.parchment.compose.lazy.ParchmentDragHost\n"
                                    + "import mobi.parchment.compose.lazy.ParchmentMorphContainer\n"
                                    + "@Composable\n"
                                    + "fun BadDeckSharing(deck: ParchmentCardDeckState) {\n"
                                    + "    ParchmentMorphContainer {\n"
                                    + "        ParchmentDepthBackdrop {\n"
                                    + "            LazyParchmentCardDeck(state = deck)\n"
                                    + "        }\n"
                                    + "        ParchmentDragHost {\n"
                                    + "            LazyParchmentCardDeck(state = deck)\n"
                                    + "        }\n"
                                    + "    }\n"
                                    + "}\n"
                                    + "@Composable\n"
                                    + "fun GoodDeckBranches(deck: ParchmentCardDeckState, flip:"
                                    + " Boolean) {\n"
                                    + "    if (flip) {\n"
                                    + "        LazyParchmentCardDeck(state = deck)\n"
                                    + "    } else {\n"
                                    + "        LazyParchmentCardDeck(state = deck)\n"
                                    + "    }\n"
                                    + "}\n"))
                .issues(ParchmentDuplicateHostControllerDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectErrorCount(1);
    }

    @Test
    public void missingStableKeyRespectsLazyParchmentCardDeckBoundary() {
        lint().files(
                        COMPOSE_STUBS,
                        UI_STUBS,
                        LAYOUT_STUBS,
                        PARCHMENT_NATIVE_STUBS,
                        kotlin(
                                "package sample\n"
                                    + "import androidx.compose.foundation.layout.Box\n"
                                    + "import androidx.compose.runtime.Composable\n"
                                    + "import androidx.compose.ui.Modifier\n"
                                    + "import mobi.parchment.compose.lazy.LazyParchmentCardDeck\n"
                                    + "import mobi.parchment.compose.lazy.LazyParchmentList\n"
                                    + "import mobi.parchment.compose.lazy.ParchmentCardDeckState\n"
                                    + "import mobi.parchment.compose.lazy.ParchmentState\n"
                                    + "@Composable\n"
                                    + "fun NestedCardDeckBoundary(\n"
                                    + "    listState: ParchmentState,\n"
                                    + "    deckState: ParchmentCardDeckState,\n"
                                    + ") {\n"
                                    + "    LazyParchmentList(state = listState) {\n"
                                    + "        items(5) { _ ->\n"
                                    + "            LazyParchmentCardDeck(state = deckState) {\n"
                                    + "                items(count = 3, key = { it.toLong() }) { _"
                                    + " ->\n"
                                    + "                    Box(Modifier.animateItem())\n"
                                    + "                }\n"
                                    + "            }\n"
                                    + "        }\n"
                                    + "    }\n"
                                    + "}\n"))
                .issues(ParchmentMissingStableKeyDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectClean();
    }

    @Test
    public void unclosedAdpfSinkHandlesByLazyDelegatesAndAlsoApplyScopeCalls() {
        lint().files(
                        ADPF_STUBS,
                        COMPOSE_STUBS,
                        kotlin(
                                "package sample\n"
                                    + "import androidx.compose.runtime.Composable\n"
                                    + "import androidx.compose.runtime.DisposableEffect\n"
                                    + "import androidx.compose.runtime.remember\n"
                                    + "import mobi.parchment.adpf.AdpfWorkloadHintSink\n"
                                    + "class GoodLazyDelegateOwner {\n"
                                    + "    private val sink by lazy { AdpfWorkloadHintSink.create()"
                                    + " }\n"
                                    + "    private val configured by lazy {\n"
                                    + "        AdpfWorkloadHintSink.create().also { it.hashCode()"
                                    + " }\n"
                                    + "    }\n"
                                    + "    fun onDestroy() {\n"
                                    + "        sink.close()\n"
                                    + "        configured.close()\n"
                                    + "    }\n"
                                    + "}\n"
                                    + "class GoodScopeCallOwner {\n"
                                    + "    private val sinkField ="
                                    + " AdpfWorkloadHintSink.create().apply { hashCode() }\n"
                                    + "    private var assignedField: AdpfWorkloadHintSink? ="
                                    + " null\n"
                                    + "    fun attach() {\n"
                                    + "        assignedField = AdpfWorkloadHintSink.create().also {"
                                    + " it.hashCode() }.apply { hashCode() }\n"
                                    + "    }\n"
                                    + "    fun detach() {\n"
                                    + "        sinkField.close()\n"
                                    + "        assignedField?.close()\n"
                                    + "    }\n"
                                    + "}\n"
                                    + "fun goodLocalAndReturnAndUse(): AdpfWorkloadHintSink {\n"
                                    + "    val localAlso = AdpfWorkloadHintSink.create().also {"
                                    + " it.hashCode() }\n"
                                    + "    localAlso.close()\n"
                                    + "    val localApply = AdpfWorkloadHintSink.create().apply {"
                                    + " hashCode() }\n"
                                    + "    localApply.close()\n"
                                    + "    AdpfWorkloadHintSink.create().also { it.hashCode() }.use"
                                    + " { it.hashCode() }\n"
                                    + "    return AdpfWorkloadHintSink.create().apply { hashCode()"
                                    + " }\n"
                                    + "}\n"
                                    + "@Composable\n"
                                    + "fun GoodRememberedAlsoApply() {\n"
                                    + "    val sink = remember {\n"
                                    + "        AdpfWorkloadHintSink.create().also { it.hashCode()"
                                    + " }\n"
                                    + "    }\n"
                                    + "    DisposableEffect(sink) { onDispose { sink.close() } }\n"
                                    + "}\n"))
                .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectClean();

        lint().files(
                        ADPF_STUBS,
                        kotlin(
                                "package sample\n"
                                    + "import mobi.parchment.adpf.AdpfWorkloadHintSink\n"
                                    + "class BadLazyDelegateOwner {\n"
                                    + "    private val sink by lazy { AdpfWorkloadHintSink.create()"
                                    + " }\n"
                                    + "    private val other by lazy {"
                                    + " AdpfWorkloadHintSink.create() }\n"
                                    + "    fun onDestroy() {\n"
                                    + "        other.close()\n"
                                    + "    }\n"
                                    + "}\n"
                                    + "fun badScopeCalls() {\n"
                                    + "    val unclosedAlso = AdpfWorkloadHintSink.create().also {"
                                    + " it.hashCode() }\n"
                                    + "    unclosedAlso.hashCode()\n"
                                    + "    AdpfWorkloadHintSink.create().apply { hashCode() }\n"
                                    + "    val letResult = AdpfWorkloadHintSink.create().let {"
                                    + " it.hashCode() }\n"
                                    + "    letResult.hashCode()\n"
                                    + "    val runResult = AdpfWorkloadHintSink.create().run {"
                                    + " hashCode() }\n"
                                    + "    runResult.hashCode()\n"
                                    + "}\n"))
                .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectWarningCount(5);
    }

    @Test
    public void unclosedAdpfSinkAllowsQualifiedHolderFieldClosedInPresenterOrAdapter() {
        lint().files(
                        ADPF_STUBS,
                        java(
                                "package sample;\n"
                                        + "import mobi.parchment.adpf.AdpfWorkloadHintSink;\n"
                                        + "public final class LeanbackRowPresenter {\n"
                                        + "    static final class RowHolder {\n"
                                        + "        AdpfWorkloadHintSink sink;\n"
                                        + "    }\n"
                                        + "    public void onBindViewHolder(final RowHolder holder)"
                                        + " {\n"
                                        + "        holder.sink = AdpfWorkloadHintSink.create();\n"
                                        + "    }\n"
                                        + "    public void onUnbindViewHolder(final RowHolder"
                                        + " holder) {\n"
                                        + "        if (holder.sink != null) {\n"
                                        + "            holder.sink.close();\n"
                                        + "            holder.sink = null;\n"
                                        + "        }\n"
                                        + "    }\n"
                                        + "}\n"),
                        java(
                                "package sample;\n"
                                    + "import mobi.parchment.adpf.AdpfWorkloadHintSink;\n"
                                    + "public final class LocalAliasAdapter {\n"
                                    + "    static final class ItemHolder {\n"
                                    + "        AdpfWorkloadHintSink adpf;\n"
                                    + "    }\n"
                                    + "    public void onBindViewHolder(final ItemHolder holder)"
                                    + " {\n"
                                    + "        holder.adpf = AdpfWorkloadHintSink.create();\n"
                                    + "    }\n"
                                    + "    public void onViewRecycled(final ItemHolder holder) {\n"
                                    + "        final AdpfWorkloadHintSink sink = holder.adpf;\n"
                                    + "        if (sink != null) {\n"
                                    + "            sink.close();\n"
                                    + "            holder.adpf = null;\n"
                                    + "        }\n"
                                    + "    }\n"
                                    + "}\n"),
                        kotlin(
                                "package sample\n"
                                        + "import mobi.parchment.adpf.AdpfWorkloadHintSink\n"
                                        + "class KotlinRowHolder {\n"
                                        + "    var sink: AdpfWorkloadHintSink? = null\n"
                                        + "}\n"
                                        + "class KotlinRowAdapter {\n"
                                        + "    fun onBindViewHolder(holder: KotlinRowHolder) {\n"
                                        + "        holder.sink = AdpfWorkloadHintSink.create()\n"
                                        + "    }\n"
                                        + "    fun onViewRecycled(holder: KotlinRowHolder) {\n"
                                        + "        holder.sink?.close()\n"
                                        + "        holder.sink = null\n"
                                        + "    }\n"
                                        + "}\n"))
                .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectClean();

        // Qualified holder assignment WITHOUT close() must still report a warning.
        lint().files(
                        ADPF_STUBS,
                        java(
                                "package sample;\n"
                                    + "import mobi.parchment.adpf.AdpfWorkloadHintSink;\n"
                                    + "public final class LeakingPresenter {\n"
                                    + "    static final class Holder {\n"
                                    + "        AdpfWorkloadHintSink sink;\n"
                                    + "    }\n"
                                    + "    public void onBindViewHolder(final Holder holder) {\n"
                                    + "        holder.sink = AdpfWorkloadHintSink.create();\n"
                                    + "    }\n"
                                    + "}\n"))
                .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectWarningCount(1);
    }

    @Test
    public void constantShelfIdFlagsOnBindRowViewHolderAndTvMaterial3CarouselOnly() {
        final TestFile tvMaterial3Stubs =
                kotlin(
                        "package androidx.tv.material3\n"
                                + "import androidx.compose.runtime.Composable\n"
                                + "@Composable fun Carousel(\n"
                                + "    itemCount: Int,\n"
                                + "    content: @Composable (Int) -> Unit,\n"
                                + ") {}\n");
        final TestFile customCarouselStub =
                kotlin(
                        "package com.example.ui\n"
                                + "import androidx.compose.runtime.Composable\n"
                                + "@Composable fun Carousel(content: @Composable () -> Unit) {"
                                + " content() }\n");

        lint().files(
                        ADAPTER_STUBS,
                        COMPOSE_STUBS,
                        SHELF_STORE_STUB,
                        PARCHMENT_COMPOSE_STUBS,
                        tvMaterial3Stubs,
                        customCarouselStub,
                        java(
                                "package sample;\n"
                                        + "import android.widget.Adapter;\n"
                                        + "import"
                                        + " mobi.parchment.widget.adapterview.ShelfStateStore;\n"
                                        + "public final class LeanbackRowPresenter {\n"
                                        + "    private final ShelfStateStore mStore = new"
                                        + " ShelfStateStore();\n"
                                        + "    public void onBindRowViewHolder(\n"
                                        + "            final Object holder,\n"
                                        + "            final Object shelf,\n"
                                        + "            final Adapter adapter,\n"
                                        + "            final long rowId) {\n"
                                        + "        mStore.bind(42L, shelf, adapter);\n"
                                        + "        mStore.bind(rowId, shelf, adapter);\n"
                                        + "    }\n"
                                        + "}\n"),
                        kotlin(
                                "package sample\n"
                                        + "import android.widget.Adapter\n"
                                        + "import androidx.compose.runtime.Composable\n"
                                        + "import mobi.parchment.compose.ParchmentShelf\n"
                                        + "import"
                                        + " mobi.parchment.widget.adapterview.ShelfStateStore\n"
                                        + "@Composable\n"
                                        + "fun TvHeroCarousel(\n"
                                        + "    adapter: Adapter,\n"
                                        + "    store: ShelfStateStore,\n"
                                        + ") {\n"
                                        + "    androidx.tv.material3.Carousel(itemCount = 5) {"
                                        + " idx ->\n"
                                        + "        ParchmentShelf(shelfId = 100L, adapter ="
                                        + " adapter, state = store)\n"
                                        + "        ParchmentShelf(shelfId = idx.toLong(), adapter"
                                        + " = adapter, state = store)\n"
                                        + "    }\n"
                                        + "    com.example.ui.Carousel {\n"
                                        + "        ParchmentShelf(shelfId = 200L, adapter ="
                                        + " adapter, state = store)\n"
                                        + "    }\n"
                                        + "}\n"))
                .issues(ParchmentConstantShelfIdDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectErrorCount(2);
    }

    @Test
    public void tvComposeContainersRecognizedForUnrememberedStateAndMissingStableKey() {
        final TestFile tvContainersStub =
                kotlin(
                        "package androidx.tv.foundation.lazy.list\n"
                                + "import androidx.compose.runtime.Composable\n"
                                + "import androidx.compose.ui.Modifier\n"
                                + "@Composable fun TvLazyColumn(content: () -> Unit) {}\n"
                                + "@Composable fun TvLazyRow(content: () -> Unit) {}\n"
                                + "@Composable fun TvLazyVerticalGrid(content: () -> Unit) {}\n"
                                + "@Composable fun TvLazyHorizontalGrid(content: () -> Unit) {}\n"
                                + "@Composable fun NavigationDrawer(content: @Composable () ->"
                                + " Unit) { content() }\n"
                                + "@Composable fun ModalNavigationDrawer(content: @Composable ()"
                                + " -> Unit) { content() }\n"
                                + "@Composable fun ImmersiveList(content: @Composable () -> Unit)"
                                + " { content() }\n");

        // Unremembered state inside TV containers is flagged (unresolved container fallback
        // covered too).
        lint().files(
                        COMPOSE_STUBS,
                        UI_STUBS,
                        LAYOUT_STUBS,
                        PARCHMENT_NATIVE_STUBS,
                        tvContainersStub,
                        kotlin(
                                "package sample\n"
                                    + "import androidx.compose.runtime.Composable\n"
                                    + "import androidx.tv.foundation.lazy.list.ImmersiveList\n"
                                    + "import"
                                    + " androidx.tv.foundation.lazy.list.ModalNavigationDrawer\n"
                                    + "import androidx.tv.foundation.lazy.list.NavigationDrawer\n"
                                    + "import mobi.parchment.compose.lazy.ParchmentState\n"
                                    + "@Composable\n"
                                    + "fun TvScreen() {\n"
                                    + "    NavigationDrawer {\n"
                                    + "        val s1 = ParchmentState()\n"
                                    + "        ModalNavigationDrawer {\n"
                                    + "            val s2 = ParchmentState()\n"
                                    + "            ImmersiveList {\n"
                                    + "                val s3 = ParchmentState()\n"
                                    + "            }\n"
                                    + "        }\n"
                                    + "    }\n"
                                    + "}\n"))
                .issues(ParchmentUnrememberedStateDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectWarningCount(3);

        // Nested TV lazy containers act as boundaries for ParchmentMissingStableKey so inner
        // animateItem() calls do not falsely trigger on an outer unkeyed LazyParchmentList.
        lint().files(
                        COMPOSE_STUBS,
                        UI_STUBS,
                        LAYOUT_STUBS,
                        PARCHMENT_NATIVE_STUBS,
                        tvContainersStub,
                        kotlin(
                                "package sample\n"
                                        + "import androidx.compose.foundation.layout.Box\n"
                                        + "import androidx.compose.runtime.Composable\n"
                                        + "import androidx.compose.ui.Modifier\n"
                                        + "import"
                                        + " androidx.tv.foundation.lazy.list.TvLazyColumn\n"
                                        + "import androidx.tv.foundation.lazy.list.TvLazyRow\n"
                                        + "import"
                                        + " androidx.tv.foundation.lazy.list.TvLazyVerticalGrid\n"
                                        + "import"
                                        + " androidx.tv.foundation.lazy.list"
                                        + ".TvLazyHorizontalGrid\n"
                                        + "import mobi.parchment.compose.lazy.LazyParchmentList\n"
                                        + "import mobi.parchment.compose.lazy.ParchmentState\n"
                                        + "@Composable\n"
                                        + "fun NestedTvLazyBoundaries(state: ParchmentState) {\n"
                                        + "    LazyParchmentList(state = state) {\n"
                                        + "        items(5) { _ ->\n"
                                        + "            TvLazyRow { Box(Modifier.animateItem()) }\n"
                                        + "            TvLazyColumn {"
                                        + " Box(Modifier.animateItem()) }\n"
                                        + "            TvLazyVerticalGrid {"
                                        + " Box(Modifier.animateItem()) }\n"
                                        + "            TvLazyHorizontalGrid {"
                                        + " Box(Modifier.animateItem()) }\n"
                                        + "        }\n"
                                        + "    }\n"
                                        + "}\n"))
                .issues(ParchmentMissingStableKeyDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectClean();
    }

    @Test
    public void tvBlocksDescendantsFlagsLeanbackAppAndIsSilentOnPhoneOnlyApp() {
        final TestFile viewGroupStub =
                java(
                        "package android.view;\n"
                                + "public class ViewGroup {\n"
                                + "    public static final int FOCUS_BEFORE_DESCENDANTS ="
                                + " 0x20000;\n"
                                + "    public static final int FOCUS_AFTER_DESCENDANTS ="
                                + " 0x40000;\n"
                                + "    public static final int FOCUS_BLOCK_DESCENDANTS ="
                                + " 0x60000;\n"
                                + "    public void setDescendantFocusability(int focusability)"
                                + " {}\n"
                                + "    public int getDescendantFocusability() { return 0; }\n"
                                + "}\n");
        final TestFile frameworkListStub =
                java(
                        "package android.widget;\n"
                                + "import android.view.ViewGroup;\n"
                                + "public class ListView extends ViewGroup {}\n");
        final TestFile abstractAdapterViewStub =
                java(
                        "package mobi.parchment.widget.adapterview;\n"
                                + "import android.view.ViewGroup;\n"
                                + "public abstract class AbstractAdapterView extends ViewGroup"
                                + " {}\n");
        final TestFile parchmentListStub =
                java(
                        "package mobi.parchment.widget.adapterview.listview;\n"
                                + "import mobi.parchment.widget.adapterview.AbstractAdapterView;\n"
                                + "public class ListView extends AbstractAdapterView {}\n");
        final TestFile parchmentGridStub =
                java(
                        "package mobi.parchment.widget.adapterview.gridview;\n"
                                + "import mobi.parchment.widget.adapterview.AbstractAdapterView;\n"
                                + "public class GridView extends AbstractAdapterView {}\n");
        final TestFile parchmentPatternStub =
                java(
                        "package mobi.parchment.widget.adapterview.gridpatternview;\n"
                                + "import mobi.parchment.widget.adapterview.AbstractAdapterView;\n"
                                + "public class GridPatternView extends AbstractAdapterView {}\n");
        final TestFile parchmentCarouselStub =
                java(
                        "package mobi.parchment.widget.adapterview;\n"
                                + "public class MaskedCarouselView extends AbstractAdapterView"
                                + " {}\n");
        final TestFile badXml =
                xml(
                        "res/layout/tv_browse.xml",
                        "<LinearLayout"
                            + " xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                            + "    android:layout_width=\"match_parent\"\n"
                            + "    android:layout_height=\"match_parent\"\n"
                            + "    android:descendantFocusability=\"blocksDescendants\">\n"
                            + "    <ListView\n"
                            + "        android:layout_width=\"match_parent\"\n"
                            + "        android:layout_height=\"wrap_content\"\n"
                            + "        android:descendantFocusability=\"blocksDescendants\" />\n"
                            + "    <mobi.parchment.widget.adapterview.listview.ListView\n"
                            + "        android:layout_width=\"match_parent\"\n"
                            + "        android:layout_height=\"wrap_content\"\n"
                            + "        android:descendantFocusability=\"blocksDescendants\" />\n"
                            + "    <mobi.parchment.widget.adapterview.gridview.GridView\n"
                            + "        android:layout_width=\"match_parent\"\n"
                            + "        android:layout_height=\"wrap_content\"\n"
                            + "        android:descendantFocusability=\"blocksDescendants\" />\n"
                            + "    <mobi.parchment.widget.adapterview.gridpatternview.GridPatternView\n"
                            + "        android:layout_width=\"match_parent\"\n"
                            + "        android:layout_height=\"wrap_content\"\n"
                            + "        android:descendantFocusability=\"blocksDescendants\" />\n"
                            + "    <mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView\n"
                            + "        android:layout_width=\"match_parent\"\n"
                            + "        android:layout_height=\"wrap_content\"\n"
                            + "        android:descendantFocusability=\"blocksDescendants\" />\n"
                            + "    <mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView\n"
                            + "        android:layout_width=\"match_parent\"\n"
                            + "        android:layout_height=\"wrap_content\"\n"
                            + "        android:descendantFocusability=\"blocksDescendants\" />\n"
                            + "    <mobi.parchment.widget.adapterview.MaskedCarouselView\n"
                            + "        android:layout_width=\"match_parent\"\n"
                            + "        android:layout_height=\"wrap_content\"\n"
                            + "        android:descendantFocusability=\"blocksDescendants\" />\n"
                            + "    <mobi.parchment.widget.adapterview.listview.ListView\n"
                            + "        android:layout_width=\"match_parent\"\n"
                            + "        android:layout_height=\"wrap_content\"\n"
                            + "        android:descendantFocusability=\"afterDescendants\" />\n"
                            + "</LinearLayout>\n");
        final TestFile badJava =
                java(
                        "package sample;\n"
                                + "import android.view.ViewGroup;\n"
                                + "import mobi.parchment.widget.adapterview.AbstractAdapterView;\n"
                                + "import mobi.parchment.widget.adapterview.MaskedCarouselView;\n"
                                + "import mobi.parchment.widget.adapterview.gridview.GridView;\n"
                                + "import mobi.parchment.widget.adapterview.listview.ListView;\n"
                                + "public final class TvSetup {\n"
                                + "    public void configure(\n"
                                + "            final ListView parchmentList,\n"
                                + "            final GridView parchmentGrid,\n"
                                + "            final MaskedCarouselView carousel,\n"
                                + "            final AbstractAdapterView base,\n"
                                + "            final android.widget.ListView androidList) {\n"
                                + "        parchmentList.setDescendantFocusability("
                                + "ViewGroup.FOCUS_BLOCK_DESCENDANTS);\n"
                                + "        parchmentGrid.setDescendantFocusability("
                                + "ViewGroup.FOCUS_AFTER_DESCENDANTS);\n"
                                + "        carousel.setDescendantFocusability("
                                + "ViewGroup.FOCUS_BLOCK_DESCENDANTS);\n"
                                + "        base.setDescendantFocusability("
                                + "ViewGroup.FOCUS_BLOCK_DESCENDANTS);\n"
                                + "        androidList.setDescendantFocusability("
                                + "ViewGroup.FOCUS_BLOCK_DESCENDANTS);\n"
                                + "    }\n"
                                + "}\n");
        final TestFile badKotlin =
                kotlin(
                        "package sample\n"
                                + "import android.view.ViewGroup\n"
                                + "import"
                                + " mobi.parchment.widget.adapterview.gridpatternview"
                                + ".GridPatternView\n"
                                + "fun configureTv(grid: GridPatternView) {\n"
                                + "    grid.descendantFocusability ="
                                + " ViewGroup.FOCUS_BLOCK_DESCENDANTS\n"
                                + "    grid.descendantFocusability ="
                                + " ViewGroup.FOCUS_BEFORE_DESCENDANTS\n"
                                + "}\n");

        // 1. Leanback / hybrid TV app: flags all 6 bad XML Parchment collections + 3 Java calls
        // + 1 Kotlin property assignment = 10 errors (and ignores android.widget.ListView,
        // LinearLayout, and afterDescendants/beforeDescendants).
        final TestFile tvManifest =
                manifest(
                        "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                + "    package=\"sample.tv\">\n"
                                + "    <uses-feature android:name=\"android.software.leanback\""
                                + " android:required=\"false\" />\n"
                                + "</manifest>\n");
        lint().files(
                        tvManifest,
                        viewGroupStub,
                        frameworkListStub,
                        abstractAdapterViewStub,
                        parchmentListStub,
                        parchmentGridStub,
                        parchmentPatternStub,
                        parchmentCarouselStub,
                        badXml,
                        badJava,
                        badKotlin)
                .issues(ParchmentTvBlocksDescendantsDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectErrorCount(10);

        // 2. Phone-only app (no android.software.leanback in manifest): strictly 0 warnings/errors.
        final TestFile phoneManifest =
                manifest(
                        "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                                + "    package=\"sample.phone\">\n"
                                + "    <uses-feature android:name=\"android.hardware.touchscreen\""
                                + " android:required=\"true\" />\n"
                                + "</manifest>\n");
        lint().files(
                        phoneManifest,
                        viewGroupStub,
                        frameworkListStub,
                        abstractAdapterViewStub,
                        parchmentListStub,
                        parchmentGridStub,
                        parchmentPatternStub,
                        parchmentCarouselStub,
                        badXml,
                        badJava,
                        badKotlin)
                .issues(ParchmentTvBlocksDescendantsDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectClean();
    }
}
