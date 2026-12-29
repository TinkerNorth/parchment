// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusScopeFsmTest {
    @Test
    fun dismissingNestedOverlayKeepsParentIsolated() {
        val photo = FocusScopeFsm().pushModal()
        val controls = photo.armControls(fromTrigger = true).pushModal()
        val returned = controls.popModal()
        assertTrue(returned.isModalActive)
        assertTrue(returned.returnToTrigger)
        assertFalse(returned.finishControls().returnToTrigger)
        assertFalse(returned.popModal().isModalActive)
    }

    @Test
    fun menuOpenReplacesStaleTriggerAndRepeatedCloseIsHarmless() {
        val state = FocusScopeFsm().armControls(fromTrigger = true).popModal().armControls(fromTrigger = false)
        assertFalse(state.returnToTrigger)
        assertFalse(
            state
                .pushModal()
                .popModal()
                .popModal()
                .isModalActive,
        )
    }
}
