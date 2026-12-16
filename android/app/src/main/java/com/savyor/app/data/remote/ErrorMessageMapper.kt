package com.savyor.app.data.remote

import java.io.EOFException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

enum class ErrorFixHint {
    NONE,
    OPEN_SETTINGS,
    RETRY_LATER,
    CHECK_CONNECTION,
    CHECK_LINK
}

data class MappedError(
    val userMessage: String,
    val isTransient: Boolean,
    val stage: String,
    val fixHint: ErrorFixHint = ErrorFixHint.NONE
)

/**
 * Maps raw exceptions, HTTP status codes, and yt-dlp / Gemini failures into
 * clear, actionable, human-readable messages without exposing stack traces or raw JSON.
 */
object ErrorMessageMapper {

    fun map(
        throwable: Throwable,
        stage: String = "Processing",
        platform: SourcePlatform = SourcePlatform.INSTAGRAM,
        retriesExhausted: Boolean = false
    ): MappedError {
        val resolvedStage = (throwable as? GeminiStageException)?.stage ?: stage
        val apiException = findApiException(throwable)
        val statusCode = apiException?.statusCode
        val combinedMessage = collectMessages(throwable)

        if (isNetworkThrowable(throwable)) {
            return MappedError(
                userMessage = if (retriesExhausted) {
                    "No internet connection or timeout — check your network and tap Retry"
                } else {
                    "No internet connection or timeout — will retry automatically"
                },
                isTransient = true,
                stage = resolvedStage,
                fixHint = ErrorFixHint.CHECK_CONNECTION
            )
        }

        return mapMessage(
            rawMessage = combinedMessage,
            statusCode = statusCode,
            stage = resolvedStage,
            platform = platform,
            retriesExhausted = retriesExhausted
        )
    }

    fun mapMessage(
        rawMessage: String?,
        statusCode: Int? = null,
        stage: String = "Processing",
        platform: SourcePlatform = SourcePlatform.INSTAGRAM,
        retriesExhausted: Boolean = false
    ): MappedError {
        val raw = rawMessage.orEmpty().trim()
        val lower = raw.lowercase()
        val inferredCode = statusCode ?: extractHttpStatusCode(lower)

        // 1. Missing / blank / invalid Gemini API key (401, 403 auth, API_KEY_INVALID)
        val isBlankKey = lower.contains("api key is blank") ||
            lower.contains("missing gemini api key") ||
            lower.contains("missing api key")
        if (isBlankKey) {
            return MappedError(
                userMessage = "Missing Gemini API key — add it in Settings",
                isTransient = false,
                stage = stage,
                fixHint = ErrorFixHint.OPEN_SETTINGS
            )
        }

        val isExplicitApiKeyError = lower.contains("api_key_invalid") ||
            lower.contains("api key not valid") ||
            lower.contains("invalid api key") ||
            lower.contains("api key expired") ||
            lower.contains("unauthenticated") ||
            inferredCode == 401 ||
            (inferredCode == 403 && (lower.contains("api key") || lower.contains("credential") || !isYouTubeAccessMessage(lower)))
        if (isExplicitApiKeyError) {
            return MappedError(
                userMessage = "Invalid Gemini API key — update it in Settings",
                isTransient = false,
                stage = stage,
                fixHint = ErrorFixHint.OPEN_SETTINGS
            )
        }

        // 2. Rate limit / Quota (429, RESOURCE_EXHAUSTED)
        if (inferredCode == 429 ||
            lower.contains("resource_exhausted") ||
            lower.contains("rate limit") ||
            lower.contains("too many requests") ||
            lower.contains("quota") ||
            lower.contains("8 hour") ||
            lower.contains("daily limit")
        ) {
            return MappedError(
                userMessage = if (retriesExhausted) {
                    "Gemini rate limit reached — tap Retry in a few minutes"
                } else {
                    "Gemini rate limit reached — will retry automatically"
                },
                isTransient = true,
                stage = stage,
                fixHint = ErrorFixHint.RETRY_LATER
            )
        }

        // 3. Network / DNS / Timeout
        if (inferredCode == 408 ||
            inferredCode == 504 ||
            lower.contains("unable to resolve host") ||
            lower.contains("unknownhost") ||
            lower.contains("failed to connect") ||
            lower.contains("network is unreachable") ||
            lower.contains("no route to host") ||
            lower.contains("connection reset") ||
            lower.contains("connection refused") ||
            lower.contains("broken pipe") ||
            lower.contains("timed out") ||
            lower.contains("timeout") ||
            lower.contains("sslhandshake") ||
            lower.contains("socket closed")
        ) {
            return MappedError(
                userMessage = if (retriesExhausted) {
                    "No internet connection or timeout — check your network and tap Retry"
                } else {
                    "No internet connection or timeout — will retry automatically"
                },
                isTransient = true,
                stage = stage,
                fixHint = ErrorFixHint.CHECK_CONNECTION
            )
        }

        // 4. Server 5xx / transient service outage
        if (inferredCode in listOf(500, 502, 503, 529) ||
            lower.contains("service unavailable") ||
            lower.contains("overloaded") ||
            lower.contains("bad gateway") ||
            lower.contains("internal error") ||
            lower.contains("status\": \"unavailable\"") ||
            lower.contains("status\":\"unavailable\"")
        ) {
            return MappedError(
                userMessage = if (retriesExhausted) {
                    "Gemini service temporarily unavailable — tap Retry in a moment"
                } else {
                    "Gemini service temporarily unavailable — will retry automatically"
                },
                isTransient = true,
                stage = stage,
                fixHint = ErrorFixHint.RETRY_LATER
            )
        }

        // 5. Private / login-required / deleted / unavailable media
        if (isPrivateOrUnavailableMedia(lower, inferredCode, platform)) {
            val msg = when {
                platform.isYouTube() -> "Only public YouTube videos can be analyzed"
                platform == SourcePlatform.TIKTOK -> "TikTok video is private, deleted, or unavailable"
                else -> "Reel is private, deleted, or requires Instagram login"
            }
            return MappedError(
                userMessage = msg,
                isTransient = false,
                stage = stage,
                fixHint = ErrorFixHint.CHECK_LINK
            )
        }

        // 6. 0-byte / format error / no extractable stream
        if (lower.contains("0 bytes") ||
            lower.contains("empty (0 bytes)") ||
            lower.contains("no video file downloaded") ||
            lower.contains("no video formats") ||
            lower.contains("requested format is not available") ||
            lower.contains("there is no video in this post") ||
            lower.contains("unable to extract") ||
            lower.contains("unsupported url") ||
            lower.contains("could not download media")
        ) {
            return MappedError(
                userMessage = "Could not extract video stream from this link",
                isTransient = false,
                stage = stage,
                fixHint = ErrorFixHint.CHECK_LINK
            )
        }

        // 7. Frame extraction / corrupted video file
        if (stage.equals("Frames", ignoreCase = true) ||
            lower.contains("mediametadataretriever") ||
            lower.contains("extractframes") ||
            lower.contains("corrupt")
        ) {
            return MappedError(
                userMessage = "Could not read video frames — the downloaded file may be corrupted",
                isTransient = false,
                stage = stage,
                fixHint = ErrorFixHint.RETRY_LATER
            )
        }

        // 8. Transient AI empty / truncated / unparseable response
        if (lower.contains("empty response") ||
            lower.contains("no candidates") ||
            lower.contains("empty candidates") ||
            lower.contains("failed to deserialize") ||
            lower.contains("max_tokens") ||
            lower.contains("no parts") ||
            lower.contains("no non-thought text") ||
            lower.contains("returned no model output") ||
            lower.contains("remote gemini file processing failed")
        ) {
            return MappedError(
                userMessage = if (retriesExhausted) {
                    "AI could not generate a valid summary — tap Retry"
                } else {
                    "AI response was incomplete — will retry automatically"
                },
                isTransient = true,
                stage = stage,
                fixHint = ErrorFixHint.RETRY_LATER
            )
        }

        // 9. Safe fallback — never expose raw stack traces or JSON blobs
        val stageLabel = stage.ifBlank { "Processing" }
        return MappedError(
            userMessage = "$stageLabel failed — please tap Retry",
            isTransient = false,
            stage = stageLabel,
            fixHint = ErrorFixHint.RETRY_LATER
        )
    }

