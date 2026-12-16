package com.savyor.app.data.remote

import android.graphics.BitmapFactory
import android.util.Log
import androidx.annotation.Keep
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

@Keep
data class YouTubeOEmbedResponse(
    @SerializedName("title") val title: String? = null,
    @SerializedName("author_name") val authorName: String? = null,
    @SerializedName("author_url") val authorUrl: String? = null,
    @SerializedName("thumbnail_url") val thumbnailUrl: String? = null
)

data class YouTubeVideoMetadata(
    val videoId: String,
    val title: String,
    val authorName: String,
    val durationSeconds: Int?,
    val thumbnailUrl: String
)

data class YouTubeCoverResult(
    val thumbnailPath: String?,
    val coverSizeBytes: Long
)

data class YouTubeExtraDetails(
    val authorName: String? = null,
    val authorUrl: String? = null,
    val description: String? = null
)

class YouTubeAccessException(message: String) : Exception(message)

interface IYouTubeMetadataClient {
    suspend fun fetchMetadata(videoId: String): YouTubeVideoMetadata
    suspend fun downloadCoverAsWebp(
        videoId: String,
        storageKey: String,
        filesDir: File,
        fallbackThumbUrl: String? = null
    ): YouTubeCoverResult
}

/**
 * Lightweight zero-video-download YouTube metadata + cover image fetcher.
 * Uses official YouTube oEmbed + i.ytimg.com thumbnail + watch page lengthSeconds,
 * never invoking yt-dlp or downloading .mp4 files.
 */
class YouTubeMetadataClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
    private val gson: Gson = Gson()
) : IYouTubeMetadataClient {

    companion object {
        private const val TAG = "YouTubeMetadataClient"
        private const val BROWSER_UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/123.0.0.0 Mobile Safari/537.36"

        fun parseOEmbedJson(json: String): YouTubeOEmbedResponse? {
            return runCatching { gsonFromDefault().fromJson(json, YouTubeOEmbedResponse::class.java) }.getOrNull()
        }

        private fun gsonFromDefault(): Gson = Gson()

        /**
         * Parses duration in seconds from YouTube watch HTML (`"lengthSeconds":"942"` or
         * `<meta itemprop="duration" content="PT15M42S">`).
         */
        fun parseDurationSecondsFromHtml(html: String): Int? {
            if (html.isBlank()) return null
            Regex(""""lengthSeconds"\s*:\s*"(\d+)"""").find(html)?.let { match ->
                match.groupValues[1].toIntOrNull()?.takeIf { it > 0 }?.let { return it }
            }
            Regex("""itemprop="duration"\s+content="(PT[^"]+)"""", RegexOption.IGNORE_CASE)
                .find(html)?.let { match ->
                    parseIso8601DurationSeconds(match.groupValues[1])?.takeIf { it > 0 }?.let { return it }
                }
            return null
        }

        fun parseIso8601DurationSeconds(iso: String): Int? {
            val match = Regex("""PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?""", RegexOption.IGNORE_CASE).find(iso.trim())
                ?: return null
            val h = match.groupValues[1].toIntOrNull() ?: 0
            val m = match.groupValues[2].toIntOrNull() ?: 0
            val s = match.groupValues[3].toIntOrNull() ?: 0
            val total = h * 3600 + m * 60 + s
            return total.takeIf { it > 0 }
        }

        fun detectPrivateOrUnavailableReason(html: String): String? {
            if (html.isBlank()) return null
            val lower = html.lowercase()
            if (lower.contains("\"status\":\"login_required\"") ||
                lower.contains("\"status\":\"unplayable\"") ||
                lower.contains("this video is private") ||
                lower.contains("this video is unavailable") ||
                lower.contains("sign in to confirm your age")
            ) {
                return "Only public YouTube videos can be analyzed"
            }
            return null
        }

        fun parseShortDescriptionFromHtml(html: String): String? {
            if (html.isBlank()) return null
            val match = Regex(""""shortDescription"\s*:\s*"((?:\\.|[^"\\])*)"""").find(html) ?: return null
            val escaped = match.groupValues[1]
            return runCatching {
                Gson().fromJson("\"$escaped\"", String::class.java)?.trim()?.takeIf { it.isNotBlank() }
            }.getOrNull()
        }
    }

    suspend fun fetchVideoExtraDetails(videoId: String): YouTubeExtraDetails = withContext(Dispatchers.IO) {
        if (videoId.isBlank()) return@withContext YouTubeExtraDetails()
        val watchUrl = "https://www.youtube.com/watch?v=$videoId"
        val oembedUrl = "https://www.youtube.com/oembed?url=$watchUrl&format=json"

        var authorName: String? = null
        var authorUrl: String? = null
        var description: String? = null

        runCatching {
            val req = Request.Builder().url(oembedUrl).header("User-Agent", BROWSER_UA).get().build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val parsed = parseOEmbedJson(resp.body?.string().orEmpty())
                    authorName = parsed?.authorName?.trim()?.takeIf { it.isNotBlank() }
                    authorUrl = parsed?.authorUrl?.trim()?.takeIf { it.startsWith("http") }
                }
            }
        }

        runCatching {
            val req = Request.Builder()
                .url(watchUrl)
                .header("User-Agent", BROWSER_UA)
                .header("Accept-Language", "en-US,en;q=0.9")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val html = resp.body?.string().orEmpty()
                    description = parseShortDescriptionFromHtml(html)
                }
            }
        }

        YouTubeExtraDetails(
            authorName = authorName,
            authorUrl = authorUrl,
            description = description
        )
    }

    override suspend fun fetchMetadata(videoId: String): YouTubeVideoMetadata = withContext(Dispatchers.IO) {
        val watchUrl = "https://www.youtube.com/watch?v=$videoId"
        val oembedUrl = "https://www.youtube.com/oembed?url=$watchUrl&format=json"

        val oembedReq = Request.Builder()
            .url(oembedUrl)
            .header("User-Agent", BROWSER_UA)
            .get()
            .build()

        val oembed: YouTubeOEmbedResponse = client.newCall(oembedReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code in listOf(401, 403, 404)) {
                throw YouTubeAccessException("Only public YouTube videos can be analyzed")
            }
            if (!resp.isSuccessful) {
                throw YouTubeAccessException("Could not load YouTube video metadata (HTTP ${resp.code})")
            }
            gson.fromJson(body, YouTubeOEmbedResponse::class.java)
                ?: throw YouTubeAccessException("Invalid YouTube metadata response")
        }

        // Best-effort lightweight watch page fetch to obtain exact durationSeconds
        var durationSec: Int? = null
        runCatching {
            val pageReq = Request.Builder()
                .url(watchUrl)
                .header("User-Agent", BROWSER_UA)
                .header("Accept-Language", "en-US,en;q=0.9")
                .get()
                .build()
            client.newCall(pageReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val html = resp.body?.string().orEmpty()
                    detectPrivateOrUnavailableReason(html)?.let { reason ->
                        throw YouTubeAccessException(reason)
                    }
                    durationSec = parseDurationSecondsFromHtml(html)
                }
            }
        }.onFailure { err ->
            if (err is YouTubeAccessException) throw err
            Log.w(TAG, "Optional duration lookup skipped for $videoId: ${err.message}")
        }

        YouTubeVideoMetadata(
            videoId = videoId,
            title = oembed.title?.trim().orEmpty(),
            authorName = oembed.authorName?.trim().orEmpty(),
            durationSeconds = durationSec,
            thumbnailUrl = oembed.thumbnailUrl?.trim().orEmpty()
                .ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" }
        )
    }

    override suspend fun downloadCoverAsWebp(
        videoId: String,
        storageKey: String,
        filesDir: File,
        fallbackThumbUrl: String?
    ): YouTubeCoverResult = withContext(Dispatchers.IO) {
        val candidateUrls = listOfNotNull(
            "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
            "https://i.ytimg.com/vi/$videoId/mqdefault.jpg",
            fallbackThumbUrl?.takeIf { it.startsWith("http") }
        ).distinct()

        val outputDir = File(filesDir, "snapshots/$storageKey").apply { mkdirs() }
        val thumbFile = File(outputDir, "thumb.webp")

        for (url in candidateUrls) {
            val bytes = runCatching {
                val req = Request.Builder().url(url).header("User-Agent", BROWSER_UA).get().build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.bytes() else null
                }
            }.getOrNull() ?: continue

            if (bytes.size < 512) continue
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
            return@withContext try {
                val sizeBytes = ImageCompressor.saveOptimizedWebp(
                    bitmap = bitmap,
                    outFile = thumbFile,
                    maxWidthPx = 540,
                    quality = 78
                )
                YouTubeCoverResult(
                    thumbnailPath = thumbFile.absolutePath,
                    coverSizeBytes = sizeBytes
                )
            } finally {
                bitmap.recycle()
            }
        }
        YouTubeCoverResult(thumbnailPath = null, coverSizeBytes = 0L)
    }
}
