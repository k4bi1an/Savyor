package com.savyor.app

import com.savyor.app.data.local.ReminderPreferences
import com.savyor.app.data.local.entity.ReelEntity
import com.savyor.app.work.ReminderScheduler
import com.savyor.app.work.ReminderWorker
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ReminderSystemTest {

    private fun makeReel(
        shortcode: String,
        status: String = "UNREAD",
        isStarred: Boolean = false,
        createdAt: Long = 1_000L,
        title: String = "Title $shortcode",
        useWhen: String = "",
        category: String = "Other"
    ): ReelEntity = ReelEntity(
        shortcode = shortcode,
        originalUrl = "https://www.instagram.com/reel/$shortcode/",
        cleanUrl = "https://www.instagram.com/reel/$shortcode/",
        title = title,
        useWhen = useWhen,
        category = category,
        status = status,
        processingState = if (status == "FAILED") "FAILED" else "COMPLETED",
        isStarred = isStarred,
        createdAt = createdAt
    )

    @Test
    fun testReminderPreferencesDefaultsAndValidation() {
        val prefs = ReminderPreferences(ReminderPreferences.InMemoryKeyValueStore())

        assertFalse(prefs.enabled)
        assertEquals(24, prefs.intervalHours)
        assertEquals(19, prefs.preferredHour)
        assertFalse(prefs.includeStarredOnly)
        assertTrue(prefs.quietHoursEnabled)
        assertEquals(0L, prefs.lastReminderSentMs)
        assertFalse(prefs.isSnoozed(10_000L))

        prefs.enabled = true
        prefs.intervalHours = 48
        prefs.preferredHour = 25 // clamps to 23
        prefs.includeStarredOnly = true
        prefs.quietHoursEnabled = false
        prefs.lastReminderSentMs = 123_456L

        assertTrue(prefs.enabled)
        assertEquals(48, prefs.intervalHours)
        assertEquals(23, prefs.preferredHour)
        assertTrue(prefs.includeStarredOnly)
        assertFalse(prefs.quietHoursEnabled)
        assertEquals(123_456L, prefs.lastReminderSentMs)

        // Invalid interval snaps to nearest valid value (12, 24, 48, 72, 168)
        prefs.intervalHours = 10
        assertEquals(12, prefs.intervalHours)
        prefs.intervalHours = 150
        assertEquals(168, prefs.intervalHours)

        // Snooze check
        val now = 1_000_000L
        prefs.snoozeForHours(24, nowMs = now)
        assertTrue(prefs.isSnoozed(now + 1_000L))
        assertFalse(prefs.isSnoozed(now + 24L * 3_600_000L + 1L))
        prefs.clearSnooze()
        assertFalse(prefs.isSnoozed(now + 1_000L))
    }

    @Test
    fun testQuietHoursLogic() {
        val quietHours = listOf(22, 23, 0, 1, 4, 7)
        for (h in quietHours) {
            assertTrue("Hour $h should be quiet", ReminderWorker.isWithinQuietHours(h, true))
            assertFalse("Hour $h should not be quiet when disabled", ReminderWorker.isWithinQuietHours(h, false))
        }

        val activeHours = listOf(8, 9, 12, 19, 21)
        for (h in activeHours) {
            assertFalse("Hour $h should be active", ReminderWorker.isWithinQuietHours(h, true))
        }
    }

    @Test
    fun testShouldSendReminderGating() {
        val prefs = ReminderPreferences(ReminderPreferences.InMemoryKeyValueStore())
        val zone = ZoneId.of("UTC")
        val activeNow = ZonedDateTime.of(2026, 12, 15, 19, 0, 0, 0, zone)
        val quietNow = ZonedDateTime.of(2026, 12, 15, 23, 30, 0, 0, zone)

        // Disabled by default
        assertFalse(ReminderWorker.shouldSendReminder(prefs, activeNow))
        assertTrue(ReminderWorker.shouldSendReminder(prefs, activeNow, force = true))

        prefs.enabled = true
        assertTrue(ReminderWorker.shouldSendReminder(prefs, activeNow))

        // Quiet hours
        assertFalse(ReminderWorker.shouldSendReminder(prefs, quietNow))
        prefs.quietHoursEnabled = false
        assertTrue(ReminderWorker.shouldSendReminder(prefs, quietNow))
        prefs.quietHoursEnabled = true

        // Snoozed
        val activeMs = activeNow.toInstant().toEpochMilli()
        prefs.snoozeForHours(24, nowMs = activeMs)
        assertFalse(ReminderWorker.shouldSendReminder(prefs, activeNow))
        prefs.clearSnooze()

        // Too soon after last sent
        prefs.intervalHours = 24
        prefs.lastReminderSentMs = activeMs - (10L * 3_600_000L)
        assertFalse(ReminderWorker.shouldSendReminder(prefs, activeNow))

        // Enough time elapsed (within 15-min tolerance)
        prefs.lastReminderSentMs = activeMs - (23L * 3_600_000L + 50L * 60_000L)
        assertTrue(ReminderWorker.shouldSendReminder(prefs, activeNow))
    }

    @Test
    fun testHighlightReelSelectionPrioritizesStarredThenOldestUnread() {
        val reviewed = makeReel("rev1", status = "REVIEWED", isStarred = true, createdAt = 100L)
        val failed = makeReel("fail1", status = "FAILED", isStarred = true, createdAt = 200L)
        assertNull(ReminderWorker.selectHighlightReel(listOf(reviewed, failed), includeStarredOnly = false))

        val unreadNew = makeReel("u_new", status = "UNREAD", isStarred = false, createdAt = 5_000L)
        val unreadOld = makeReel("u_old", status = "UNREAD", isStarred = false, createdAt = 1_000L)
        val starredNew = makeReel("s_new", status = "UNREAD", isStarred = true, createdAt = 6_000L)
        val starredOld = makeReel("s_old", status = "UNREAD", isStarred = true, createdAt = 2_000L)

        // Starred unread wins over older non-starred unread; oldest starred wins
        val sel1 = ReminderWorker.selectHighlightReel(
            listOf(reviewed, unreadNew, unreadOld, starredNew, starredOld),
            includeStarredOnly = false
        )
        assertNotNull(sel1)
        assertEquals(4, sel1!!.totalCount)
        assertEquals(2, sel1.starredCount)
        assertEquals("s_old", sel1.highlightReel.shortcode)

        // Without starred reels, oldest unread wins
        val sel2 = ReminderWorker.selectHighlightReel(
            listOf(unreadNew, unreadOld),
            includeStarredOnly = false
        )
        assertNotNull(sel2)
        assertEquals("u_old", sel2!!.highlightReel.shortcode)

        // includeStarredOnly skips non-starred unread
        assertNull(ReminderWorker.selectHighlightReel(listOf(unreadNew, unreadOld), includeStarredOnly = true))
    }

    @Test
    fun testFormatNotificationContent() {
        val reel = makeReel(
            shortcode = "abc123",
            isStarred = true,
            title = "5-Minute Mobility Routine",
            useWhen = "Before morning workouts"
        )
        val selection = com.savyor.app.work.ReminderSelection(
            totalCount = 3,
            starredCount = 1,
            highlightReel = reel
        )

        val content = ReminderWorker.formatNotificationContent(selection)
        assertEquals("3 Unread Reels waiting", content.title)
        assertEquals("5-Minute Mobility Routine — Before morning workouts", content.collapsedText)
        assertTrue(content.expandedText.contains("★ 5-Minute Mobility Routine"))
        assertTrue(content.expandedText.contains("Use when: Before morning workouts"))
        assertTrue(content.expandedText.contains("+2 more unread in your library"))
        assertEquals("abc123", content.shortcode)
    }

    @Test
    fun testComputeInitialDelayMs() {
        val zone = ZoneId.of("UTC")
        val morning = ZonedDateTime.of(2026, 12, 15, 10, 0, 0, 0, zone)
        val delaySameDay = ReminderScheduler.computeInitialDelayMs(preferredHour = 19, now = morning)
        assertEquals(9L * 3_600_000L, delaySameDay)

        val evening = ZonedDateTime.of(2026, 12, 15, 20, 0, 0, 0, zone)
        val delayNextDay = ReminderScheduler.computeInitialDelayMs(preferredHour = 19, now = evening)
        assertEquals(23L * 3_600_000L, delayNextDay)
    }
}
