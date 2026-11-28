package com.savyor.app

import com.savyor.app.data.remote.YtDlpEngine
import com.savyor.app.ui.screens.detail.stripLeadingListPrefix
import com.savyor.app.work.DailyUpdateCheckWorker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class V21FeaturesUnitTest {

    @Test
    fun `stripLeadingListPrefix removes single and nested numeric prefixes without harming plain text`() {
        assertEquals("Arrows on every button", stripLeadingListPrefix("1. Arrows on every button"))
        assertEquals("Little dots between words", stripLeadingListPrefix("2) Little dots between words"))
        assertEquals("Overusing eyebrows", stripLeadingListPrefix("(3) Overusing eyebrows"))
        assertEquals("Nested prefix", stripLeadingListPrefix("1. 2. Nested prefix"))
        assertEquals("Bullet item", stripLeadingListPrefix("• Bullet item"))
        assertEquals("Costs 12 dollars", stripLeadingListPrefix("Costs 12 dollars"))
        assertEquals("24 hours minimum rest", stripLeadingListPrefix("24 hours minimum rest"))
    }

    @Test
    fun `daily update check computes next local midnight across timezones`() {
        val tokyoNow = ZonedDateTime.of(2026, 11, 27, 23, 50, 0, 0, ZoneId.of("Asia/Tokyo"))
        val delayMs = DailyUpdateCheckWorker.computeDelayToNextLocalMidnightMs(tokyoNow)
        // 23:50 -> 00:05 is 15 minutes = 900,000 ms
        assertEquals(15L * 60L * 1000L, delayMs)

        val nyMorning = ZonedDateTime.of(2026, 11, 27, 8, 0, 0, 0, ZoneId.of("America/New_York"))
        val nyDelayMs = DailyUpdateCheckWorker.computeDelayToNextLocalMidnightMs(nyMorning)
        // 08:00 -> 00:05 next day is 16h 5m = 57,900,000 ms
        assertEquals((16L * 60L + 5L) * 60L * 1000L, nyDelayMs)

        assertTrue(DailyUpdateCheckWorker.isNewLocalDay("2026-11-26", "2026-11-27"))
        assertTrue(DailyUpdateCheckWorker.isNewLocalDay("", "2026-11-27"))
        assertFalse(DailyUpdateCheckWorker.isNewLocalDay("2026-11-27", "2026-11-27"))
    }

    @Test
    fun `carousel HTML extractor returns distinct slides without duplicating different CDN hosts`() {
        val slidesJson = """
            {"contextJSON":"{\"gql_data\":{\"shortcode_media\":{\"edge_sidecar_to_children\":{\"edges\":[
                {\"node\":{\"display_url\":\"https://scontent-sin6-1.cdninstagram.com/v/t51.29350-15/slide_one.jpg?_nc_ht=scontent-sin6-1\"}},
                {\"node\":{\"display_url\":\"https://scontent-bom2-1.cdninstagram.com/v/t51.29350-15/slide_one.jpg?stp=dst-jpg_e35\"}},
                {\"node\":{\"display_url\":\"https://scontent-sin6-1.cdninstagram.com/v/t51.29350-15/slide_two.jpg\"}},
                {\"node\":{\"display_url\":\"https://scontent-sin6-1.cdninstagram.com/v/t51.29350-15/slide_three.jpg\"}}
            ]}}}}"}
        """.trimIndent()
        val html = "<html><script>$slidesJson</script><img src=\"https://scontent.cdninstagram.com/v/t51.29350-15/unrelated_footer.jpg\"/></html>"
        val (images, _, _) = YtDlpEngine.extractInstagramPostMediaFromHtml(html)
        assertEquals(3, images.size)
        assertTrue(images.any { it.contains("slide_one.jpg") })
        assertTrue(images.any { it.contains("slide_two.jpg") })
        assertTrue(images.any { it.contains("slide_three.jpg") })
        assertFalse(images.any { it.contains("unrelated_footer.jpg") })
    }
}
