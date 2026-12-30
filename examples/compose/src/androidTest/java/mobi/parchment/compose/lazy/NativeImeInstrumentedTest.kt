// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import mobi.parchment.compose.lazy.ComposeAndroidTestHost.awaitCondition
import mobi.parchment.compose.lazy.ComposeAndroidTestHost.runOnMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val SHOW_WITH_KEYBOARD = "show_ime_with_hard_keyboard"

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 30)
class NativeImeInstrumentedTest {
    @get:Rule
    val activity = ActivityScenarioRule(ComponentActivity::class.java)

    private val device = InstrumentationRegistry.getInstrumentation()
    private val state = ParchmentState()
    private val editor = FocusRequester()
    private val imeAnimations = ImeAnimations()
    private lateinit var host: ComposeView
    private lateinit var controller: WindowInsetsControllerCompat
    private var focused = false
    private var top = Float.NaN
    private var bottom = Float.NaN

    @Test
    fun focusedEditorClearsTheKeyboardWhenOnlyListPaddingChanges() {
        assumeTrue(device.targetContext.packageManager.hasSystemFeature(PackageManager.FEATURE_INPUT_METHODS))
        val original = Settings.Secure.getString(device.targetContext.contentResolver, SHOW_WITH_KEYBOARD)
        try {
            if (original != "1") setKeyboardPreference("1")
            activity.scenario.onActivity { screen ->
                WindowCompat.setDecorFitsSystemWindows(screen.window, false)
                host = ComposeView(screen)
                ViewCompat.setWindowInsetsAnimationCallback(host, imeAnimations)
                host.setContent { EditorList() }
                screen.setContentView(host)
                controller = WindowCompat.getInsetsController(screen.window, host)
                controller.hide(WindowInsetsCompat.Type.ime())
            }
            verifyEditorClearance()
        } finally {
            if (original != "1") setKeyboardPreference(original)
        }
    }

    private fun verifyEditorClearance() {
        val initial = awaitViewport("Editor laid out above the navigation bar", shown = false)
        try {
            runOnMain {
                assertEquals(0L, state.scrollOffsetPixels)
                assertTrue(editor.requestFocus())
            }
            awaitEditor("Text field acquired focus") { focused }
            runOnMain { controller.show(WindowInsetsCompat.Type.ime()) }
            val shown =
                awaitViewport("Focused editor scrolled fully above the real IME (initial $initial)", shown = true) {
                    focused && it.padding > initial.padding
                }
            runOnMain {
                assertEquals(initial.height, shown.height)
                assertTrue("The IME would have covered the editor", initial.bottom > shown.height - shown.padding)
                assertTrue("List scrolled to reveal the editor", shown.offset > 0L)
            }
        } finally {
            runOnMain { controller.hide(WindowInsetsCompat.Type.ime()) }
        }
        awaitViewport("Keyboard closed and editor retained focus", shown = false) {
            focused && it.padding == initial.padding
        }
    }

    private data class EditorViewport(
        val height: Int,
        val padding: Int,
        val top: Float,
        val bottom: Float,
        val offset: Long,
    )

    // The platform can dispatch the target insets before the IME finishes animating. Capture
    // the editor and list together on the main thread and require matching idle frames.
    private fun awaitViewport(
        description: String,
        shown: Boolean,
        matches: (EditorViewport) -> Boolean = { true },
    ): EditorViewport {
        var previous: EditorViewport? = null
        awaitEditor(description, 10_000L) {
            val current = idleViewport(shown)?.takeIf(matches)
            val settled = current != null && current == previous
            previous = current
            settled
        }
        return checkNotNull(previous)
    }

    private fun awaitEditor(
        description: String,
        timeoutMs: Long = 6_000L,
        predicate: () -> Boolean,
    ) {
        try {
            awaitCondition(description, timeoutMs, predicate)
        } catch (failure: AssertionError) {
            var details = ""
            runOnMain { details = viewportDiagnostics() }
            throw AssertionError("${failure.message}\n$details", failure)
        }
    }

