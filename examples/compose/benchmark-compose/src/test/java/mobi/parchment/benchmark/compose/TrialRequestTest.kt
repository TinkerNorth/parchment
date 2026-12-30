// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark.compose

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TrialRequestTest {
    @Test
    fun allArmsSelectTheRightDatasetAndMotion() {
        val plans =
            listOf(
                Plan("spatial-3d-coverflow", listOf("coverflow"), 120, 20, 120),
                Plan("card-deck-peel-undo", listOf("deck"), 60, 20, 0),
                Plan("m3-carousel-centered-hero", listOf("phone", "tv"), 60, 18, 96),
                Plan(
                    "compose-native-core-10k",
                    listOf("list", "grid", "pattern", "list-tracked", "grid-tracked", "pattern-tracked"),
                    10_000,
                    20,
                    180,
                ),
                Plan("masonry-justified-10k", listOf("masonry", "justified"), 10_000, 20, 180),
                Plan("tv-10ft-dpad-traversal", listOf("list", "grid", "carousel", "shelves"), 600, 20, 0),
            )
        for (plan in plans) {
            for (arm in plan.arms) {
                val trial = TrialRequest.from(intent(plan.id, arm))
                assertEquals(plan.id, trial.workload.id)
                assertEquals(plan.count, trial.workload.count)
                assertEquals(plan.warmup, trial.workload.warmupFrames)
                assertEquals(plan.steps, trial.workload.scrollFrames)
                assertEquals(arm, trial.arm)
                assertEquals(arm.endsWith("-tracked"), trial.tracked)
                assertEquals(0, trial.block)
                assertEquals(0, trial.orderIndex)
                assertFalse(trial.warmup)
            }
        }
        assertEquals(plans.flatMap(Plan::arms).size, Workload.entries.sumOf { it.arms.size })
    }

    @Test
    fun malformedAndMismatchedRequestsCannotStartOrInjectLogcatLines() {
        reject(intent("spatial-3d-coverflow", "list"))
        reject(intent("bad", "grid"))
        reject(Intent())
        reject(intent().putExtra("token", ""))
        reject(intent().putExtra("token", "a b"))
        reject(intent().putExtra("token", "a\nBENCH32_RESULT"))
        reject(intent().putExtra("token", "T".repeat(81)))
        reject(intent().putExtra("block", -1))
        reject(intent().putExtra("order_index", -1))
        reject(intent().putExtra("order_index", "bad"))
        reject(intent().putExtra("warmup", "bad"))
    }

    @Test
    fun retainsTrialMetadataAndAcceptsTypedShellExtras() {
        val extras = intent().putExtra("block", 5).putExtra("order_index", 2).putExtra("warmup", true)
        val request = TrialRequest.from(extras)
        assertEquals("block-5.A_1", request.trialId)
        assertEquals(5, request.block)
        assertEquals(2, request.orderIndex)
        assertTrue(request.warmup)
    }

    private fun reject(bad: Intent) {
        assertThrows(IllegalArgumentException::class.java) { TrialRequest.from(bad) }
    }

    private fun intent(
        scenario: String = "compose-native-core-10k",
        arm: String = "list",
    ) = Intent().putExtra("scenario", scenario).putExtra("arm", arm).putExtra("token", "block-5.A_1")

    private class Plan(
        val id: String,
        val arms: List<String>,
        val count: Int,
        val warmup: Int,
        val steps: Int,
    )
}
