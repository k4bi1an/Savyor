package com.savyor.app

import com.savyor.app.data.remote.GeminiPromptBuilder
import com.savyor.app.data.remote.YtDlpEngine
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class YtDlpAndPromptTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun testYtDlpOptionsNeverPassFfmpegLocationAndUseProgressiveFormats() {
        val fastOpts = YtDlpEngine.buildDownloadOptions("/tmp/out.%(ext)s", isSlowMobileData = false)
        assertFalse(fastOpts.any { it.first.contains("ffmpeg", ignoreCase = true) })
        val fastFmt = fastOpts.first { it.first == "-f" }.second!!
        assertFalse("Must not use + split muxing", fastFmt.contains("+"))
        assertTrue(fastFmt.contains("b[ext=mp4]"))

        val mobileOpts = YtDlpEngine.buildDownloadOptions("/tmp/out.%(ext)s", isSlowMobileData = true)
        assertFalse(mobileOpts.any { it.first.contains("ffmpeg", ignoreCase = true) })
        val mobileFmt = mobileOpts.first { it.first == "-f" }.second!!
        assertTrue(mobileFmt.startsWith("b[height<=480][ext=mp4]"))
        assertFalse(mobileFmt.contains("+"))
    }

    @Test
    fun testNonFatalFfmpegLocationWarningIgnoredWhenValidMp4Exists() {
        val mp4 = tempFolder.newFile("valid.mp4").apply { writeBytes(ByteArray(1024) { 1 }) }
        val empty = tempFolder.newFile("empty.mp4")

        assertTrue(
            YtDlpEngine.isNonFatalFfmpegWarningWithValidOutput(
                "WARNING: ffmpeg-location /data/user/0/com.savyor.app/no_ffmpeg does not exist!",
                mp4
            )
        )
        assertFalse(
            YtDlpEngine.isNonFatalFfmpegWarningWithValidOutput(
                "WARNING: ffmpeg-location missing",
                empty
            )
        )
        assertFalse(
            YtDlpEngine.isNonFatalFfmpegWarningWithValidOutput(
                "ERROR: Video unavailable",
                mp4
            )
        )
    }

    @Test
    fun testCleanYtDlpErrorAndEmbedHtmlMediaExtractors() {
        val cleaned = YtDlpEngine.cleanYtDlpErrorMessage(
            "WARNING: ffmpeg-location /data/app/lib/arm64/libffmpeg.so does not exist. Please install ffmpeg.\nERROR: [Instagram] XYZ: Post requires login"
        )
        assertFalse(cleaned.contains("ffmpeg-location", ignoreCase = true))
        assertTrue(cleaned.contains("Post requires login"))

        val htmlWithEmbedAndReversedMeta = """
            <html>
              <head>
                <meta content="https://scontent.cdninstagram.com/v/cover_reversed.jpg?stp=dst" property="og:image" />
                <meta content="Quick tutorial caption" property="og:description" />
              </head>
              <body>
                <img class="EmbeddedMediaImage" src="https://scontent.cdninstagram.com/v/slide_1.jpg&amp;oe=123" />
                <script>window.__data = {"video_url":"https:\/\/scontent.cdninstagram.com\/v\/clip.mp4\u0026dl=1","username":"motion_lab"};</script>
              </body>
            </html>
        """.trimIndent()
        val (imgs, caption, creator) = YtDlpEngine.extractInstagramPostMediaFromHtml(htmlWithEmbedAndReversedMeta)
        assertTrue(imgs.any { it.contains("slide_1.jpg&oe=123") })
        assertEquals("Quick tutorial caption", caption)
        assertEquals("motion_lab", creator)
        assertEquals(
            "https://scontent.cdninstagram.com/v/clip.mp4&dl=1",
            YtDlpEngine.extractInstagramVideoUrlFromHtml(htmlWithEmbedAndReversedMeta)
        )
    }

    @Test
    fun testPromptEnforces3To6WordSearchableTitles() {
        val prompt = GeminiPromptBuilder.buildSystemPrompt(
            originalCaption = "Jawline routine",
            creatorHandle = "fitness_coach"
        )
        assertTrue(prompt.contains("3–6 simple, everyday words"))
        assertTrue(prompt.contains("Chin Tuck Jawline Routine"))
        assertTrue(prompt.contains("Expensive Uniqlo Outfits"))
        assertTrue(prompt.contains("unnamed_products"))
    }

    @Test
    fun testExtractMultiSlideCarouselFromContextJson() {
        val fakeCarouselHtml = """
            <html><body>
            <script>
            {"contextJSON":"{\"gql_data\":{\"shortcode_media\":{\"display_url\":\"https:\\\/\\\/scontent.cdninstagram.com\\\/v\\\/slide1.jpg\",\"owner\":{\"username\":\"junaid_jamel\"},\"edge_media_to_caption\":{\"edges\":[{\"node\":{\"text\":\"Open Source Apps\"}}]},\"edge_sidecar_to_children\":{\"edges\":[{\"node\":{\"display_url\":\"https:\\\/\\\/scontent.cdninstagram.com\\\/v\\\/slide1.jpg\"}},{\"node\":{\"display_url\":\"https:\\\/\\\/scontent.cdninstagram.com\\\/v\\\/slide2.jpg\"}},{\"node\":{\"display_url\":\"https:\\\/\\\/scontent.cdninstagram.com\\\/v\\\/slide3.jpg\"}}]}}}}"}
            </script>
            </body></html>
        """.trimIndent()
        val (imgs, caption, creator) = YtDlpEngine.extractInstagramPostMediaFromHtml(fakeCarouselHtml)
        assertEquals(3, imgs.size)
        assertTrue(imgs[0].endsWith("slide1.jpg"))
        assertTrue(imgs[1].endsWith("slide2.jpg"))
        assertTrue(imgs[2].endsWith("slide3.jpg"))
        assertEquals("Open Source Apps", caption)
        assertEquals("junaid_jamel", creator)
    }
}
