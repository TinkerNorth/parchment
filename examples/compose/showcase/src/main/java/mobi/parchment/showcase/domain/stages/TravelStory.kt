// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain.stages

internal data class TravelStory(
    val activeNoteIndex: Int = 0,
    val syncOwner: String = "init",
    val motionEnabled: Boolean = true,
) {
    fun select(
        index: Int,
        owner: String,
        noteCount: Int,
    ): TravelStory =
        copy(
            activeNoteIndex = index.coerceIn(0, (noteCount - 1).coerceAtLeast(0)),
            syncOwner = owner,
        )
}

internal data class TravelHinge(
    val topPx: Int,
    val bottomPx: Int,
)

internal fun travelHinge(
    screenTop: Int,
    screenBottom: Int,
    stageTop: Int,
    stageHeight: Int,
): TravelHinge? {
    val top = screenTop - stageTop
    val bottom = screenBottom - stageTop
    if (top <= 0 || bottom < top || bottom >= stageHeight) return null
    return TravelHinge(top, bottom)
}
