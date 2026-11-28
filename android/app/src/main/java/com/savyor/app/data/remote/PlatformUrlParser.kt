package com.savyor.app.data.remote

import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit

enum class SourcePlatform(val dbValue: String, val displayLabel: String) {
    INSTAGRAM("INSTAGRAM", "Instagram"),
    TIKTOK("TIKTOK", "TikTok"),
    YOUTUBE_SHORT("YOUTUBE_SHORT", "YouTube Shorts"),
    YOUTUBE_VIDEO("YOUTUBE_VIDEO", "YouTube");

    fun isYouTube(): Boolean = this == YOUTUBE_SHORT || this == YOUTUBE_VIDEO

    companion object {
        fun fromDb(raw: String?): SourcePlatform =
            entries.firstOrNull { it.dbValue.equals(raw?.trim(), ignoreCase = true) } ?: INSTAGRAM
    }
}

data class ParsedMediaUrl(
    val platform: SourcePlatform,
    val canonicalId: String,
    val canonicalUrl: String,
    val storageKey: String
) {
    /**
     * Canonical deduplication identity `(platformGroup, canonicalId)` so
     * `youtu.be/<id>`, `youtube.com/watch?v=<id>`, and `m.youtube.com/watch?v=<id>`
     * always collide to the same saved entry.
     */
    val dedupKey: Pair<SourcePlatform, String>
        get() = (if (platform.isYouTube()) SourcePlatform.YOUTUBE_VIDEO else platform) to canonicalId
}

/**
 * Multi-platform URL parser, canonical normalizer, and TikTok short-link resolver
 * for Instagram (/reel/, /reels/, /p/), TikTok, YouTube Shorts, and YouTube Videos.
 */
object PlatformUrlParser {

    private val INSTAGRAM_REGEX = Regex(
        """https?://(?:www\.|m\.)?instagram\.com/(reel|reels|p)/([A-Za-z0-9_-]+)""",
        RegexOption.IGNORE_CASE
    )

    private val TIKTOK_USER_VIDEO_REGEX = Regex(
        """https?://(?:www\.|m\.)?tiktok\.com/@([A-Za-z0-9_.-]+)/video/(\d+)""",
        RegexOption.IGNORE_CASE
    )

    private val TIKTOK_ALT_VIDEO_REGEX = Regex(
        """https?://(?:www\.|m\.)?tiktok\.com/(?:v|embed/v2|share/video)/(\d+)""",
        RegexOption.IGNORE_CASE
    )

    private val TIKTOK_SHORT_REGEX = Regex(
        """https?://(?:(?:vm|vt)\.tiktok\.com|(?:www\.|m\.)?tiktok\.com/t)/([A-Za-z0-9_-]+)""",
        RegexOption.IGNORE_CASE
    )

    private val YOUTUBE_SHORT_REGEX = Regex(
        """https?://(?:www\.|m\.)?youtube\.com/shorts/([A-Za-z0-9_-]{6,})""",
        RegexOption.IGNORE_CASE
    )

    private val YOUTUBE_BE_REGEX = Regex(
        """https?://(?:www\.)?youtu\.be/([A-Za-z0-9_-]{6,})""",
        RegexOption.IGNORE_CASE
    )

    private val YOUTUBE_WATCH_OR_LIVE_REGEX = Regex(
        """https?://(?:www\.|m\.)?youtube\.com/(?:watch\?[^\s#]*|live/([A-Za-z0-9_-]{6,})|embed/([A-Za-z0-9_-]{6,}))""",
        RegexOption.IGNORE_CASE
    )

    private val ANY_URL_REGEX = Regex("""https?://[^\s<>"'`]+""", RegexOption.IGNORE_CASE)

    private val defaultRedirectClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    /**
     * Synchronous parsing of any canonical or standard Instagram, TikTok, or YouTube URL
     * inside [rawText]. Returns null for unresolved short links (`vm.tiktok.com` / `vt.tiktok.com`)
     * unless resolved first via [resolveAndParse].
     */
    fun parseSync(rawText: String): ParsedMediaUrl? {
        val text = rawText.trim()
        if (text.isEmpty()) return null

        // 1. Instagram (/reel/, /reels/, /p/)
        INSTAGRAM_REGEX.find(text)?.let { match ->
            val kind = match.groupValues[1].lowercase()
            val shortcode = match.groupValues[2]
            val pathSegment = if (kind == "p") "p" else "reel"
            return ParsedMediaUrl(
                platform = SourcePlatform.INSTAGRAM,
                canonicalId = shortcode,
                canonicalUrl = "https://www.instagram.com/$pathSegment/$shortcode/",
                storageKey = shortcode
            )
        }

        // 2. TikTok canonical video URLs
        TIKTOK_USER_VIDEO_REGEX.find(text)?.let { match ->
            val handle = match.groupValues[1]
            val videoId = match.groupValues[2]
            return ParsedMediaUrl(
                platform = SourcePlatform.TIKTOK,
                canonicalId = videoId,
                canonicalUrl = "https://www.tiktok.com/@$handle/video/$videoId",
                storageKey = "tt_$videoId"
            )
        }
        TIKTOK_ALT_VIDEO_REGEX.find(text)?.let { match ->
            val videoId = match.groupValues[1]
            return ParsedMediaUrl(
                platform = SourcePlatform.TIKTOK,
                canonicalId = videoId,
                canonicalUrl = "https://www.tiktok.com/v/$videoId",
                storageKey = "tt_$videoId"
            )
        }

        // 3. YouTube Shorts
        YOUTUBE_SHORT_REGEX.find(text)?.let { match ->
            val videoId = match.groupValues[1]
            return ParsedMediaUrl(
                platform = SourcePlatform.YOUTUBE_SHORT,
                canonicalId = videoId,
                canonicalUrl = "https://www.youtube.com/shorts/$videoId",
                storageKey = "yt_$videoId"
            )
        }

        // 4. youtu.be/<id>
        YOUTUBE_BE_REGEX.find(text)?.let { match ->
            val videoId = match.groupValues[1]
            return ParsedMediaUrl(
                platform = SourcePlatform.YOUTUBE_VIDEO,
                canonicalId = videoId,
                canonicalUrl = "https://www.youtube.com/watch?v=$videoId",
                storageKey = "yt_$videoId"
            )
        }

        // 5. youtube.com/watch?v=<id>, m.youtube.com/watch?v=<id>, /live/<id>, /embed/<id>
        YOUTUBE_WATCH_OR_LIVE_REGEX.findAll(text).forEach { match ->
            val directId = match.groupValues.getOrNull(1).orEmpty()
                .ifBlank { match.groupValues.getOrNull(2).orEmpty() }
            if (directId.isNotBlank()) {
                return ParsedMediaUrl(
                    platform = SourcePlatform.YOUTUBE_VIDEO,
                    canonicalId = directId,
                    canonicalUrl = "https://www.youtube.com/watch?v=$directId",
                    storageKey = "yt_$directId"
                )
            }
            val videoId = extractQueryParam(match.value, "v")
            if (!videoId.isNullOrBlank() && isValidYouTubeId(videoId)) {
                return ParsedMediaUrl(
                    platform = SourcePlatform.YOUTUBE_VIDEO,
                    canonicalId = videoId,
                    canonicalUrl = "https://www.youtube.com/watch?v=$videoId",
                    storageKey = "yt_$videoId"
                )
            }
        }

        return null
    }

