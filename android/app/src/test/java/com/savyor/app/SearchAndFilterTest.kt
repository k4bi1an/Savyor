package com.savyor.app

import com.savyor.app.data.local.entity.ReelEntity
import com.savyor.app.ui.screens.library.DateFilter
import com.savyor.app.ui.screens.library.PlatformFilter
import com.savyor.app.ui.screens.library.SearchAndFilterHelper
import com.savyor.app.ui.screens.library.SearchMode
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class SearchAndFilterTest {

    private val reels = listOf(
        ReelEntity(
            shortcode = "R1",
            originalUrl = "https://www.instagram.com/reel/R1/",
            cleanUrl = "https://www.instagram.com/reel/R1/",
            creator = "Chef Kenji",
            creatorUsername = "kenji_cooks",
            title = "Crispy Garlic Chili Oil",
            summary = "Slow infuse chili flakes and garlic.",
            userNote = "Use neutral grapeseed oil",
            transcript = "[0:00] Heat oil to 180C"
        ),
        ReelEntity(
            shortcode = "R2",
            originalUrl = "https://www.instagram.com/reel/R2/",
            cleanUrl = "https://www.instagram.com/reel/R2/",
            creator = "Uniqlo Stylist",
            creatorUsername = "menswear_daily",
            title = "Expensive Uniqlo Outfits",
            summary = "Airism tees paired with pleated trousers.",
            userNote = "Mentioned kenji_cooks in comment",
            transcript = "[0:00] Size up on the boxy tee"
        )
    )

    @Test
    fun testAtUsernameFiltersStrictlyByCreator() {
        val mode = SearchAndFilterHelper.parseSearchMode("@kenji")
        assertTrue(mode is SearchMode.Creator)
        assertEquals("kenji", (mode as SearchMode.Creator).handle)

        val matched = reels.filter { SearchAndFilterHelper.matchesCreatorFilter(it, mode.handle) }
        assertEquals(1, matched.size)
        assertEquals("R1", matched.first().shortcode)
    }

    @Test
    fun testPlainKeywordsMatchTitlesNotesAndTranscripts() {
        assertTrue(SearchAndFilterHelper.parseSearchMode("grapeseed") is SearchMode.General)

        val noteMatches = reels.filter { SearchAndFilterHelper.matchesPlainKeyword(it, "grapeseed") }
        assertEquals(listOf("R1"), noteMatches.map { it.shortcode })

        val transcriptMatches = reels.filter { SearchAndFilterHelper.matchesPlainKeyword(it, "boxy tee") }
        assertEquals(listOf("R2"), transcriptMatches.map { it.shortcode })

        val titleMatches = reels.filter { SearchAndFilterHelper.matchesPlainKeyword(it, "Uniqlo") }
        assertEquals(listOf("R2"), titleMatches.map { it.shortcode })
    }

    @Test
    fun testCustomDateFiltersMatchSingleDayAndRange() {
        val d1 = LocalDate.of(2026, 11, 10)
        val d2 = LocalDate.of(2026, 11, 15)
        val single = DateFilter.SingleDay(d1.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        val range = DateFilter.Range(
            d1.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            d2.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )

        val onD1 = d1.atTime(14, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val onD2 = d2.atTime(9, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val outside = LocalDate.of(2026, 11, 20).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

        assertTrue(single.matches(onD1))
        assertFalse(single.matches(onD2))
        assertTrue(range.matches(onD1))
        assertTrue(range.matches(onD2))
        assertFalse(range.matches(outside))
    }

    @Test
    fun testPlatformFilterMatchesInstagramTikTokAndYouTube() {
        val ig = reels[0].copy(shortcode = "IG1", sourcePlatform = "INSTAGRAM")
        val tt = reels[0].copy(
            shortcode = "tt_1",
            sourcePlatform = "TIKTOK",
            cleanUrl = "https://www.tiktok.com/@chef/video/123"
        )
        val ytShort = reels[0].copy(
            shortcode = "yt_s1",
            sourcePlatform = "YOUTUBE_SHORT",
            cleanUrl = "https://www.youtube.com/shorts/abc12345"
        )
        val ytVid = reels[0].copy(
            shortcode = "yt_v1",
            sourcePlatform = "YOUTUBE_VIDEO",
            cleanUrl = "https://www.youtube.com/watch?v=xyz98765"
        )
        val all = listOf(ig, tt, ytShort, ytVid)

        assertEquals(4, all.count { PlatformFilter.ALL.matches(it) })
        assertEquals(listOf("IG1"), all.filter { PlatformFilter.INSTAGRAM.matches(it) }.map { it.shortcode })
        assertEquals(listOf("tt_1"), all.filter { PlatformFilter.TIKTOK.matches(it) }.map { it.shortcode })
        assertEquals(listOf("yt_s1", "yt_v1"), all.filter { PlatformFilter.YOUTUBE.matches(it) }.map { it.shortcode })
    }
}
