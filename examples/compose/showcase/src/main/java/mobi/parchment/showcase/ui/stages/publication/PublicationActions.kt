// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.publication

import androidx.compose.runtime.Immutable
import androidx.compose.ui.input.key.Key
import mobi.parchment.showcase.R
import mobi.parchment.showcase.data.PublicationArticle
import mobi.parchment.showcase.data.PublicationArticleList
import mobi.parchment.showcase.data.SHOWCASE_MILLION_ROWS
import mobi.parchment.showcase.data.SHOWCASE_MILLION_TARGET
import mobi.parchment.showcase.data.chapterKeyFor
import mobi.parchment.showcase.domain.CoastFraming
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.ui.kit.ShowcaseTvKeys

@Immutable
internal object PublicationTvKeyOps {
    fun handleShortcutKey(
        key: Key,
        uiState: PublicationIssueUiState,
        engine: ShowcaseEngine,
        holders: PublicationScrollHolders,
    ): Boolean {
        val direction =
            when {
                ShowcaseTvKeys.isNextModeKey(key) -> 1
                ShowcaseTvKeys.isPrevModeKey(key) -> -1
                else -> 0
            }
        return when {
            direction == 0 -> false
            uiState.millionMode -> jumpMillionStep(direction, uiState, engine, holders)
            else -> jumpIssueChapter(direction, uiState, engine, holders)
        }
    }

    private fun jumpMillionStep(
        direction: Int,
        uiState: PublicationIssueUiState,
        engine: ShowcaseEngine,
        holders: PublicationScrollHolders,
    ): Boolean {
        val (firstVisible, _) = PublicationOps.resolveVisibleWindow(engine, millionMode = true, holders)
        val target =
            if (direction > 0) {
                if (firstVisible < SHOWCASE_MILLION_TARGET) {
                    SHOWCASE_MILLION_TARGET
                } else {
                    (firstVisible + MILLION_STEP_ROWS).coerceAtMost(SHOWCASE_MILLION_ROWS - 1)
                }
            } else {
                (firstVisible - MILLION_STEP_ROWS).coerceAtLeast(0)
            }
        uiState.lastJump = "jump:$target"
        val request = PublicationJumpRequest(target, millionMode = true, deferFrame = false, requestFocus = true)
        uiState.pendingJump = request
        return true
    }

    private fun jumpIssueChapter(
        direction: Int,
        uiState: PublicationIssueUiState,
        engine: ShowcaseEngine,
        holders: PublicationScrollHolders,
    ): Boolean {
        val index = holders.index(engine, uiState.articles)
        val (firstVisible, _) = PublicationOps.resolveVisibleWindow(engine, millionMode = false, holders)
        val nextIdx = index.stepChapter(firstVisible, direction) ?: return false
        val targetPos = index.chapterStart(nextIdx)
        uiState.lastJump = "chapter:$nextIdx"
        val request = PublicationJumpRequest(targetPos, millionMode = false, deferFrame = false)
        uiState.pendingJump = request
        return true
    }
}

@Immutable
internal object PublicationOps {
    fun formatStatus(
        engine: ShowcaseEngine,
        uiState: PublicationIssueUiState,
        holders: PublicationScrollHolders,
    ): String {
        val modeLabel = if (uiState.millionMode) "1M" else "issue"
        val rowTotal = if (uiState.millionMode) SHOWCASE_MILLION_ROWS else uiState.articles.size
        val (firstVisible, visibleCount) = resolveVisibleWindow(engine, uiState.millionMode, holders)
        return "g3:${engine.code} mode=$modeLabel rows=$rowTotal " +
            "first=$firstVisible vis=$visibleCount jump=${uiState.lastJump} " +
            "exp=${holders.accordionState.expandedKeys.size}"
    }

    fun applyAction(
        uiState: PublicationIssueUiState,
        engine: ShowcaseEngine,
        holders: PublicationScrollHolders,
        action: PublicationToolbarAction,
    ) {
        when (action) {
            PublicationToolbarAction.ADD_PREFACE -> addPreface(uiState, holders)
            PublicationToolbarAction.REMOVE_CH2 -> {
                uiState.articles =
                    PublicationArticleList(uiState.articles.items.filterNot { it.chapter == REMOVABLE_CHAPTER })
                holders.accordionState.collapse(chapterKeyFor(REMOVABLE_CHAPTER))
                uiState.lastJump = "drop_ch2"
            }
            PublicationToolbarAction.JUMP_FEATURE -> uiState.jumpToFeature(engine, holders)
            PublicationToolbarAction.JUMP_MISSING -> {
                val found = uiState.articles.items.any { it.id == MISSING_ARTICLE_ID }
                uiState.lastJump = if (found) "hit:$MISSING_ARTICLE_ID" else "fallback:$MISSING_ARTICLE_ID"
            }
            PublicationToolbarAction.TOGGLE_MILLION -> {
                uiState.millionMode = !uiState.millionMode
                uiState.pendingJump = null
                uiState.lastJump = if (uiState.millionMode) "million_ready" else "issue_ready"
            }
            PublicationToolbarAction.JUMP_MILLION -> {
                val modeChanged = !uiState.millionMode
                uiState.millionMode = true
                uiState.lastJump = "jump:$SHOWCASE_MILLION_TARGET"
                val request =
                    PublicationJumpRequest(
                        targetIndex = SHOWCASE_MILLION_TARGET,
                        millionMode = true,
                        deferFrame = modeChanged,
                    )
                uiState.pendingJump = request
            }
        }
    }

    fun buildPrefaceArticle(): PublicationArticle =
        PublicationArticle(
            id = PREFACE_ID,
            chapter = PREFACE_CHAPTER,
            subChapter = "0.1 Note",
            title = "Preface",
            summary = "Opening field note from Signal Point archive.",
            artworkRes = R.drawable.atlas_light,
            framing = CoastFraming.Top,
        )

    private fun addPreface(
        uiState: PublicationIssueUiState,
        holders: PublicationScrollHolders,
    ) {
        if (uiState.articles.items.none { it.id == PREFACE_ID }) {
            uiState.articles = PublicationArticleList(listOf(buildPrefaceArticle()) + uiState.articles.items)
            holders.accordionState.expand(chapterKeyFor(PREFACE_CHAPTER))
            uiState.lastJump = "preface"
        }
    }

    fun resolveVisibleWindow(
        engine: ShowcaseEngine,
        millionMode: Boolean,
        holders: PublicationScrollHolders,
    ): Pair<Int, Int> =
        when (engine) {
            ShowcaseEngine.PARCHMENT_NATIVE -> {
                val active = holders.native.active(millionMode)
                active.firstVisibleItemIndex to active.layoutInfo.visibleItemsInfo.size
            }
            ShowcaseEngine.PARCHMENT_VIEW -> {
                val active = holders.view.active(millionMode)
                val first = active.firstVisiblePosition
                val last = active.lastVisiblePosition
                val vis = if (first >= 0 && last >= first) last - first + 1 else 0
                first.coerceAtLeast(0) to vis
            }
            ShowcaseEngine.FOUNDATION -> {
                val active = holders.foundation.active(millionMode)
                active.firstVisibleItemIndex to active.layoutInfo.visibleItemsInfo.size
            }
        }
}
