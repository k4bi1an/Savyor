package com.savyor.app

import com.savyor.app.ui.screens.detail.StatusAutoReviewGuard
import org.junit.Assert.*
import org.junit.Test

class StatusAutoReviewGuardTest {

    @Test
    fun `opening unread item auto marks reviewed once and never overwrites manual unread`() {
        val guard = StatusAutoReviewGuard()
        val reelId = "REEL_ABC_1"

        // First entry on a completed UNREAD reel -> transitions once
        assertTrue(guard.shouldAutoMarkReviewed(reelId, "COMPLETED", "UNREAD"))

        // Subsequent recompositions on the same visit must NOT trigger again
        assertFalse(guard.shouldAutoMarkReviewed(reelId, "COMPLETED", "UNREAD"))
        assertFalse(guard.shouldAutoMarkReviewed(reelId, "COMPLETED", "REVIEWED"))

        // User manually reverts status back to UNREAD via dropdown
        guard.recordManualStatusChange(reelId)

        // Even if Room emits UNREAD and triggers recomposition, it MUST stay UNREAD
        assertFalse(guard.shouldAutoMarkReviewed(reelId, "COMPLETED", "UNREAD"))
        assertFalse(guard.shouldAutoMarkReviewed(reelId, "COMPLETED", "TRIED"))
    }

    @Test
    fun `incomplete reel does not auto mark reviewed prematurely`() {
        val guard = StatusAutoReviewGuard()
        assertFalse(guard.shouldAutoMarkReviewed("REEL_PROC", "ANALYZING", "PROCESSING"))
        assertFalse(guard.shouldAutoMarkReviewed("REEL_PROC", "QUEUED", "UNREAD"))
        // Once completed, it transitions once
        assertTrue(guard.shouldAutoMarkReviewed("REEL_PROC", "COMPLETED", "UNREAD"))
        assertFalse(guard.shouldAutoMarkReviewed("REEL_PROC", "COMPLETED", "UNREAD"))
    }
}