    private fun viewportDiagnostics(): String {
        val insets = ViewCompat.getRootWindowInsets(host)
        val ime = WindowInsetsCompat.Type.ime()
        val bars = WindowInsetsCompat.Type.systemBars()
        val limit = insets?.getInsets(ime or bars)?.let { host.height - it.bottom }
        val info = state.layoutInfo
        val location = IntArray(2)
        host.getLocationInWindow(location)
        val focusRect = Rect()
        host.findFocus()?.getFocusedRect(focusRect)
        return "visible=${insets?.isVisible(ime)}, ime=${insets?.getInsets(ime)}, bars=${insets?.getInsets(bars)}\n" +
            "imeIdle=${imeAnimations.idle}, " +
            "windowFocus=${host.hasWindowFocus()}, layoutRequested=${host.isLayoutRequested}, " +
            "host=${host.width}x${host.height}, windowY=${location[1]}, rootHeight=${host.rootView.height}\n" +
            "editorFocused=$focused, top=$top, bottom=$bottom, limit=$limit, focusRect=$focusRect\n" +
            "padding=${info.beforeContentPadding}/${info.afterContentPadding}, offset=${state.scrollOffsetPixels}, " +
            "scrolling=${state.isScrollInProgress}, $info"
    }

    private fun idleViewport(shown: Boolean): EditorViewport? {
        val insets = ViewCompat.getRootWindowInsets(host) ?: return null
        val ime = WindowInsetsCompat.Type.ime()
        val ready = insets.isVisible(ime) == shown && host.hasWindowFocus() && !host.isLayoutRequested
        val edges = insets.getInsets(WindowInsetsCompat.Type.systemBars() or ime)
        val info = state.layoutInfo
        val measured = info.viewportSize.height == host.height && info.afterContentPadding == edges.bottom
        val viewportBottom = host.height - edges.bottom
        val bottomLimit = viewportBottom + 1
        val clear = top >= edges.top && bottom <= bottomLimit
        val idle = ready && imeAnimations.idle && !state.isScrollInProgress
        return if (idle && measured && clear) {
            EditorViewport(host.height, info.afterContentPadding, top, bottom, state.scrollOffsetPixels)
        } else {
            null
        }
    }

    // Observe the ComposeView wrapper and keep dispatching insets to its Compose child.
    private class ImeAnimations : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
        private val running = mutableSetOf<WindowInsetsAnimationCompat>()
        val idle get() = running.isEmpty()

        override fun onStart(
            animation: WindowInsetsAnimationCompat,
            bounds: WindowInsetsAnimationCompat.BoundsCompat,
        ): WindowInsetsAnimationCompat.BoundsCompat {
            val imeMask = animation.typeMask and WindowInsetsCompat.Type.ime()
            if (imeMask != 0) running.add(animation)
            return bounds
        }

        override fun onProgress(
            insets: WindowInsetsCompat,
            runningAnimations: List<WindowInsetsAnimationCompat>,
        ): WindowInsetsCompat = insets

        override fun onEnd(animation: WindowInsetsAnimationCompat) {
            running.remove(animation)
        }
    }

    @Composable
    private fun EditorList() {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val bars = WindowInsets.systemBars.asPaddingValues()
            val rowHeight = 48.dp
            // Place the editor just above the navigation bar. Its row stays at the same
            // content offset while the IME changes the scrollable viewport.
            val lead = maxHeight - bars.calculateTopPadding() - bars.calculateBottomPadding() - rowHeight - 8.dp
            LazyParchmentList(
                modifier = Modifier.fillMaxSize(),
                state = state,
                contentPadding = WindowInsets.systemBars.union(WindowInsets.ime).asPaddingValues(),
            ) {
                item { Spacer(Modifier.fillMaxWidth().height(lead)) }
                item {
                    BasicTextField(
                        state = rememberTextFieldState("Editor"),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(rowHeight)
                                .focusRequester(editor)
                                .onFocusChanged { focused = it.isFocused }
                                .onGloballyPositioned {
                                    top = it.positionInRoot().y
                                    bottom = top + it.size.height
                                },
                    )
                }
                items(12) { Spacer(Modifier.fillMaxWidth().height(rowHeight)) }
            }
        }
    }

    // Emulators often report a hardware keyboard. Restore even an absent setting after the test.
    private fun setKeyboardPreference(value: String?) {
        val command =
            if (value == null) {
                "content delete --user -2 --uri ${Settings.Secure.getUriFor(SHOW_WITH_KEYBOARD)}"
            } else {
                "settings --user current put secure $SHOW_WITH_KEYBOARD $value"
            }
        val output = device.uiAutomation.executeShellCommand(command)
        val response = ParcelFileDescriptor.AutoCloseInputStream(output).bufferedReader().use { it.readText() }
        val actual = Settings.Secure.getString(device.targetContext.contentResolver, SHOW_WITH_KEYBOARD)
        assertEquals("Keyboard preference update returned $response", value, actual)
    }
}
