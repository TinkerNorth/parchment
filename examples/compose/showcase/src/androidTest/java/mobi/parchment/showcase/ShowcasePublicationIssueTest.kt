// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShowcasePublicationIssueTest {
    private val harness = ShowcaseTestHarness()

    @Test
    fun g3PublicationPrefaceNamedJumpMissingFallbackAndMillionRows() {
        harness.launchShowcase(screen = "g3", engine = "native").use {
            harness.openControls()
            harness.awaitStatus("g3:status", "g3:native mode=issue rows=10")
            harness.clickTag("g3:preface")
            harness.awaitStatus("g3:status", "rows=11")
            harness.clickTag("g3:jump_feature")
            harness.awaitStatus("g3:status", "jump=hit:3006")
            harness.clickTag("g3:jump_missing")
            harness.awaitStatus("g3:status", "jump=fallback:999999")
            harness.clickTag("g3:remove_ch2")
            harness.awaitStatus("g3:status", "jump=drop_ch2")
            harness.clickTag("g3:jump_750k")
            val millionStatus =
                harness.awaitStatusMatching("g3:status", "mode=1M rows=1000000 first=750000 with vis>0") { value ->
                    val found = VIS_COUNT_PATTERN.find(value)
                    val count = if (found != null) found.groupValues[1].toInt() else 0
                    value.contains("mode=1M rows=1000000 first=750000") && count > 0
                }
            val visMatch =
                requireNotNull(VIS_COUNT_PATTERN.find(millionStatus)) { "Missing visible count in $millionStatus" }
            val visCount = visMatch.groupValues[1].toInt()
            assertTrue("Expected bounded working set (1..40), got $visCount", visCount in 1..40)
            harness.clickTag("engine:view")
            harness.awaitStatus("g3:status", "g3:view mode=1M")
            harness.clickTag("engine:foundation")
            harness.awaitStatus("g3:status", "g3:foundation mode=1M")
        }
    }

    @Test
    fun g3PublicationAccordionCollapseExpandAndFoldPostureToggle() {
        harness.launchShowcase(screen = "g3", engine = "native").use {
            harness.openControls()
            harness.awaitStatus("g3:status", "g3:native mode=issue rows=10")
            harness.awaitStatus("g3:status", "exp=3")
            harness.closeControls()
            harness.ensureTagVisible("g3:chapter_0")
            harness.clickTag("g3:chapter_0")
            harness.openControls()
            harness.awaitStatus("g3:status", "exp=2")
            harness.closeControls()
            harness.ensureTagVisible("g3:chapter_0")
            harness.clickTag("g3:chapter_0")
            harness.openControls()
            harness.awaitStatus("g3:status", "exp=3")

            harness.awaitStatus("showcase:fold_toggle", "Fold: Flat")
            harness.clickTag("showcase:fold_toggle")
            harness.awaitStatus("showcase:fold_toggle", "Fold: Book")
            harness.awaitStatus("g3:status", "g3:native mode=issue rows=10")
            harness.clickTag("showcase:fold_toggle")
            harness.awaitStatus("showcase:fold_toggle", "Fold: Tabletop")
            harness.awaitStatus("g3:status", "g3:native mode=issue rows=10")
            harness.clickTag("showcase:fold_toggle")
            harness.awaitStatus("showcase:fold_toggle", "Fold: Flat")
            harness.awaitStatus("g3:status", "exp=3")
        }
    }

    @Test
    fun g3IssueCollapsedAccordionJumpFeatureAndViewHostJump750K() {
        harness.launchShowcase(screen = "g3", engine = "native").use {
            harness.openControls()
            harness.awaitStatus("g3:status", "g3:native mode=issue rows=10")
            harness.awaitStatus("g3:status", "exp=3")
            harness.closeControls()
            harness.ensureTagVisible("g3:chapter_1")
            harness.clickTag("g3:chapter_1")
            harness.openControls()
            harness.awaitStatus("g3:status", "exp=2")
            harness.clickTag("g3:jump_feature")
            harness.awaitStatusMatching("g3:status", "g3:native exp=3 and jump=hit:3006") { value ->
                value.contains("g3:native mode=issue") && value.contains("exp=3") && value.contains("jump=hit:3006")
            }

            harness.clickTag("engine:view")
            harness.awaitStatus("g3:status", "g3:view mode=issue")
            harness.clickTag("g3:jump_750k")
            harness.awaitStatusMatching("g3:status", "g3:view mode=1M first=750000 with vis>0") { value ->
                val visCount =
                    VIS_COUNT_PATTERN
                        .find(value)
                        ?.groupValues
                        ?.get(1)
                        ?.toIntOrNull() ?: 0
                value.contains("g3:view mode=1M") && value.contains("first=750000") && visCount > 0
            }
        }
    }

    private companion object {
        val VIS_COUNT_PATTERN = Regex("vis=(\\d+)")
    }
}
