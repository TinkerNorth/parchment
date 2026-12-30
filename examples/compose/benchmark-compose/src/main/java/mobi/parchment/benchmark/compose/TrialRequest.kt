// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark.compose

import android.content.Intent
import mobi.parchment.compose.lazy.ParchmentSnapshot

private const val COVER_CARDS = 120
private const val COVER_FRAMES = 120
private const val CARDS = 60
private const val CAROUSEL_FRAMES = 96
private const val CAROUSEL_WARMUP = 18
private const val LARGE_ITEMS = 10_000
private const val LARGE_FRAMES = 180
private const val TV_ITEMS = 600

internal enum class Workload(
    val id: String,
    val arms: Set<String>,
    val count: Int,
    val scrollFrames: Int,
    val warmupFrames: Int = 20,
) {
    COVERFLOW("spatial-3d-coverflow", setOf("coverflow"), COVER_CARDS, COVER_FRAMES),
    DECK("card-deck-peel-undo", setOf("deck"), CARDS, 0),
    CAROUSEL("m3-carousel-centered-hero", setOf("phone", "tv"), CARDS, CAROUSEL_FRAMES, CAROUSEL_WARMUP),
    CORE(
        "compose-native-core-10k",
        setOf("list", "grid", "pattern", "list-tracked", "grid-tracked", "pattern-tracked"),
        LARGE_ITEMS,
        LARGE_FRAMES,
    ),
    GALLERY("masonry-justified-10k", setOf("masonry", "justified"), LARGE_ITEMS, LARGE_FRAMES),
    TV("tv-10ft-dpad-traversal", setOf("list", "grid", "carousel", "shelves"), TV_ITEMS, 0),
}

internal class TrialRequest(
    val workload: Workload,
    val arm: String,
    val token: String,
    val block: Int,
    val orderIndex: Int,
    val warmup: Boolean,
) {
    init {
        require(arm in workload.arms) { "Unsupported benchmark arm" }
        require(TOKEN.matches(token)) { "Invalid benchmark token" }
        require(block >= 0 && orderIndex >= 0) { "Negative trial index" }
    }

    val tracked = arm.endsWith("-tracked")
    val layout = arm.removeSuffix("-tracked")

    companion object {
        private val TOKEN = Regex("[A-Za-z0-9._-]{1,80}")

        fun from(intent: Intent): TrialRequest {
            val scenario = intent.getStringExtra("scenario")
            val workload = requireNotNull(Workload.entries.find { it.id == scenario }) { "Unsupported workload" }
            val warmup = intent.getBooleanExtra("warmup", false)
            require(!intent.hasExtra("warmup") || warmup == intent.getBooleanExtra("warmup", true)) {
                "Invalid warmup flag"
            }
            return TrialRequest(
                workload,
                intent.getStringExtra("arm").orEmpty(),
                intent.getStringExtra("token").orEmpty(),
                intent.index("block"),
                intent.index("order_index"),
                warmup,
            )
        }

        private fun Intent.index(name: String): Int = if (hasExtra(name)) getIntExtra(name, -1) else 0
    }
}

internal class TrialData(
    override val itemCount: Int,
) : ParchmentSnapshot {
    override fun idAt(position: Int): Long {
        require(position in 0 until itemCount) { "Invalid item position" }
        return position.toLong()
    }

    override fun positionForStableId(id: Long): Int = if (id in 0L until itemCount.toLong()) id.toInt() else -1

    companion object {
        private const val MIN_RATIO = 60
        private const val RATIO_STEP = 37
        private const val PERIOD = 121
        private const val SCALE = 100f

        fun ratio(position: Int): Float = (MIN_RATIO + (position * RATIO_STEP) % PERIOD) / SCALE
    }
}
