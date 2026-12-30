// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark.compose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TrialDataTest {
    @Test
    fun appendedDatasetRetainsIdsAndRejectsAliases() {
        val original = TrialData(10_000)
        val appended = TrialData(11_000)
        for (index in 0 until appended.itemCount) {
            val id = appended.idAt(index)
            assertEquals(index, appended.positionForStableId(id))
            if (index < original.itemCount) {
                assertEquals(id, original.idAt(index))
            } else {
                assertEquals(-1, original.positionForStableId(id))
            }
            assertEquals((60 + (index * 37) % 121) / 100f, TrialData.ratio(index))
        }
        assertEquals(-1, original.positionForStableId(-1))
        assertEquals(-1, original.positionForStableId(original.idAt(15) + (1L shl 32)))
        assertThrows(IllegalArgumentException::class.java) { original.idAt(-1) }
        assertThrows(IllegalArgumentException::class.java) { original.idAt(original.itemCount) }
    }
}
