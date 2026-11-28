package com.savyor.app

import com.savyor.app.data.remote.PlatformUrlParser
import com.savyor.app.data.remote.SourcePlatform
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PlatformUrlParserTest {

    @Test
    fun `parses and normalizes instagram reel, reels, and post urls`() {
        val reel = PlatformUrlParser.parseSync(
            "Check this out https://www.instagram.com/reel/DdKXX_mTXLx/?igsh=abc123&utm_source=ig_web_copy_link"
        )
        assertNotNull(reel)
        assertEquals(SourcePlatform.INSTAGRAM, reel!!.platform)
        assertEquals("DdKXX_mTXLx", reel.canonicalId)
        assertEquals("https://www.instagram.com/reel/DdKXX_mTXLx/", reel.canonicalUrl)
        assertEquals("DdKXX_mTXLx", reel.storageKey)

        val reelsPlural = PlatformUrlParser.parseSync("https://m.instagram.com/reels/DgIMvyTCMzi/?hl=en")
        assertNotNull(reelsPlural)
        assertEquals(SourcePlatform.INSTAGRAM, reelsPlural!!.platform)
        assertEquals("https://www.instagram.com/reel/DgIMvyTCMzi/", reelsPlural.canonicalUrl)

        val post = PlatformUrlParser.parseSync("https://instagram.com/p/C3x9L0PqR_1/?utm_medium=copy_link")
        assertNotNull(post)
        assertEquals(SourcePlatform.INSTAGRAM, post!!.platform)
        assertEquals("C3x9L0PqR_1", post.canonicalId)
        assertEquals("https://www.instagram.com/p/C3x9L0PqR_1/", post.canonicalUrl)
    }

    @Test
    fun `parses tiktok canonical urls and resolves vm and vt short redirects`() = runBlocking {
        val direct = PlatformUrlParser.parseSync(
            "https://www.tiktok.com/@chef_alex/video/7345678901234567890?is_from_webapp=1&sender_device=pc"
        )
        assertNotNull(direct)
        assertEquals(SourcePlatform.TIKTOK, direct!!.platform)
        assertEquals("7345678901234567890", direct.canonicalId)
        assertEquals("https://www.tiktok.com/@chef_alex/video/7345678901234567890", direct.canonicalUrl)
        assertEquals("tt_7345678901234567890", direct.storageKey)

        val mobile = PlatformUrlParser.parseSync("https://m.tiktok.com/v/7345678901234567890.html")
        assertNotNull(mobile)
        assertEquals("tt_7345678901234567890", mobile!!.storageKey)

        // Short link vm.tiktok.com resolved via mock HTTP 301/302 redirect
        val resolvedVm = PlatformUrlParser.resolveAndParse(
            "Watch this clip https://vm.tiktok.com/ZM6abcXYZ/"
        ) { shortUrl ->
            assertTrue(shortUrl.contains("vm.tiktok.com"))
            "https://www.tiktok.com/@chef_alex/video/7345678901234567890?u_code=0"
        }
        assertNotNull(resolvedVm)
        assertEquals(SourcePlatform.TIKTOK, resolvedVm!!.platform)
        assertEquals("7345678901234567890", resolvedVm.canonicalId)
        assertEquals(direct.dedupKey, resolvedVm.dedupKey)
        assertEquals(direct.storageKey, resolvedVm.storageKey)

        // Short link vt.tiktok.com
        val resolvedVt = PlatformUrlParser.resolveAndParse("https://vt.tiktok.com/ZSN987654/") {
            "https://www.tiktok.com/@dev_creator/video/7400000000000000001"
        }
        assertNotNull(resolvedVt)
        assertEquals("tt_7400000000000000001", resolvedVt!!.storageKey)
    }

    @Test
    fun `parses and deduplicates youtube shorts and all watch url variants`() {
        val shorts = PlatformUrlParser.parseSync("https://www.youtube.com/shorts/dQw4w9WgXcQ?feature=share")
        assertNotNull(shorts)
        assertEquals(SourcePlatform.YOUTUBE_SHORT, shorts!!.platform)
        assertEquals("dQw4w9WgXcQ", shorts.canonicalId)
        assertEquals("https://www.youtube.com/shorts/dQw4w9WgXcQ", shorts.canonicalUrl)
        assertEquals("yt_dQw4w9WgXcQ", shorts.storageKey)

        val watch = PlatformUrlParser.parseSync("https://www.youtube.com/watch?v=9hE5-98ZeCg&t=124s&si=xyz")
        val shortShare = PlatformUrlParser.parseSync("https://youtu.be/9hE5-98ZeCg?si=abc123&t=45")
        val mobileWatch = PlatformUrlParser.parseSync("https://m.youtube.com/watch?list=PL123&v=9hE5-98ZeCg&t=12")

        assertNotNull(watch)
        assertNotNull(shortShare)
        assertNotNull(mobileWatch)

        assertEquals(SourcePlatform.YOUTUBE_VIDEO, watch!!.platform)
        assertEquals(SourcePlatform.YOUTUBE_VIDEO, shortShare!!.platform)
        assertEquals(SourcePlatform.YOUTUBE_VIDEO, mobileWatch!!.platform)

        assertEquals("9hE5-98ZeCg", watch.canonicalId)
        assertEquals(watch.canonicalId, shortShare.canonicalId)
        assertEquals(watch.canonicalId, mobileWatch.canonicalId)
        assertEquals("https://www.youtube.com/watch?v=9hE5-98ZeCg", watch.canonicalUrl)
        assertEquals(watch.canonicalUrl, shortShare.canonicalUrl)
        assertEquals(watch.canonicalUrl, mobileWatch.canonicalUrl)
        assertEquals(watch.dedupKey, shortShare.dedupKey)
        assertEquals(watch.dedupKey, mobileWatch.dedupKey)
        assertEquals(watch.storageKey, shortShare.storageKey)
    }

    @Test
    fun `rejects unsupported domains`() = runBlocking {
        assertNull(PlatformUrlParser.resolveAndParse("https://x.com/user/status/123456"))
        assertNull(PlatformUrlParser.resolveAndParse("hello world without links"))
    }
}
