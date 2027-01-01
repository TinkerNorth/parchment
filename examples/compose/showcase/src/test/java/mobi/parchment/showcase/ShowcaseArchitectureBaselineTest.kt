// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import mobi.parchment.showcase.data.SHOWCASE_MILLION_ROWS
import mobi.parchment.showcase.data.SHOWCASE_MILLION_TARGET
import mobi.parchment.showcase.domain.CUSTOM_STUDIO_DEFAULT_COLUMNS
import mobi.parchment.showcase.domain.FeedLoadState
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.domain.ShowcaseFoldPosture
import mobi.parchment.showcase.domain.ShowcaseScreen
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
        assertEquals(750_000, SHOWCASE_MILLION_TARGET)
        assertEquals(2, CUSTOM_STUDIO_DEFAULT_COLUMNS)
    }

    @Test
    fun packageBoundariesKeepModelsPortableAndStagesIndependent() {
        val forbidden =
            Regex("""\b(?:BoxWithConstraints|FlowRow|PointerEventPass\.Initial|GlobalScope|runBlocking)\b""")
        val violations = mutableListOf<String>()
        for (file in productionSources()) {
            val lines = file.readLines()
            val owner = lines.single { it.startsWith("package ") }.removePrefix("package ")
            lines.forEachIndexed { index, raw ->
                val code = raw.substringBefore("//").trim()
                val dependency = code.removePrefix("import ")
                val badImport = code.startsWith("import ") && !allowsImport(owner, dependency)
                if (badImport || forbidden.containsMatchIn(code)) {
                    violations += "${file.name}:${index + 1}: $code"
                }
            }
        }
        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }

    @Test
    fun productionFilesStayWithinLineBudget() {
        val violations = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        for (file in productionSources()) {
            seen += file.name
            val lines = file.readLines().size
            val limit = legacyLineCaps[file.name] ?: MAX_PRODUCTION_FILE_LINES
            if (lines > limit) {
                violations += "${file.name}: $lines lines exceeds ceiling $limit"
            } else if (file.name in legacyLineCaps && lines <= MAX_PRODUCTION_FILE_LINES) {
                violations +=
                    "${file.name}: shrunk to $lines lines (<= $MAX_PRODUCTION_FILE_LINES); remove legacy cap"
            }
        }
        for (name in legacyLineCaps.keys - seen) {
            violations += "$name: missing from production sources; remove stale legacy cap"
        }
        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }

    private val root = "mobi.parchment.showcase"
    private val layers = listOf("domain", "data", "ui.theme", "ui.kit", "ui.viewhost", "ui.stages", "ui.shell")
    private val legacyLineCaps =
        mapOf(
            "ShowcaseDatasets.kt" to 556,
            "ShowcaseTvChrome.kt" to 533,
            "ShowcaseAppShell.kt" to 506,
        )

    private fun allowsImport(
        owner: String,
        dependency: String,
    ): Boolean {
        val sourceLayer = layers.indexOfFirst { owner == "$root.$it" || owner.startsWith("$root.$it.") }
        val targetLayer = layers.indexOfFirst { dependency.startsWith("$root.$it.") }
        return when {
            owner.startsWith("$root.domain") ->
                dependency.startsWith("kotlin.") || dependency.startsWith("$root.domain.")
            owner == root || !dependency.startsWith("$root.") || dependency == "$root.R" -> true
            sourceLayer < 0 || targetLayer !in 0..sourceLayer -> false
            sourceLayer == targetLayer && layers[sourceLayer] == "ui.stages" -> dependency.startsWith("$owner.")
            else -> true
        }
    }

    private fun productionSources(): List<File> {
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

        return kotlinFiles
    }

    private companion object {
        const val MAX_PRODUCTION_FILE_LINES: Int = 500
    }
}