    fun formatForUser(
        throwable: Throwable,
        stage: String = "Processing",
        platform: SourcePlatform = SourcePlatform.INSTAGRAM,
        retriesExhausted: Boolean = false
    ): String = map(throwable, stage, platform, retriesExhausted).userMessage

    fun formatRetryingStatus(
        mapped: MappedError,
        attempt: Int,
        maxAttempts: Int = 3
    ): String = "${mapped.userMessage} (attempt $attempt/$maxAttempts)"

    private fun isYouTubeAccessMessage(lower: String): Boolean =
        lower.contains("only public youtube") ||
            lower.contains("private") ||
            lower.contains("unlisted") ||
            lower.contains("age") ||
            lower.contains("restricted") ||
            lower.contains("unavailable") ||
            lower.contains("not found") ||
            lower.contains("can't access") ||
            lower.contains("cannot access")

    private fun isPrivateOrUnavailableMedia(
        lower: String,
        statusCode: Int?,
        platform: SourcePlatform
    ): Boolean {
        if (platform.isYouTube() && (isYouTubeAccessMessage(lower) || statusCode in listOf(403, 404))) {
            return true
        }
        return lower.contains("login") ||
            lower.contains("sign in") ||
            lower.contains("cookies") ||
            lower.contains("private") ||
            lower.contains("deleted") ||
            lower.contains("removed") ||
            lower.contains("unavailable") ||
            lower.contains("not found") ||
            lower.contains("restricted") ||
            lower.contains("does not exist") ||
            statusCode == 404
    }

    private fun isNetworkThrowable(throwable: Throwable): Boolean {
        var curr: Throwable? = throwable
        var depth = 0
        while (curr != null && depth < 10) {
            when (curr) {
                is UnknownHostException,
                is SocketTimeoutException,
                is ConnectException,
                is NoRouteToHostException,
                is SSLException,
                is SocketException,
                is EOFException,
                is InterruptedIOException -> return true
            }
            curr = curr.cause
            depth++
        }
        return false
    }

    private fun findApiException(throwable: Throwable): GeminiApiException? {
        var curr: Throwable? = throwable
        var depth = 0
        while (curr != null && depth < 10) {
            if (curr is GeminiApiException) return curr
            curr = curr.cause
            depth++
        }
        return null
    }

    private fun collectMessages(throwable: Throwable): String {
        val parts = mutableListOf<String>()
        var curr: Throwable? = throwable
        var depth = 0
        while (curr != null && depth < 10) {
            curr.message?.trim()?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
            curr = curr.cause
            depth++
        }
        return parts.distinct().joinToString(" | ")
    }

    private fun extractHttpStatusCode(lower: String): Int? {
        Regex("""\bhttp\s+(\d{3})\b""").find(lower)?.let { m ->
            return m.groupValues[1].toIntOrNull()
        }
        Regex(""""code"\s*:\s*(\d{3})""").find(lower)?.let { m ->
            return m.groupValues[1].toIntOrNull()
        }
        return null
    }
}
