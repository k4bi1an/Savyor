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
    val isPhotoPost: Boolean = false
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

        fun isPhotoOnlyError(errorMessage: String?): Boolean {
            val msg = errorMessage.orEmpty().lowercase()
            return msg.contains("there is no video in this post") ||
                msg.contains("no video formats found") ||
                msg.contains("requested format is not available") && msg.contains("image") ||
                msg.contains("unsupported url") && msg.contains("/p/")
        }

        fun extractInstagramPostMediaFromHtml(html: String): Triple<List<String>, String, String> {
            val imageUrls = LinkedHashSet<String>()
            var caption = ""
            var creator = ""

            // 1. Check embedded JSON arrays / display_url / edge_sidecar_to_children
            Regex(""""display_url"\s*:\s*"(https:[^"]+)"""").findAll(html).forEach { m ->
                val raw = m.groupValues[1].replace("\\u0026", "&").replace("\\/", "/")
                if (raw.startsWith("http")) imageUrls.add(raw)
            }
            Regex(""""image_versions2"\s*:\s*\{\s*"candidates"\s*:\s*\[\s*\{\s*[^}]*"url"\s*:\s*"(https:[^"]+)"""").findAll(html).forEach { m ->
                val raw = m.groupValues[1].replace("\\u0026", "&").replace("\\/", "/")
                if (raw.startsWith("http")) imageUrls.add(raw)
            }

            // 2. Fallback to og:image meta tag
            if (imageUrls.isEmpty()) {
                Regex("""<meta\s+(?:property|name)="og:image"\s+content="([^"]+)"""", RegexOption.IGNORE_CASE)
                    .findAll(html).forEach { m ->
                        val raw = m.groupValues[1].replace("&amp;", "&")
                        if (raw.startsWith("http")) imageUrls.add(raw)
                    }
            }

            // 3. Caption / creator from og:description or JSON
            Regex("""<meta\s+(?:property|name)="og:description"\s+content="([^"]*)"""", RegexOption.IGNORE_CASE)
                .find(html)?.let { m ->
                    caption = m.groupValues[1].replace("&amp;", "&").replace("&quot;", "\"")
                }
            Regex(""""username"\s*:\s*"([A-Za-z0-9._]+)"""").find(html)?.let { m ->
                creator = m.groupValues[1]
            }

            return Triple(imageUrls.toList().take(10), caption, creator)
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
        init()
        val settings = EncryptedSettingsManager(context.applicationContext)
        try {
            executeDownload(url, shortcode, onProgress)
        } catch (firstError: Exception) {
            if (url.contains("/p/", ignoreCase = true) || isPhotoOnlyError(firstError.message)) {
                val photoResult = runCatching {
                    downloadPhotoCarouselPost(url, shortcode, onProgress)
                }.getOrNull()
                if (photoResult != null) {
                    return@withContext photoResult
                }
            }
            val elapsedSinceCheck = System.currentTimeMillis() - settings.lastYtDlpUpdateCheckMs
            val twelveHoursMs = 12L * 3600L * 1000L
            if (elapsedSinceCheck > twelveHoursMs) {
                Log.w(TAG, "Download failed (${firstError.message}); running self-healing yt-dlp update and retrying once...")
                onProgress(0f, "Updating downloader engine...")
                updateEngine()
                executeDownload(url, shortcode, onProgress)
            } else {
                throw firstError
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
        onProgress: (Float, String) -> Unit
    ): ReelDownloadResult {
        val startTime = System.currentTimeMillis()
        val downloadDir = File(context.cacheDir, "reels_temp").apply { mkdirs() }
        val outputTemplate = File(downloadDir, "$shortcode.%(ext)s").absolutePath
        val slowMobile = isSlowMobileData()

        var creator = ""
        var creatorUsername = ""
        var caption = ""

        onProgress(0f, "Connecting to Instagram...")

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
                throw executionError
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
            creatorUsername = creatorUsername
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
            url,
            "https://www.instagram.com/p/$shortcode/embed/captioned/"
        )

        var imageUrls = emptyList<String>()
        var caption = ""
        var creator = ""

        for (target in candidateUrls) {
            val req = Request.Builder()
                .url(target)
                .header("User-Agent", CHROME_UA)
                .header("Accept-Language", "en-US,en;q=0.9")
                .get()
                .build()
            val html = runCatching {
                http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.string().orEmpty() else ""
                }
            }.getOrDefault("")
            if (html.isNotBlank()) {
                val (imgs, cap, cr) = extractInstagramPostMediaFromHtml(html)
                if (imgs.isNotEmpty()) {
                    imageUrls = imgs
                    if (caption.isBlank()) caption = cap
                    if (creator.isBlank()) creator = cr
                    break
                }
            }
        }

        if (imageUrls.isEmpty()) return null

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
