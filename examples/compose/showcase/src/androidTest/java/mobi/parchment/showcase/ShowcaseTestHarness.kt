// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.app.Instrumentation
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry

internal class ShowcaseTestHarness(
    val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation(),
) {
    val ui: ShowcaseUiDriver = ShowcaseUiDriver(instrumentation)
    val gestures: ShowcaseGestureDriver = ShowcaseGestureDriver(ui, instrumentation)

    fun launchShowcase(
        screen: String,
        engine: String,
        loadState: String = "ready",
    ): ActivityScenario<ShowcaseActivity> = ui.launchShowcase(screen, engine, loadState)

    fun openControls() = ui.openControls()

    fun closeControls() = ui.closeControls()

    fun waitForIdle() = ui.waitForIdle()

    fun clickTag(tag: String) = ui.clickTag(tag)

    fun awaitNode(tag: String): AccessibilityNodeInfo = ui.awaitNode(tag)

    fun awaitNodeDescription(
        tag: String,
        expectedSubstring: String,
    ): String = ui.awaitNodeDescription(tag, expectedSubstring)

    fun awaitStatus(
        tag: String,
        expectedSubstring: String,
    ): String = ui.awaitStatus(tag, expectedSubstring)

    fun awaitStatusMatching(
        tag: String,
        description: String,
        predicate: (String) -> Boolean,
    ): String = ui.awaitStatusMatching(tag, description, predicate)

    fun verifyStatusInControls(
        statusTag: String,
        expectedSubstring: String,
    ) {
        ui.openControls()
        ui.awaitStatus(statusTag, expectedSubstring)
        ui.closeControls()
    }

    fun clickStageThenVerifyStatus(
        stageTag: String,
        statusTag: String,
        expectedSubstring: String,
    ) {
        ui.clickTag(stageTag)
        verifyStatusInControls(statusTag, expectedSubstring)
    }

    fun ensureTagVisible(tag: String) = gestures.ensureTagVisible(tag)

    fun verifyTouchSwipeAdvancesFeed(
        label: String,
        pattern: Regex,
    ) = gestures.verifyTouchSwipeAdvancesFeed(label, pattern)

    fun awaitSpatialCard01Centered(modeLabel: String) = gestures.awaitSpatialCard01Centered(modeLabel)
}
