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
    fun testPromptEnforces3To6WordSearchableTitles() {
        val prompt = GeminiPromptBuilder.buildSystemPrompt(
            originalCaption = "Jawline routine",
            creatorHandle = "fitness_coach"
        )
        assertTrue(prompt.contains("3–6 simple, everyday words"))
        assertTrue(prompt.contains("Chin Tuck Jawline Routine"))
        assertTrue(prompt.contains("Expensive Uniqlo Outfits"))
    }
}