    fun extractTikTokShortUrl(rawText: String): String? {
        return TIKTOK_SHORT_REGEX.find(rawText)?.value
    }

    /**
     * Resolves TikTok short URLs (`vm.tiktok.com`, `vt.tiktok.com`, `tiktok.com/t/`)
     * via HTTP 301/302 redirect before canonical parsing & deduplication.
     */
    suspend fun resolveAndParse(
        rawText: String,
        redirectResolver: suspend (String) -> String? = { shortUrl -> resolveRedirectsHttp(shortUrl) }
    ): ParsedMediaUrl? {
        parseSync(rawText)?.let { return it }

        val shortUrl = extractTikTokShortUrl(rawText) ?: return null
        val resolved = runCatching { redirectResolver(shortUrl) }.getOrNull()
        if (!resolved.isNullOrBlank()) {
            parseSync(resolved)?.let { return it }
        }
        return null
    }

    fun youtubeWatchUrl(videoId: String): String = "https://www.youtube.com/watch?v=$videoId"

    fun youtubeDeepLinkUrl(videoId: String, timestampSec: Int): String {
        val sec = timestampSec.coerceAtLeast(0)
        return "https://youtu.be/$videoId?t=$sec"
    }

    fun extractYouTubeIdFromUrl(url: String): String? {
        val parsed = parseSync(url) ?: return null
        return if (parsed.platform.isYouTube()) parsed.canonicalId else null
    }

    internal fun resolveRedirectsHttp(startUrl: String, maxHops: Int = 5): String? {
        var current = startUrl.trim()
        repeat(maxHops) {
            val req = Request.Builder()
                .url(current)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/123.0.0.0 Mobile Safari/537.36"
                )
                .get()
                .build()
            defaultRedirectClient.newCall(req).execute().use { resp ->
                if (resp.code in listOf(301, 302, 303, 307, 308)) {
                    val location = resp.header("Location")?.trim().orEmpty()
                    if (location.isBlank()) return current
                    current = resolveRelativeUrl(current, location)
                } else {
                    // Check if final URL is already canonical or has a canonical link tag
                    if (parseSync(current) != null) return current
                    val body = runCatching { resp.body?.string().orEmpty() }.getOrDefault("")
                    val canonical = Regex("""<link[^>]+rel="canonical"[^>]+href="([^"]+)"""", RegexOption.IGNORE_CASE)
                        .find(body)?.groupValues?.getOrNull(1)
                    if (!canonical.isNullOrBlank() && parseSync(canonical) != null) {
                        return canonical
                    }
                    return current
                }
            }
        }
        return current
    }

    private fun resolveRelativeUrl(base: String, location: String): String {
        return runCatching {
            URI(base).resolve(location).toString()
        }.getOrDefault(location)
    }

    private fun extractQueryParam(rawUrl: String, key: String): String? {
        val cleanUrl = rawUrl.trimEnd('.', ',', ')', ';', ']', '!', '?')
        return runCatching {
            val query = URI(cleanUrl).rawQuery ?: return@runCatching null
            query.split("&")
                .mapNotNull { pair ->
                    val idx = pair.indexOf('=')
                    if (idx <= 0) null
                    else pair.substring(0, idx) to pair.substring(idx + 1)
                }
                .firstOrNull { (k, _) -> k.equals(key, ignoreCase = true) }
                ?.second
        }.getOrNull()
    }

    private fun isValidYouTubeId(id: String): Boolean {
        return id.matches(Regex("""^[A-Za-z0-9_-]{6,}$"""))
    }

    fun containsSupportedUrl(text: String): Boolean {
        return parseSync(text) != null || extractTikTokShortUrl(text) != null
    }

    fun extractFirstHttpUrl(text: String): String? {
        return ANY_URL_REGEX.find(text)?.value?.trimEnd('.', ',', ')', ';', ']')
    }
}
