// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.publication

import android.os.Bundle
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.input.key.Key
import mobi.parchment.compose.ParchmentListController
import mobi.parchment.compose.lazy.ParchmentAccordionState
import mobi.parchment.compose.lazy.ParchmentKeySet
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.showcase.data.PublicationArticle
import mobi.parchment.showcase.data.PublicationArticleList
import mobi.parchment.showcase.data.SHOWCASE_MILLION_ROWS
import mobi.parchment.showcase.data.SHOWCASE_MILLION_TARGET
import mobi.parchment.showcase.data.buildPublicationIssue
import mobi.parchment.showcase.data.chapterKeyFor
import mobi.parchment.showcase.data.groupPublicationChapters
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.widget.adapterview.ShelfStateStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class PublicationOpsTest {
    private fun createHolders(
        articles: PublicationArticleList = buildPublicationIssue(),
        nativeMillionFirst: Int = 0,
        foundationMillionFirst: Int = 0,
        expandAll: Boolean = true,
    ): PublicationScrollHolders {
        val chapters = groupPublicationChapters(articles).items
        val expandedKeys =
            if (expandAll) {
                ParchmentKeySet.from(LongArray(chapters.size) { chapters[it].key })
            } else {
                ParchmentKeySet.from(LongArray(0))
            }
        return PublicationScrollHolders(
            native = NativePublicationStates(ParchmentState(), ParchmentState(nativeMillionFirst)),
            view =
                ViewPublicationControllers(
                    ParchmentListController(ShelfStateStore()),
                    ParchmentListController(ShelfStateStore()),
                ),
            foundation = FoundationPublicationStates(LazyListState(), LazyListState(foundationMillionFirst)),
            accordionState = ParchmentAccordionState(expandedKeys),
        )
    }

    @Test
    fun uiStateBundleRoundTripsMutationsAndFallsBackOnEmptyBundle() {
        val base = buildPublicationIssue()
        val holders = createHolders(base)
        val state = PublicationIssueUiState(base)

        PublicationOps.applyAction(state, holders, PublicationToolbarAction.ADD_PREFACE)
        PublicationOps.applyAction(state, holders, PublicationToolbarAction.REMOVE_CH2)
        PublicationOps.applyAction(state, holders, PublicationToolbarAction.TOGGLE_MILLION)

        val restored = PublicationIssueUiState(base)
        restored.restoreFromBundle(state.saveToBundle(), base)
        assertTrue(restored.articles.items.any { it.id == PREFACE_ID })
        assertTrue(restored.articles.items.none { it.chapter == REMOVABLE_CHAPTER })
        assertTrue(restored.millionMode)
        assertEquals("million_ready", restored.lastJump)

        restored.restoreFromBundle(Bundle(), base)
        assertEquals(base, restored.articles)
        assertFalse(restored.millionMode)
        assertEquals("idle", restored.lastJump)
    }

    @Test
    fun publicationOpsAppliesAllToolbarActionsAndFormatsStatusAcrossEngines() {
        val base = buildPublicationIssue()
        val holders = createHolders(base, expandAll = false)
        val state = PublicationIssueUiState(base)

        // Add preface once; second call is idempotent.
        PublicationOps.applyAction(state, holders, PublicationToolbarAction.ADD_PREFACE)
        val countAfterPreface = state.articles.size
        assertEquals("preface", state.lastJump)
        assertTrue(holders.accordionState.isExpanded(chapterKeyFor(PREFACE_CHAPTER)))
        PublicationOps.applyAction(state, holders, PublicationToolbarAction.ADD_PREFACE)
        assertEquals(countAfterPreface, state.articles.size)

        // Jump to feature expands collapsed chapter and queues deferred jump.
        PublicationOps.applyAction(state, holders, PublicationToolbarAction.JUMP_FEATURE)
        assertEquals("hit:$FEATURE_ARTICLE_ID", state.lastJump)
        val featureJump = state.pendingJump as? PublicationJumpRequest.Article
        assertNotNull(featureJump)
        assertTrue(requireNotNull(featureJump).deferFrame)
        assertNotNull(featureJump.resolve(ShowcaseEngine.PARCHMENT_NATIVE, state.articles, holders))

        // Second jump when already expanded and in issue mode does not defer a frame.
        PublicationOps.applyAction(state, holders, PublicationToolbarAction.JUMP_FEATURE)
        assertFalse(requireNotNull(state.pendingJump).deferFrame)

        // Missing article action handles both fallback and hit paths.
        PublicationOps.applyAction(state, holders, PublicationToolbarAction.JUMP_MISSING)
        assertEquals("fallback:$MISSING_ARTICLE_ID", state.lastJump)
        assertNull(state.pendingJump)

        state.articles =
            PublicationArticleList(
                state.articles.items +
                    PublicationArticle(MISSING_ARTICLE_ID, "Ch9", "9.1", "Found"),
            )
        PublicationOps.applyAction(state, holders, PublicationToolbarAction.JUMP_MISSING)
        assertEquals("hit:$MISSING_ARTICLE_ID", state.lastJump)

        // Toggle million mode on and off, and jump directly to 750k target.
        PublicationOps.applyAction(state, holders, PublicationToolbarAction.JUMP_MILLION)
        assertTrue(state.millionMode)
        assertEquals("jump:$SHOWCASE_MILLION_TARGET", state.lastJump)
        assertTrue(requireNotNull(state.pendingJump).deferFrame)
        assertEquals(
            SHOWCASE_MILLION_TARGET,
            requireNotNull(state.pendingJump).resolve(ShowcaseEngine.FOUNDATION, state.articles, holders),
        )

        PublicationOps.applyAction(state, holders, PublicationToolbarAction.JUMP_MILLION)
        assertFalse(requireNotNull(state.pendingJump).deferFrame)

        // Feature jump while in million mode exits million mode and defers a frame.
        PublicationOps.applyAction(state, holders, PublicationToolbarAction.JUMP_FEATURE)
        assertFalse(state.millionMode)
        assertTrue(requireNotNull(state.pendingJump).deferFrame)

        // Removing Ch2 drops feature article; subsequent feature jump falls back.
        PublicationOps.applyAction(state, holders, PublicationToolbarAction.REMOVE_CH2)
        assertEquals("drop_ch2", state.lastJump)
        PublicationOps.applyAction(state, holders, PublicationToolbarAction.JUMP_FEATURE)
        assertEquals("fallback:$FEATURE_ARTICLE_ID", state.lastJump)
        assertNull(state.pendingJump)

        PublicationOps.applyAction(state, holders, PublicationToolbarAction.TOGGLE_MILLION)
        assertEquals("million_ready", state.lastJump)
        for (engine in ShowcaseEngine.entries) {
            val status = PublicationOps.formatStatus(engine, state, holders)
            assertTrue(status.contains("g3:${engine.code} mode=1M rows=$SHOWCASE_MILLION_ROWS"))
        }

        PublicationOps.applyAction(state, holders, PublicationToolbarAction.TOGGLE_MILLION)
        assertEquals("issue_ready", state.lastJump)
        for (engine in ShowcaseEngine.entries) {
            val status = PublicationOps.formatStatus(engine, state, holders)
            assertTrue(status.contains("g3:${engine.code} mode=issue rows=${state.articles.size}"))
        }
    }

    @Test
    fun tvKeyOpsStepsIssueChaptersAndMillionArchiveAcrossBoundaries() {
        val base = buildPublicationIssue()
        val holders =
            createHolders(
                articles = base,
                nativeMillionFirst = 0,
                foundationMillionFirst = SHOWCASE_MILLION_TARGET,
            )
        val state = PublicationIssueUiState(base)

        assertFalse(
            PublicationTvKeyOps.handleShortcutKey(Key.Spacebar, state, ShowcaseEngine.PARCHMENT_NATIVE, holders),
        )

        // Issue mode chapter stepping forward and backward.
        assertTrue(
            PublicationTvKeyOps.handleShortcutKey(Key.ButtonR1, state, ShowcaseEngine.PARCHMENT_NATIVE, holders),
        )
        assertEquals("chapter:1", state.lastJump)
        val chapterJump = state.pendingJump as? PublicationJumpRequest.Chapter
        assertNotNull(chapterJump)
        assertNotNull(requireNotNull(chapterJump).resolve(ShowcaseEngine.PARCHMENT_NATIVE, state.articles, holders))

        assertTrue(PublicationTvKeyOps.handleShortcutKey(Key.ChannelDown, state, ShowcaseEngine.FOUNDATION, holders))
        assertTrue(state.lastJump.startsWith("chapter:"))

        // Empty issue returns false cleanly.
        val emptyState = PublicationIssueUiState(PublicationArticleList(emptyList()))
        assertFalse(
            PublicationTvKeyOps.handleShortcutKey(Key.ButtonR1, emptyState, ShowcaseEngine.PARCHMENT_VIEW, holders),
        )

        // Million mode: below target jumps to 750k; at target steps by +50k; backward steps by -50k or clamps to 0.
        state.millionMode = true
        assertTrue(
            PublicationTvKeyOps.handleShortcutKey(Key.ChannelUp, state, ShowcaseEngine.PARCHMENT_NATIVE, holders),
        )
        assertEquals("jump:$SHOWCASE_MILLION_TARGET", state.lastJump)
        assertTrue(requireNotNull(state.pendingJump).requestFocus)

        assertTrue(
            PublicationTvKeyOps.handleShortcutKey(Key.ButtonL1, state, ShowcaseEngine.PARCHMENT_NATIVE, holders),
        )
        assertEquals("jump:0", state.lastJump)

        assertTrue(PublicationTvKeyOps.handleShortcutKey(Key.ButtonR1, state, ShowcaseEngine.FOUNDATION, holders))
        assertEquals("jump:${SHOWCASE_MILLION_TARGET + MILLION_STEP_ROWS}", state.lastJump)

        assertTrue(PublicationTvKeyOps.handleShortcutKey(Key.ButtonL1, state, ShowcaseEngine.FOUNDATION, holders))
        assertEquals("jump:${SHOWCASE_MILLION_TARGET - MILLION_STEP_ROWS}", state.lastJump)

        val endHolders = createHolders(base, nativeMillionFirst = SHOWCASE_MILLION_ROWS - 10)
        assertTrue(
            PublicationTvKeyOps.handleShortcutKey(Key.ButtonR1, state, ShowcaseEngine.PARCHMENT_NATIVE, endHolders),
        )
        assertEquals("jump:${SHOWCASE_MILLION_ROWS - 1}", state.lastJump)
    }
}
