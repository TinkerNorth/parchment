// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

internal class ShowcaseArchitectureBaselineTest {
    @Test
    fun screenEnumCodesAndLabelsAreUniqueAndRoundTrip() {
        val screens = ShowcaseScreen.entries
        assertTrue("Showcase must expose at least home + 7 stages", screens.size >= 8)

        val codes = screens.map { it.code }
        val labels = screens.map { it.label }
        assertEquals("Screen codes must be unique", codes.size, codes.toSet().size)
        assertEquals("Screen labels must be unique", labels.size, labels.toSet().size)

        for (screen in screens) {
            assertFalse("Screen code must not be blank", screen.code.isBlank())
            assertFalse("Screen label must not be blank", screen.label.isBlank())
            assertEquals(screen, ShowcaseScreen.fromCode(screen.code))
        }
        assertEquals(ShowcaseScreen.HOME, ShowcaseScreen.fromCode(null))
        assertEquals(ShowcaseScreen.HOME, ShowcaseScreen.fromCode("unknown-stage"))
    }

    @Test
    fun engineEnumCyclesAcrossAllEnginesAndRoundTrips() {
        val engines = ShowcaseEngine.entries
        assertEquals(3, engines.size)
        assertEquals(engines.size, engines.map { it.code }.toSet().size)

        for (engine in engines) {
            assertEquals(engine, ShowcaseEngine.fromCode(engine.code))
        }
        assertEquals(ShowcaseEngine.PARCHMENT_NATIVE, ShowcaseEngine.fromCode(null))
        assertEquals(ShowcaseEngine.PARCHMENT_NATIVE, ShowcaseEngine.fromCode("invalid"))
        assertEquals(ShowcaseEngine.PARCHMENT_VIEW, ShowcaseEngine.PARCHMENT_NATIVE.next())
        assertEquals(ShowcaseEngine.FOUNDATION, ShowcaseEngine.PARCHMENT_VIEW.next())
        assertEquals(ShowcaseEngine.PARCHMENT_NATIVE, ShowcaseEngine.FOUNDATION.next())
    }

    @Test
    fun loadStateAndFoldPostureRoundTripCleanly() {
        for (state in FeedLoadState.entries) {
            assertEquals(state, FeedLoadState.fromCode(state.code))
        }
        assertEquals(FeedLoadState.READY, FeedLoadState.fromCode(null))
        assertEquals(FeedLoadState.READY, FeedLoadState.fromCode("unknown"))

        val postures = ShowcaseFoldPosture.entries
        assertEquals(postures.size, postures.map { it.code }.toSet().size)
        assertEquals(setOf("flat", "book", "tabletop"), postures.map { it.code }.toSet())
    }

    @Test
    fun millionRowAndGridBaselineConstantsAreConsistent() {
        assertEquals(1_000_000, SHOWCASE_MILLION_ROWS)
        assertTrue(SHOWCASE_MILLION_TARGET in 1 until SHOWCASE_MILLION_ROWS)
        assertTrue(CUSTOM_STUDIO_DEFAULT_COLUMNS >= 1)
    }

    @Test
    fun showcaseProductionSourcesForbidGlobalScopeAndRunBlocking() {
        val candidateDirs =
            listOf(
                File("src/main/java/mobi/parchment/showcase"),
                File("examples/compose/showcase/src/main/java/mobi/parchment/showcase"),
            )
        val sourceDir = candidateDirs.firstOrNull { it.isDirectory }
        assertTrue("Expected showcase main source directory in $candidateDirs", sourceDir != null)

        val kotlinFiles =
            requireNotNull(sourceDir)
                .walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .toList()
        assertTrue("Expected showcase Kotlin sources under $sourceDir", kotlinFiles.isNotEmpty())

        val violations = mutableListOf<String>()
        for (file in kotlinFiles) {
            file.readLines().forEachIndexed { idx, rawLine ->
                val line = rawLine.substringBefore("//")
                if ("GlobalScope." in line || "runBlocking(" in line || "runBlocking {" in line) {
                    violations += "${file.name}:${idx + 1}: ${rawLine.trim()}"
                }
            }
        }
        val message = "Forbidden coroutine primitives in showcase main sources:\n${violations.joinToString("\n")}"
        assertTrue(message, violations.isEmpty())
    }
}
