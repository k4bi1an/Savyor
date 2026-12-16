package com.savyor.app.data.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.google.gson.JsonParser
import com.savyor.app.data.local.EncryptedSettingsManager
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class ReelDownloadResult(
    val videoFile: File,
    val creator: String,
    val caption: String,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val creatorUsername: String = "",
    val imageFiles: List<File> = emptyList(),
    val isPhotoPost: Boolean = false,
    val comments: List<String> = emptyList()
)

interface IReelDownloader {
    suspend fun downloadReel(url: String, shortcode: String): ReelDownloadResult
    suspend fun downloadReel(
        url: String,
        shortcode: String,
        onProgress: (Float, String) -> Unit
    ): ReelDownloadResult = downloadReel(url, shortcode)
    suspend fun updateEngine(): Pair<String, String>
    suspend fun getEngineVersion(): String
}

class YtDlpEngine(private val context: Context) : IReelDownloader {

    companion object {
        private const val TAG = "YtDlpEngine"
        private val engineMutex = Mutex()
        @Volatile
        private var initialized = false

        const val PROGRESSIVE_FORMAT_FAST = "b[height<=720][ext=mp4]/b[height<=480][ext=mp4]/b[ext=mp4]/b"
        const val PROGRESSIVE_FORMAT_MOBILE_480P = "b[height<=480][ext=mp4]/b[ext=mp4]/b"
        private const val CHROME_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/123.0.0.0 Safari/537.36"

        fun selectProgressiveFormat(isSlowMobileData: Boolean): String {
            return if (isSlowMobileData) PROGRESSIVE_FORMAT_MOBILE_480P else PROGRESSIVE_FORMAT_FAST
        }

        /**
         * Builds progressive single-file yt-dlp options. Never emits --ffmpeg-location
         * or split video+audio muxing selectors.
         */
        fun buildDownloadOptions(
            outputTemplate: String,
            isSlowMobileData: Boolean = false
        ): List<Pair<String, String?>> {
            val format = selectProgressiveFormat(isSlowMobileData)
            return listOf(
                "--no-playlist" to null,
                "--write-info-json" to null,
                "--write-comments" to null,
                "--extractor-args" to "youtube:max_comments=15,15,0,0",
                "-f" to format,
                "-o" to outputTemplate,
                "--socket-timeout" to "25",
                "--retries" to "3",
                "--fragment-retries" to "3",
                "--extractor-retries" to "2",
                "--add-header" to "User-Agent:$CHROME_UA",
                "--add-header" to "Accept-Language:en-US,en;q=0.9"
            )
        }

        fun isNonFatalFfmpegWarningWithValidOutput(
            errorMessage: String?,
            downloadedFile: File?
        ): Boolean {
            if (downloadedFile == null || !downloadedFile.exists() || downloadedFile.length() <= 0L) {
                return false
            }
            val msg = errorMessage.orEmpty()
            return msg.contains("ffmpeg-location", ignoreCase = true) ||
                msg.contains("WARNING: ffmpeg", ignoreCase = true)
        }

        /**
         * Strips noisy "WARNING: ffmpeg-location ... does not exist" lines emitted by youtubedl-android
         * when ffmpeg binary isn't bundled, so real error reasons are surfaced cleanly.
         */
        fun cleanYtDlpErrorMessage(rawMessage: String?, isTikTok: Boolean = false): String {
            val cleanedLines = rawMessage.orEmpty()
                .lineSequence()
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .filterNot { line ->
                    line.contains("ffmpeg-location", ignoreCase = true) ||
                        line.startsWith("WARNING: ffmpeg", ignoreCase = true) ||
                        line.contains("libffmpeg.so", ignoreCase = true)
                }
                .toList()
            val joined = cleanedLines.joinToString(" ")
            if (isTikTok && (joined.contains("private", ignoreCase = true) ||
                    joined.contains("login", ignoreCase = true) ||
                    joined.contains("unavailable", ignoreCase = true))
            ) {
                return "This TikTok video is private or unavailable"
            }
            return joined.ifBlank {
                if (isTikTok) "Could not download media from TikTok" else "Could not download media from Instagram post"
            }
        }

        fun isPhotoOnlyError(errorMessage: String?): Boolean {
            val msg = errorMessage.orEmpty().lowercase()
            return msg.contains("there is no video in this post") ||
                msg.contains("no video formats found") ||
                msg.contains("requested format is not available") && msg.contains("image") ||
                msg.contains("unsupported url") && msg.contains("/p/")
        }

        fun extractInstagramVideoUrlFromHtml(html: String): String? {
            Regex(""""video_url"\s*:\s*"(https:[^"]+)"""").find(html)?.let { m ->
                val raw = m.groupValues[1].replace("\\u0026", "&").replace("\\/", "/")
                if (raw.startsWith("http")) return raw
            }
            Regex("""<meta\s+(?:property|name)="og:video(?::secure_url)?"\s+content="([^"]+)"""", RegexOption.IGNORE_CASE)
                .find(html)?.let { m ->
                    val raw = m.groupValues[1].replace("&amp;", "&")
                    if (raw.startsWith("http")) return raw
                }
            Regex("""<meta\s+content="([^"]+)"\s+(?:property|name)="og:video(?::secure_url)?"""", RegexOption.IGNORE_CASE)
                .find(html)?.let { m ->
                    val raw = m.groupValues[1].replace("&amp;", "&")
                    if (raw.startsWith("http")) return raw
                }
            Regex("""<source[^>]*src="(https:[^"]+\.mp4[^"]*)"[^>]*>""", RegexOption.IGNORE_CASE)
                .find(html)?.let { m ->
                    val raw = m.groupValues[1].replace("&amp;", "&")
                    if (raw.startsWith("http")) return raw
                }
            return null
        }

        fun extractInstagramPostMediaFromHtml(html: String): Triple<List<String>, String, String> {
            val imageUrls = LinkedHashSet<String>()
            val seenPaths = HashSet<String>()
            var caption = ""
            var creator = ""

            fun addIfValidImage(rawUrl: String) {
                val clean = rawUrl
                    .replace("\\\\u0026", "&")
                    .replace("\\u0026", "&")
                    .replace("\\\\/", "/")
                    .replace("\\/", "/")
                    .replace("&amp;", "&")
                    .trim()
                val lower = clean.lowercase()
                if (!lower.startsWith("http")) return
                if (lower.contains("rsrc.php") ||
                    lower.contains("static.cdninstagram.com/rsrc") ||
                    lower.contains("sprite") ||
                    lower.contains("s150x150") ||
                    lower.contains("t51.2885-19") ||
                    lower.contains("t51.82787-19") ||
                    lower.contains("profile_pic")
                ) {
                    return
                }
                val dedupKey = runCatching {
                    val path = java.net.URI(clean).path.orEmpty()
                    val fileName = path.substringAfterLast('/').trim()
                    if (fileName.isNotBlank() && fileName.contains('.')) fileName.lowercase()
                    else path.takeIf { it.isNotBlank() } ?: clean
                }.getOrDefault(clean)
                if (seenPaths.add(dedupKey)) {
                    imageUrls.add(clean)
                }
            }

            // 0. Parse Instagram embed contextJSON -> gql_data.shortcode_media (holds ALL carousel slides)
            var parsedFromContextJson = false
            extractJsonStringValue(html, "contextJSON")?.let { rawEscaped ->
                runCatching {
                    val unescapedCtx = JsonParser.parseString("\"$rawEscaped\"").asString
                    val ctxObj = JsonParser.parseString(unescapedCtx).asJsonObject
                    val mediaObj = ctxObj.getAsJsonObject("gql_data")?.getAsJsonObject("shortcode_media")
                        ?: ctxObj.getAsJsonObject("context")?.getAsJsonObject("media")
                    if (mediaObj != null) {
                        val sidecarEdges = mediaObj.getAsJsonObject("edge_sidecar_to_children")
                            ?.getAsJsonArray("edges")
                        if (sidecarEdges != null && sidecarEdges.size() > 0) {
                            sidecarEdges.forEach { edgeElem ->
                                val node = runCatching { edgeElem.asJsonObject.getAsJsonObject("node") }.getOrNull()
                                val disp = node?.get("display_url")?.asString
                                if (!disp.isNullOrBlank()) {
                                    addIfValidImage(disp)
                                } else {
                                    val resources = node?.getAsJsonArray("display_resources")
                                    val best = resources?.lastOrNull()?.asJsonObject?.get("src")?.asString
                                    if (!best.isNullOrBlank()) addIfValidImage(best)
                                }
                            }
                        } else {
                            mediaObj.get("display_url")?.asString?.let { addIfValidImage(it) }
                        }

                        if (caption.isBlank()) {
                            val capEdges = mediaObj.getAsJsonObject("edge_media_to_caption")?.getAsJsonArray("edges")
                            val capNode = capEdges?.firstOrNull()?.asJsonObject?.getAsJsonObject("node")
                            caption = capNode?.get("text")?.asString?.trim().orEmpty()
                        }
                        if (creator.isBlank()) {
                            creator = mediaObj.getAsJsonObject("owner")?.get("username")?.asString?.trim().orEmpty()
                        }
                        if (imageUrls.isNotEmpty()) {
                            parsedFromContextJson = true
                        }
                    }
                }
            }

            if (parsedFromContextJson) {
                return Triple(imageUrls.toList().take(12), caption, creator)
            }

            // 1. Check embedded JSON arrays / display_url / display_resources / image_versions2
            //    Normalize escaped slashes/quotes so nested JSON blocks also match cleanly.
            val normalizedHtml = html
                .replace("\\u0026", "&")
                .replace("\\/", "/")
                .replace("\\\"", "\"")
            val searchTargets = listOf(html, normalizedHtml)
            for (target in searchTargets) {
                Regex(""""display_url"\s*:\s*"(https:[^"]+)"""").findAll(target).forEach { m ->
                    addIfValidImage(m.groupValues[1])
                }
                Regex(""""display_resources"\s*:\s*\[\s*\{[^\]]*"src"\s*:\s*"(https:[^"]+)"""").findAll(target).forEach { m ->
                    addIfValidImage(m.groupValues[1])
                }
                Regex(""""image_versions2"\s*:\s*\{\s*"candidates"\s*:\s*\[\s*\{\s*[^}]*"url"\s*:\s*"(https:[^"]+)"""").findAll(target).forEach { m ->
                    addIfValidImage(m.groupValues[1])
                }
            }

            // 2. Check embed HTML <img class="EmbeddedMediaImage" src="...">
            Regex("""<img[^>]*class="[^"]*EmbeddedMediaImage[^"]*"[^>]*src="([^"]+)"""", RegexOption.IGNORE_CASE)
                .findAll(html).forEach { m -> addIfValidImage(m.groupValues[1]) }
            Regex("""<img[^>]*src="([^"]+)"[^>]*class="[^"]*EmbeddedMediaImage[^"]*"""", RegexOption.IGNORE_CASE)
                .findAll(html).forEach { m -> addIfValidImage(m.groupValues[1]) }

            // 3. Fallback to og:image / twitter:image meta tags (both attribute orders)
            if (imageUrls.isEmpty()) {
                Regex("""<meta\s+(?:property|name)="(?:og:image|twitter:image)"\s+content="([^"]+)"""", RegexOption.IGNORE_CASE)
                    .findAll(html).forEach { m -> addIfValidImage(m.groupValues[1]) }
                Regex("""<meta\s+content="([^"]+)"\s+(?:property|name)="(?:og:image|twitter:image)"""", RegexOption.IGNORE_CASE)
                    .findAll(html).forEach { m -> addIfValidImage(m.groupValues[1]) }
            }

            // 4. Caption / creator from og:description or JSON (both attribute orders)
            if (caption.isBlank()) {
                (Regex("""<meta\s+(?:property|name)="og:description"\s+content="([^"]*)"""", RegexOption.IGNORE_CASE)
                    .find(html)
                    ?: Regex("""<meta\s+content="([^"]*)"\s+(?:property|name)="og:description"""", RegexOption.IGNORE_CASE)
                        .find(html))?.let { m ->
                        caption = m.groupValues[1].replace("&amp;", "&").replace("&quot;", "\"")
                    }
            }
            if (creator.isBlank()) {
                Regex(""""username"\s*:\s*"([A-Za-z0-9._]+)"""").find(normalizedHtml)?.let { m ->
                    creator = m.groupValues[1]
                }
            }

            return Triple(imageUrls.toList().take(12), caption, creator)
        }

        private fun extractJsonStringValue(source: String, key: String): String? {
            val keyMatch = Regex(""""${Regex.escape(key)}"\s*:\s*"""").find(source) ?: return null
            val startIdx = keyMatch.range.last + 1
            var i = startIdx
            var escaped = false
            while (i < source.length) {
                val ch = source[i]
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    return source.substring(startIdx, i)
                }
                i++
            }
            return null
        }
    }

    suspend fun init() {
        if (!initialized) {
            engineMutex.withLock {
                if (!initialized) {
                    YoutubeDL.getInstance().init(context.applicationContext)
                    initialized = true
                }
            }
        }
    }

    override suspend fun updateEngine(): Pair<String, String> = withContext(Dispatchers.IO) {
        init()
        engineMutex.withLock {
            val settings = EncryptedSettingsManager(context.applicationContext)
            settings.lastYtDlpUpdateCheckMs = System.currentTimeMillis()
            val beforeVersion = YoutubeDL.getInstance().version(context.applicationContext) ?: "unknown"
            try {
                val status = YoutubeDL.getInstance().updateYoutubeDL(context.applicationContext, YoutubeDL.UpdateChannel.STABLE)
                val afterVersion = YoutubeDL.getInstance().version(context.applicationContext) ?: beforeVersion
                settings.ytDlpInstalledVersion = afterVersion
                settings.ytDlpLatestVersion = afterVersion
                settings.ytDlpLastCheckedEpochMs = System.currentTimeMillis()
                settings.ytDlpUpdateStatus = "UP_TO_DATE"
                Log.i(TAG, "yt-dlp update status: $status, version: $afterVersion")
                Pair(status?.name ?: "UNKNOWN", afterVersion)
            } catch (e: Exception) {
                val err = e.message ?: e.toString()
                Log.e(TAG, "yt-dlp update failed: $err", e)
                Pair("ERROR: $err", beforeVersion)
            }
        }
    }

    override suspend fun getEngineVersion(): String = withContext(Dispatchers.IO) {
        init()
        val version = YoutubeDL.getInstance().version(context.applicationContext) ?: "unknown"
        if (version != "unknown") {
            EncryptedSettingsManager(context.applicationContext).ytDlpInstalledVersion = version
        }
        version
    }

    suspend fun refreshUpdateStatusIfNeeded(force: Boolean = false) = withContext(Dispatchers.IO) {
        val settings = EncryptedSettingsManager(context.applicationContext)
        val sixHoursMs = 6L * 3600L * 1000L
        val now = System.currentTimeMillis()
        if (!force && (now - settings.ytDlpLastCheckedEpochMs) < sixHoursMs && settings.ytDlpUpdateStatus != "UNKNOWN") {
            return@withContext
        }
        try {
            val installed = getEngineVersion()
            settings.ytDlpInstalledVersion = installed
            val latest = fetchLatestGitHubVersion()
            settings.ytDlpLastCheckedEpochMs = System.currentTimeMillis()
            if (latest != null && installed != "unknown") {
                settings.ytDlpLatestVersion = latest
                val cleanInstalled = installed.trim().removePrefix("v")
                val cleanLatest = latest.trim().removePrefix("v")
                settings.ytDlpUpdateStatus = if (cleanInstalled == cleanLatest) "UP_TO_DATE" else "UPDATE_AVAILABLE"
            } else if (installed != "unknown") {
                settings.ytDlpUpdateStatus = "UNKNOWN"
            }
        } catch (e: Exception) {
            Log.w(TAG, "yt-dlp release check failed silently: ${e.message}")
        }
    }

    private fun fetchLatestGitHubVersion(): String? {
        val http = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
        val req = Request.Builder()
            .url("https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string().orEmpty()
            val obj = JsonParser.parseString(body).asJsonObject
            return obj.get("tag_name")?.asString
        }
    }

    override suspend fun downloadReel(url: String, shortcode: String): ReelDownloadResult =
        downloadReel(url, shortcode) { _, _ -> }

    override suspend fun downloadReel(
        url: String,
        shortcode: String,
        onProgress: (Float, String) -> Unit
    ): ReelDownloadResult = withContext(Dispatchers.IO) {
        val parsedPlatform = PlatformUrlParser.parseSync(url)?.platform
        if (parsedPlatform?.isYouTube() == true) {
            throw IllegalArgumentException("YouTube videos must not be downloaded with yt-dlp")
        }
        val isTikTok = parsedPlatform == SourcePlatform.TIKTOK || url.contains("tiktok.com", ignoreCase = true)
        init()
        val settings = EncryptedSettingsManager(context.applicationContext)
        // For Instagram /p/ posts (especially multi-slide carousels), fetch carousel slides/embed media first
        // because yt-dlp --no-playlist either fails on photo posts or drops slides 2..N.
        if (!isTikTok && url.contains("/p/", ignoreCase = true)) {
            val carouselResult = runCatching {
                downloadPhotoCarouselPost(url, shortcode, onProgress)
            }.getOrNull()
            if (carouselResult != null) {
                return@withContext carouselResult
            }
        }
        try {
            executeDownload(url, shortcode, isTikTok, onProgress)
        } catch (firstError: Exception) {
            if (!isTikTok && (url.contains("/p/", ignoreCase = true) ||
                    url.contains("/share/", ignoreCase = true) ||
                    isPhotoOnlyError(firstError.message))
            ) {
                val photoOrEmbedResult = runCatching {
                    downloadPhotoCarouselPost(url, shortcode, onProgress)
                }.getOrNull()
                if (photoOrEmbedResult != null) {
                    return@withContext photoOrEmbedResult
                }
            }
            val elapsedSinceCheck = System.currentTimeMillis() - settings.lastYtDlpUpdateCheckMs
            val twelveHoursMs = 12L * 3600L * 1000L
            if (elapsedSinceCheck > twelveHoursMs) {
                Log.w(TAG, "Download failed (${firstError.message}); running self-healing yt-dlp update and retrying once...")
                onProgress(0f, "Updating downloader engine...")
                updateEngine()
                try {
                    executeDownload(url, shortcode, isTikTok, onProgress)
                } catch (retryError: Exception) {
                    if (!isTikTok) {
                        val fallbackResult = runCatching {
                            downloadPhotoCarouselPost(url, shortcode, onProgress)
                        }.getOrNull()
                        if (fallbackResult != null) return@withContext fallbackResult
                    }
                    throw Exception(cleanYtDlpErrorMessage(retryError.message, isTikTok), retryError)
                }
            } else {
                if (!isTikTok) {
                    val fallbackResult = runCatching {
                        downloadPhotoCarouselPost(url, shortcode, onProgress)
                    }.getOrNull()
                    if (fallbackResult != null) return@withContext fallbackResult
                }
                throw Exception(cleanYtDlpErrorMessage(firstError.message, isTikTok), firstError)
            }
        }
    }

    private fun isSlowMobileData(): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return@runCatching false
            val network = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
            val isMetered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            val downstreamKbps = caps.linkDownstreamBandwidthKbps
            isMetered && (downstreamKbps <= 0 || downstreamKbps < 5000)
        }.getOrDefault(false)
    }

    private fun executeDownload(
        url: String,
        shortcode: String,
        isTikTok: Boolean,
        onProgress: (Float, String) -> Unit
    ): ReelDownloadResult {
        val startTime = System.currentTimeMillis()
        val downloadDir = File(context.cacheDir, "reels_temp").apply { mkdirs() }
        val outputTemplate = File(downloadDir, "$shortcode.%(ext)s").absolutePath
        val slowMobile = isSlowMobileData()

        var creator = ""
        var creatorUsername = ""
        var caption = ""
        var filteredComments = emptyList<String>()

        onProgress(0f, if (isTikTok) "Connecting to TikTok..." else "Connecting to Instagram...")

        val request = YoutubeDLRequest(url).apply {
            buildDownloadOptions(outputTemplate, slowMobile).forEach { (flag, value) ->
                if (value != null) addOption(flag, value) else addOption(flag)
            }
        }

        var executionError: Exception? = null
        try {
            YoutubeDL.getInstance().execute(request) { progress, etaInSeconds, _ ->
                if (progress >= 0f) {
                    val pct = progress.coerceIn(0f, 100f)
                    val detail = if (etaInSeconds > 0 && pct < 99f) {
                        "Downloading video · ${pct.toInt()}% (${etaInSeconds}s)"
                    } else {
                        "Downloading video · ${pct.toInt()}%"
                    }
                    onProgress(pct, detail)
                }
            }
        } catch (e: Exception) {
            executionError = e
        }

        val infoJsonFile = File(downloadDir, "$shortcode.info.json")
        if (infoJsonFile.exists()) {
            try {
                val json = JsonParser.parseString(infoJsonFile.readText()).asJsonObject
                val uploader = json.get("uploader")?.asString?.trim().orEmpty()
                val channel = json.get("channel")?.asString?.trim().orEmpty()
                val uploaderId = json.get("uploader_id")?.asString?.trim().orEmpty()
                val rawTitle = json.get("title")?.asString?.trim().orEmpty()
                val titleHandle = if (rawTitle.startsWith("Video by ", ignoreCase = true)) {
                    rawTitle.substringAfter("Video by ", "").trim()
                } else ""
                creatorUsername = channel
                    .ifBlank { uploaderId }
                    .ifBlank { titleHandle }
                    .removePrefix("@")
                    .trim()
                creator = uploader.ifBlank { creatorUsername }
                caption = json.get("description")?.asString ?: ""
                val rawComments = json.getAsJsonArray("comments")?.mapNotNull { el ->
                    runCatching {
                        val obj = el.asJsonObject
                        RawReelComment(
                            author = obj.get("author")?.asString.orEmpty(),
                            text = obj.get("text")?.asString.orEmpty(),
                            likeCount = obj.get("like_count")?.asInt ?: 0
                        )
                    }.getOrNull()
                }.orEmpty()
                filteredComments = CommentFilter.filterSubstantiveComments(rawComments, caption)
            } catch (e: Exception) {
                Log.w(TAG, "Failed reading info.json for $shortcode: ${e.message}")
            } finally {
                runCatching { infoJsonFile.delete() }
            }
        }

        val elapsed = System.currentTimeMillis() - startTime
        val downloadedFiles = downloadDir.listFiles()?.filter { file ->
            file.name.startsWith(shortcode) &&
                !file.name.endsWith(".json") &&
                !file.name.endsWith(".part") &&
                !file.name.endsWith(".ytdl")
        } ?: emptyList()
        val videoFile = downloadedFiles.maxByOrNull { it.length() }

        if (executionError != null) {
            if (isNonFatalFfmpegWarningWithValidOutput(executionError.message, videoFile)) {
                Log.w(TAG, "Ignoring non-fatal ffmpeg-location warning; valid output exists (${videoFile!!.length()}B)")
            } else {
                throw Exception(cleanYtDlpErrorMessage(executionError.message, isTikTok), executionError)
            }
        }

        val resolvedVideo = videoFile ?: throw Exception("No video file downloaded for reel")
        val fileSize = resolvedVideo.length()
        if (fileSize <= 0L) {
            throw Exception("Downloaded video file is empty (0 bytes)")
        }
        Log.i(TAG, "Downloaded reel $shortcode: size=$fileSize bytes in ${elapsed}ms")

        return ReelDownloadResult(
            videoFile = resolvedVideo,
            creator = creator,
            caption = caption,
            durationMs = elapsed,
            fileSizeBytes = fileSize,
            creatorUsername = creatorUsername,
            comments = filteredComments
        )
    }

    private fun downloadPhotoCarouselPost(
        url: String,
        shortcode: String,
        onProgress: (Float, String) -> Unit
    ): ReelDownloadResult? {
        val startTime = System.currentTimeMillis()
        val downloadDir = File(context.cacheDir, "reels_temp").apply { mkdirs() }
        val http = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        onProgress(15f, "Fetching post media...")

        val candidateUrls = listOf(
            "https://www.instagram.com/p/$shortcode/embed/captioned/",
            "https://www.instagram.com/p/$shortcode/embed/",
            "https://www.instagram.com/p/$shortcode/?__a=1&__d=dis",
            url
        )

        var imageUrls = emptyList<String>()
        var videoUrl: String? = null
        var caption = ""
        var creator = ""

        for (target in candidateUrls) {
            val req = Request.Builder()
                .url(target)
                .header("User-Agent", CHROME_UA)
                .header("Accept-Language", "en-US,en;q=0.9")
                .apply {
                    if (target.contains("/embed")) {
                        header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
                        header("Sec-Fetch-Dest", "iframe")
                        header("Sec-Fetch-Mode", "navigate")
                        header("Sec-Fetch-Site", "cross-site")
                    } else if (target.contains("__a=1")) {
                        header("X-IG-App-ID", "936619743392459")
                        header("Accept", "*/*")
                    }
                }
                .get()
                .build()
            val html = runCatching {
                http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.string().orEmpty() else ""
                }
            }.getOrDefault("")
            if (html.isNotBlank()) {
                val foundVideo = extractInstagramVideoUrlFromHtml(html)
                if (!foundVideo.isNullOrBlank() && videoUrl == null) {
                    videoUrl = foundVideo
                }
                val (imgs, cap, cr) = extractInstagramPostMediaFromHtml(html)
                if (caption.isBlank() && cap.isNotBlank()) caption = cap
                if (creator.isBlank() && cr.isNotBlank()) creator = cr
                if (imgs.size > imageUrls.size) {
                    imageUrls = imgs
                }
                if (imageUrls.size > 1 || (imageUrls.isNotEmpty() && html.contains("contextJSON"))) {
                    break
                }
            }
        }

        if (caption.isBlank() || creator.isBlank()) {
            runCatching {
                val oembedReq = Request.Builder()
                    .url("https://www.instagram.com/api/v1/oembed/?url=https://www.instagram.com/p/$shortcode/")
                    .header("User-Agent", CHROME_UA)
                    .get()
                    .build()
                http.newCall(oembedReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val obj = JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject
                        if (caption.isBlank()) caption = obj.get("title")?.asString?.trim().orEmpty()
                        if (creator.isBlank()) creator = obj.get("author_name")?.asString?.trim().orEmpty()
                    }
                }
            }
        }

        // If HTML embed yielded a direct MP4 video_url (e.g., single-video /p/ post without carousel), download it directly
        if (!videoUrl.isNullOrBlank() && imageUrls.size <= 1) {
            val mp4File = File(downloadDir, "$shortcode.mp4")
            val downloadedVideo = runCatching {
                onProgress(35f, "Downloading post video...")
                val vReq = Request.Builder().url(videoUrl).header("User-Agent", CHROME_UA).get().build()
                http.newCall(vReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val bytes = resp.body?.bytes()
                        if (bytes != null && bytes.size > 1024) {
                            mp4File.writeBytes(bytes)
                            true
                        } else false
                    } else false
                }
            }.getOrDefault(false)
            if (downloadedVideo && mp4File.exists() && mp4File.length() > 1024L) {
                val elapsed = System.currentTimeMillis() - startTime
                return ReelDownloadResult(
                    videoFile = mp4File,
                    creator = creator,
                    caption = caption,
                    durationMs = elapsed,
                    fileSizeBytes = mp4File.length(),
                    creatorUsername = creator
                )
            }
        }

        // Last resort for single photo post: /p/<shortcode>/media/?size=l direct CDN redirect
        if (imageUrls.isEmpty()) {
            val mediaFallbackUrl = "https://www.instagram.com/p/$shortcode/media/?size=l"
            val directFile = File(downloadDir, "${shortcode}_slide_0.jpg")
            val gotDirect = runCatching {
                val req = Request.Builder().url(mediaFallbackUrl).header("User-Agent", CHROME_UA).get().build()
                http.newCall(req).execute().use { resp ->
                    val contentType = resp.header("Content-Type").orEmpty()
                    if (resp.isSuccessful && contentType.startsWith("image/", ignoreCase = true)) {
                        val bytes = resp.body?.bytes()
                        if (bytes != null && bytes.size > 1024) {
                            directFile.writeBytes(bytes)
                            true
                        } else false
                    } else false
                }
            }.getOrDefault(false)
            if (gotDirect) {
                val elapsed = System.currentTimeMillis() - startTime
                return ReelDownloadResult(
                    videoFile = directFile,
                    creator = creator,
                    caption = caption,
                    durationMs = elapsed,
                    fileSizeBytes = directFile.length(),
                    creatorUsername = creator,
                    imageFiles = listOf(directFile),
                    isPhotoPost = true
                )
            }
            return null
        }

        val downloadedImages = mutableListOf<File>()
        imageUrls.forEachIndexed { idx, imgUrl ->
            val imgFile = File(downloadDir, "${shortcode}_slide_$idx.jpg")
            runCatching {
                val req = Request.Builder().url(imgUrl).header("User-Agent", CHROME_UA).get().build()
                http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val bytes = resp.body?.bytes()
                        if (bytes != null && bytes.isNotEmpty()) {
                            imgFile.writeBytes(bytes)
                            downloadedImages.add(imgFile)
                        }
                    }
                }
            }
            val pct = 20f + ((idx + 1).toFloat() / imageUrls.size.toFloat()) * 75f
            onProgress(pct, "Downloading image ${idx + 1}/${imageUrls.size}...")
        }

        if (downloadedImages.isEmpty()) return null

        val elapsed = System.currentTimeMillis() - startTime
        val totalBytes = downloadedImages.sumOf { it.length() }
        return ReelDownloadResult(
            videoFile = downloadedImages.first(),
            creator = creator,
            caption = caption,
            durationMs = elapsed,
            fileSizeBytes = totalBytes,
            creatorUsername = creator,
            imageFiles = downloadedImages,
            isPhotoPost = true
        )
    }
}
