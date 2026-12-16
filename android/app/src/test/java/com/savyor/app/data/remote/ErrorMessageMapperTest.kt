package com.savyor.app.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ErrorMessageMapperTest {

    @Test
    fun `maps blank api key to missing key message`() {
        val mapped = ErrorMessageMapper.map(
            throwable = GeminiStageException("AI Analysis", "API key is blank"),
            stage = "AI Analysis"
        )
        assertEquals("Missing Gemini API key — add it in Settings", mapped.userMessage)
        assertFalse(mapped.isTransient)
        assertEquals(ErrorFixHint.OPEN_SETTINGS, mapped.fixHint)
    }

    @Test
    fun `maps 401 and 403 api key errors to invalid key message`() {
        val err401 = ErrorMessageMapper.map(
            throwable = GeminiStageException(
                "AI Analysis",
                "HTTP 401: {\"error\":{\"code\":401,\"message\":\"API key not valid\"}}",
                GeminiApiException(401, "API_KEY_INVALID")
            )
        )
        assertEquals("Invalid Gemini API key — update it in Settings", err401.userMessage)
        assertFalse(err401.isTransient)
        assertEquals(ErrorFixHint.OPEN_SETTINGS, err401.fixHint)

        val err403 = ErrorMessageMapper.map(
            throwable = GeminiApiException(403, "Invalid API key or credential"),
            stage = "Upload"
        )
        assertEquals("Invalid Gemini API key — update it in Settings", err403.userMessage)
        assertFalse(err403.isTransient)
        assertEquals(ErrorFixHint.OPEN_SETTINGS, err403.fixHint)
    }

    @Test
    fun `maps 429 quota and rate limit to transient retry message`() {
        val errAuto = ErrorMessageMapper.map(
            throwable = GeminiStageException(
                "AI Analysis",
                "Quota exceeded",
                GeminiApiException(429, "RESOURCE_EXHAUSTED: rate limit exceeded")
            ),
            retriesExhausted = false
        )
        assertEquals("Gemini rate limit reached — will retry automatically", errAuto.userMessage)
        assertTrue(errAuto.isTransient)
        assertEquals(ErrorFixHint.RETRY_LATER, errAuto.fixHint)

        val errFinal = ErrorMessageMapper.map(
            throwable = GeminiApiException(429, "RESOURCE_EXHAUSTED"),
            retriesExhausted = true
        )
        assertEquals("Gemini rate limit reached — tap Retry in a few minutes", errFinal.userMessage)
        assertTrue(errFinal.isTransient)
    }

    @Test
    fun `maps network dns and timeout exceptions to transient network message`() {
        val dns = ErrorMessageMapper.map(UnknownHostException("Unable to resolve host generativelanguage.googleapis.com"))
        assertEquals("No internet connection or timeout — will retry automatically", dns.userMessage)
        assertTrue(dns.isTransient)
        assertEquals(ErrorFixHint.CHECK_CONNECTION, dns.fixHint)

        val timeout = ErrorMessageMapper.map(SocketTimeoutException("Read timed out"), retriesExhausted = true)
        assertEquals("No internet connection or timeout — check your network and tap Retry", timeout.userMessage)
        assertTrue(timeout.isTransient)

        val wrappedConnect = ErrorMessageMapper.map(
            GeminiStageException("Upload", "Upload failed", ConnectException("Failed to connect"))
        )
        assertEquals("No internet connection or timeout — will retry automatically", wrappedConnect.userMessage)
        assertTrue(wrappedConnect.isTransient)
    }

    @Test
    fun `maps 5xx server errors to transient unavailable message`() {
        val err503 = ErrorMessageMapper.map(
            throwable = GeminiApiException(503, "Service Unavailable: model overloaded"),
            stage = "AI Analysis"
        )
        assertEquals("Gemini service temporarily unavailable — will retry automatically", err503.userMessage)
        assertTrue(err503.isTransient)

        val err500Exhausted = ErrorMessageMapper.map(
            throwable = GeminiApiException(500, "Internal error"),
            retriesExhausted = true
        )
        assertEquals("Gemini service temporarily unavailable — tap Retry in a moment", err500Exhausted.userMessage)
        assertTrue(err500Exhausted.isTransient)
    }

    @Test
    fun `maps private login and deleted media errors by platform`() {
        val igLogin = ErrorMessageMapper.map(
            throwable = Exception("ERROR: [Instagram] XYZ: Post requires login"),
            stage = "Download",
            platform = SourcePlatform.INSTAGRAM
        )
        assertEquals("Reel is private, deleted, or requires Instagram login", igLogin.userMessage)
        assertFalse(igLogin.isTransient)
        assertEquals(ErrorFixHint.CHECK_LINK, igLogin.fixHint)

        val ttPrivate = ErrorMessageMapper.map(
            throwable = Exception("This TikTok video is private or unavailable"),
            stage = "Download",
            platform = SourcePlatform.TIKTOK
        )
        assertEquals("TikTok video is private, deleted, or unavailable", ttPrivate.userMessage)
        assertFalse(ttPrivate.isTransient)

        val ytPrivate = ErrorMessageMapper.map(
            throwable = GeminiApiException(403, "Video is private or unavailable"),
            stage = "AI Analysis",
            platform = SourcePlatform.YOUTUBE_VIDEO
        )
        assertEquals("Only public YouTube videos can be analyzed", ytPrivate.userMessage)
        assertFalse(ytPrivate.isTransient)
    }

    @Test
    fun `maps zero byte and format errors to extract stream message`() {
        val zeroByte = ErrorMessageMapper.map(
            throwable = Exception("Downloaded video file is empty (0 bytes)"),
            stage = "Download"
        )
        assertEquals("Could not extract video stream from this link", zeroByte.userMessage)
        assertFalse(zeroByte.isTransient)
        assertEquals(ErrorFixHint.CHECK_LINK, zeroByte.fixHint)

        val noFormat = ErrorMessageMapper.map(
            throwable = Exception("ERROR: No video formats found!"),
            stage = "Download"
        )
        assertEquals("Could not extract video stream from this link", noFormat.userMessage)
        assertFalse(noFormat.isTransient)
    }

    @Test
    fun `maps frame extraction and transient ai parse errors`() {
        val framesErr = ErrorMessageMapper.map(
            throwable = RuntimeException("MediaMetadataRetriever setDataSource failed"),
            stage = "Frames"
        )
        assertEquals("Could not read video frames — the downloaded file may be corrupted", framesErr.userMessage)
        assertFalse(framesErr.isTransient)

        val parseErr = ErrorMessageMapper.map(
            throwable = GeminiStageException("AI Analysis", "Failed to deserialize Gemini JSON response"),
            stage = "AI Analysis"
        )
        assertEquals("AI response was incomplete — will retry automatically", parseErr.userMessage)
        assertTrue(parseErr.isTransient)
    }

    @Test
    fun `never exposes raw json blobs or stack traces on unknown errors`() {
        val uglyJson = """{"error":{"code":418,"message":"I'm a teapot","details":[{"@type":"type.googleapis.com/google.rpc.DebugInfo"}]}}"""
        val mapped = ErrorMessageMapper.map(
            throwable = RuntimeException(uglyJson),
            stage = "AI Analysis"
        )
        assertFalse(mapped.userMessage.contains("{"))
        assertFalse(mapped.userMessage.contains("googleapis"))
        assertFalse(mapped.userMessage.contains("RuntimeException"))
        assertEquals("AI Analysis failed — please tap Retry", mapped.userMessage)
    }

    @Test
    fun `formats retrying status with attempt count`() {
        val mapped = ErrorMessageMapper.map(SocketTimeoutException("timeout"))
        val status = ErrorMessageMapper.formatRetryingStatus(mapped, attempt = 2, maxAttempts = 3)
        assertEquals("No internet connection or timeout — will retry automatically (attempt 2/3)", status)
    }
}
