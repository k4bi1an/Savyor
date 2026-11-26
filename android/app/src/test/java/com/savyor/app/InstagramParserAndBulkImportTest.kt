package com.savyor.app

import com.savyor.app.data.remote.InstagramExportParser
import com.savyor.app.work.BulkImportRunner
import com.savyor.app.work.WorkManagerScheduler
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class InstagramParserAndBulkImportTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun testPostUrlNormalizationStripsQueryAndPreservesPath() {
        val pair = WorkManagerScheduler.normalizeInstagramUrl(
            "https://www.instagram.com/p/DfCiM9hCGUr/?avpt=12345&igsh=abc"
        )
        assertNotNull(pair)
        assertEquals("DfCiM9hCGUr", pair!!.first)
        assertEquals("https://www.instagram.com/p/DfCiM9hCGUr/", pair.second)

        val reelPair = WorkManagerScheduler.normalizeInstagramUrl(
            "https://instagram.com/reels/XYZ123/?utm_source=ig_web_copy_link"
        )
        assertEquals("XYZ123", reelPair!!.first)
        assertEquals("https://www.instagram.com/reel/XYZ123/", reelPair.second)
    }

    @Test
    fun testParseSavedPostsJsonHtmlAndZipWithDeduplication() {
        val json = """
            {
              "saved_saved_media": [
                {
                  "title": "Chef Post",
                  "string_map_data": {
                    "Saved on": {
                      "href": "https://www.instagram.com/p/DfCiM9hCGUr/?avpt=1",
                      "timestamp": 1732500000
                    }
                  }
                },
                {
                  "title": "Duplicate Post",
                  "string_map_data": {
                    "Saved on": {
                      "href": "https://www.instagram.com/p/DfCiM9hCGUr/",
                      "timestamp": 1732500001
                    }
                  }
                },
                {
                  "title": "Already Saved Reel",
                  "string_map_data": {
                    "Saved on": {
                      "href": "https://www.instagram.com/reel/EXISTING1/",
                      "timestamp": 1732500002
                    }
                  }
                }
              ]
            }
        """.trimIndent()

        val existing = setOf("EXISTING1")
        val jsonItems = InstagramExportParser.parseSavedPostsJson(json, existing)
        assertEquals(2, jsonItems.size)
        assertEquals("DfCiM9hCGUr", jsonItems[0].shortcode)
        assertFalse(jsonItems[0].alreadySaved)
        assertEquals("EXISTING1", jsonItems[1].shortcode)
        assertTrue(jsonItems[1].alreadySaved)

        val html = """
            <html><body>
              <a href="https://www.instagram.com/reel/HTML_REEL_1/?igsh=xyz">Saved 1</a>
              <a href="https://www.instagram.com/p/HTML_POST_2/">Saved 2</a>
            </body></html>
        """.trimIndent()
        val htmlItems = InstagramExportParser.parseSavedPostsHtml(html, existing)
        assertEquals(listOf("HTML_REEL_1", "HTML_POST_2"), htmlItems.map { it.shortcode })

        // Zip export combining JSON + HTML
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("saved/saved_posts.json"))
            zos.write(json.toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("saved/saved_posts.html"))
            zos.write(html.toByteArray())
            zos.closeEntry()
        }
        val zipItems = InstagramExportParser.parseFromZipStream(baos.toByteArray().inputStream(), existing)
        assertEquals(4, zipItems.size)
    }

    @Test
    fun testBulkImportRunnerIsSequentialEnforces20sCooldownAndPausesOn429() = runBlocking {
        val urls = listOf(
            "https://www.instagram.com/reel/A1/",
            "https://www.instagram.com/p/B2/",
            "https://www.instagram.com/reel/C3/"
        )
        val processed = mutableListOf<String>()
        val cooldowns = mutableListOf<Long>()
        var activeConcurrent = 0
        var maxConcurrent = 0

        val runner = BulkImportRunner(
            processItem = { url ->
                activeConcurrent++
                maxConcurrent = maxOf(maxConcurrent, activeConcurrent)
                processed.add(url)
                activeConcurrent--
                if (url.contains("/B2/")) {
                    BulkImportRunner.ItemOutcome.Failed(isRateLimit429 = true, reason = "HTTP 429")
                } else {
                    BulkImportRunner.ItemOutcome.Success
                }
            },
            delayFn = { ms -> cooldowns.add(ms) },
            cooldownMs = 20_000L
        )

        val summary = runner.runSequentially(urls)
        assertEquals(1, maxConcurrent)
        assertTrue("Must pause immediately on HTTP 429", summary.pausedOn429)
        assertEquals(1, summary.completedCount)
        assertEquals(listOf("https://www.instagram.com/p/B2/", "https://www.instagram.com/reel/C3/"), summary.remainingUrls)
        assertEquals(listOf(20_000L), cooldowns)
        assertEquals(2, processed.size)
    }
}
