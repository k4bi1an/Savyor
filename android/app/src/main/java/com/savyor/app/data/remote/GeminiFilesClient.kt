package com.savyor.app.data.remote

import android.util.Base64
import android.util.Log
import androidx.annotation.Keep
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonDeserializer
import com.google.gson.JsonParser
import com.google.gson.JsonSyntaxException
import com.google.gson.annotations.SerializedName
import com.savyor.app.data.local.QuotaTracker
import com.savyor.app.domain.model.GeminiReelAnalysis
import com.savyor.app.domain.model.IdentifiedProduct
import com.savyor.app.domain.model.KeyMomentAnalysis
import com.savyor.app.domain.model.StructuredContent
import com.savyor.app.domain.model.UnnamedProductHint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

class GeminiApiException(val statusCode: Int, message: String) : Exception(message)
class GeminiStageException(val stage: String, message: String, cause: Throwable? = null) : Exception(message, cause)

@Keep
data class GeminiPart(
    @SerializedName("text") val text: String? = null,
    @SerializedName("thought") val thought: Boolean? = null
)

@Keep
data class GeminiContent(
    @SerializedName("parts") val parts: List<GeminiPart>? = null
)

@Keep
data class GeminiCandidate(
    @SerializedName("content") val content: GeminiContent? = null,
    @SerializedName("finishReason") val finishReason: String? = null
)

@Keep
data class GeminiUsageMetadata(
    @SerializedName("promptTokenCount") val promptTokenCount: Long? = null,
    @SerializedName("candidatesTokenCount") val candidatesTokenCount: Long? = null,
    @SerializedName("totalTokenCount") val totalTokenCount: Long? = null
)

@Keep
data class GeminiApiResponse(
    @SerializedName("candidates") val candidates: List<GeminiCandidate>? = null,
    @SerializedName("usageMetadata") val usageMetadata: GeminiUsageMetadata? = null
)

enum class GeminiModelOption(val modeKey: String, val displayName: String, val pingModelId: String) {
    AUTO("AUTO", "Auto (Recommended)", "gemini-3.8-flash"),
    GEMINI_3_8_FLASH("gemini-3.8-flash", "Gemini 3.8 Flash", "gemini-3.8-flash"),
    GEMINI_3_5_FLASH_LITE("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite", "gemini-3.5-flash-lite");

    companion object {
        fun fromModeKey(key: String?): GeminiModelOption {
            if (key.equals("gemini-4-hydrogen", ignoreCase = true)) return AUTO
            return entries.firstOrNull { it.modeKey.equals(key, ignoreCase = true) } ?: AUTO
        }
    }
}

interface IGeminiClient {
    suspend fun analyzeReel(
        apiKey: String,
        videoFile: File,
        prompt: String
    ): GeminiReelAnalysis

    suspend fun analyzeReel(
        apiKey: String,
        videoFile: File,
        prompt: String,
        modelMode: String
    ): GeminiReelAnalysis = analyzeReel(apiKey, videoFile, prompt)

    suspend fun analyzeReel(
        apiKey: String,
        videoFile: File,
        prompt: String,
        modelMode: String,
        onProgress: (stage: String, progressPct: Float, detail: String) -> Unit
    ): GeminiReelAnalysis = analyzeReel(apiKey, videoFile, prompt, modelMode)

    suspend fun analyzeReel(
        apiKey: String,
        videoFile: File,
        prompt: String,
        modelMode: String,
        lowMediaResolution: Boolean,
        onProgress: (stage: String, progressPct: Float, detail: String) -> Unit
    ): GeminiReelAnalysis = analyzeReel(apiKey, videoFile, prompt, modelMode, onProgress)

    suspend fun analyzeYouTubeVideo(
        apiKey: String,
        videoId: String,
        platform: SourcePlatform,
        durationSec: Int?,
        prompt: String,
        modelMode: String = "gemini-3.5-flash-lite",
        storageKey: String = "yt_$videoId",
        checkpointStore: InteractionCheckpointStore? = null,
        onProgress: (stage: String, progressPct: Float, detail: String) -> Unit = { _, _, _ -> }
    ): GeminiReelAnalysis = throw UnsupportedOperationException("YouTube analysis not implemented")

    suspend fun analyzePhotoPost(
        apiKey: String,
        imageFiles: List<File>,
        prompt: String,
        modelMode: String = "AUTO",
        onProgress: (stage: String, progressPct: Float, detail: String) -> Unit = { _, _, _ -> }
    ): GeminiReelAnalysis = analyzeReel(apiKey, imageFiles.first(), prompt, modelMode, onProgress)

    suspend fun identifyProductsWithSearch(
        apiKey: String,
        productFrames: List<Pair<UnnamedProductHint, File>>,
        modelMode: String = "AUTO"
    ): List<IdentifiedProduct> = emptyList()

    suspend fun testConnection(apiKey: String): Result<String>

    suspend fun testConnection(apiKey: String, modelMode: String): Result<String> = testConnection(apiKey)
}

class GeminiFilesClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build(),
    private val gson: Gson = GsonBuilder().disableHtmlEscaping().create(),
    private val quotaTracker: QuotaTracker? = null,
    private val pollIntervalMs: Long = 5_000L,
    private val maxPollDurationMs: Long = 15 * 60 * 1000L,
    private val delayFn: suspend (Long) -> Unit = { ms -> delay(ms) }
) : IGeminiClient {

    companion object {
        private const val TAG = "GeminiClient"
        private const val BASE_URL = "https://generativelanguage.googleapis.com"
        const val API_REVISION = "2026-05-20"
        const val MODEL_NAME = "gemini-3.8-flash"
        const val YOUTUBE_PRIMARY_MODEL = "gemini-3.5-flash-lite"
        const val LONG_VIDEO_THRESHOLD_SEC = 300 // 5 minutes
        private const val CHUNK_SIZE = 8 * 1024 * 1024 // 8 MB required chunk granularity
        private const val MAX_OUTPUT_TOKENS = 65536

        private fun logI(msg: String) {
            runCatching { Log.i(TAG, msg) }
        }

        private fun logW(msg: String) {
            runCatching { Log.w(TAG, msg) }
        }

        private fun logE(msg: String) {
            runCatching { Log.e(TAG, msg) }
        }

        val FALLBACK_CHAIN = listOf(
            "gemini-3.8-flash",
            "gemini-3.5-flash-lite",
            "gemini-3.6-flash"
        )

        private val THINKING_LOW_MODELS = setOf(
            "gemini-3.8-flash"
        )

        fun resolveModelChain(modelMode: String?): List<String> {
            val trimmed = modelMode?.trim().orEmpty()
            return if (
                trimmed.isBlank() ||
                trimmed.equals("AUTO", ignoreCase = true) ||
                trimmed.equals("gemini-4-hydrogen", ignoreCase = true)
            ) {
                FALLBACK_CHAIN
            } else {
                listOf(trimmed)
            }
        }

        private val DEFAULT_GSON: Gson = Gson()

        private val RESILIENT_GSON: Gson = GsonBuilder()
            .registerTypeAdapter(
                KeyMomentAnalysis::class.java,
                JsonDeserializer { json, _, _ ->
                    val obj = json.asJsonObject
                    val tsElem = obj.get("timestamp_sec") ?: obj.get("timestamp")
                    val sec = parseFlexibleTimestampSec(tsElem?.asString ?: tsElem?.toString() ?: "0")
                    val label = obj.get("label")?.asString ?: ""
                    KeyMomentAnalysis(timestampSec = sec, label = label)
                }
            )
            .registerTypeAdapter(
                StructuredContent::class.java,
                JsonDeserializer { json, _, _ ->
                    runCatching {
                        if (json.isJsonObject) {
                            DEFAULT_GSON.fromJson(json, StructuredContent::class.java)
                        } else {
                            StructuredContent(noteType = "general")
                        }
                    }.getOrElse {
                        val noteType = runCatching {
                            if (json.isJsonObject) json.asJsonObject.get("note_type")?.asString else null
                        }.getOrNull() ?: "general"
                        StructuredContent(noteType = noteType)
                    }
                }
            )
            .create()

        internal fun parseFlexibleTimestampSec(raw: String?): Int {
            if (raw.isNullOrBlank()) return 0
            val clean = raw.trim().trim('"')
            clean.toDoubleOrNull()?.let { return it.toInt().coerceAtLeast(0) }
            val parts = clean.split(":")
            return when (parts.size) {
                2 -> {
                    val m = parts[0].trim().toIntOrNull() ?: 0
                    val s = parts[1].trim().toDoubleOrNull()?.toInt() ?: 0
                    (m * 60 + s).coerceAtLeast(0)
                }
                3 -> {
                    val h = parts[0].trim().toIntOrNull() ?: 0
                    val m = parts[1].trim().toIntOrNull() ?: 0
                    val s = parts[2].trim().toDoubleOrNull()?.toInt() ?: 0
                    (h * 3600 + m * 60 + s).coerceAtLeast(0)
                }
                else -> 0
            }
        }

        fun resolveYouTubeModelChain(modelMode: String?): List<String> {
            val trimmed = modelMode?.trim().orEmpty()
            return if (
                trimmed.isBlank() ||
                trimmed.equals("AUTO", ignoreCase = true) ||
                trimmed.equals("gemini-4-hydrogen", ignoreCase = true) ||
                trimmed.equals(YOUTUBE_PRIMARY_MODEL, ignoreCase = true)
            ) {
                listOf(YOUTUBE_PRIMARY_MODEL, "gemini-3.8-flash")
            } else {
                listOf(trimmed, YOUTUBE_PRIMARY_MODEL).distinct()
            }
        }

        fun shouldUseAgenticYouTubeMode(platform: SourcePlatform, durationSec: Int?): Boolean {
            if (platform == SourcePlatform.YOUTUBE_SHORT) return false
            return durationSec != null && durationSec >= LONG_VIDEO_THRESHOLD_SEC
        }

        fun mapYouTubeErrorMessage(statusCode: Int, rawMessage: String): String {
            val msg = rawMessage.lowercase()
            if (statusCode == 429 ||
                msg.contains("resource_exhausted") ||
                msg.contains("quota") ||
                msg.contains("rate limit") ||
                msg.contains("8 hour") ||
                msg.contains("daily limit")
            ) {
                return "Daily YouTube or AI quota reached — try again later"
            }
            if (msg.contains("private") ||
                msg.contains("unlisted") ||
                msg.contains("age") ||
                msg.contains("restricted") ||
                msg.contains("unavailable") ||
                msg.contains("not found") ||
                msg.contains("can't access") ||
                msg.contains("cannot access") ||
                msg.contains("permission_denied") ||
                statusCode in listOf(403, 404)
            ) {
                return "Only public YouTube videos can be analyzed"
            }
            if (statusCode == 504 && msg.contains("timed out")) {
                return rawMessage.ifBlank { "YouTube analysis timed out — tap Retry to resume" }
            }
            return ErrorMessageMapper.mapMessage(
                rawMessage = rawMessage,
                statusCode = statusCode.takeIf { it > 0 },
                stage = "AI Analysis",
                platform = SourcePlatform.YOUTUBE_VIDEO
            ).userMessage
        }

        fun filterValidKeyMoments(
            moments: List<KeyMomentAnalysis>,
            durationSec: Int?
        ): List<KeyMomentAnalysis> {
            return moments.filter { m ->
                m.timestampSec >= 0 && (durationSec == null || durationSec <= 0 || m.timestampSec <= durationSec)
            }
        }
    }

    override suspend fun testConnection(apiKey: String): Result<String> = testConnection(apiKey, "AUTO")

    override suspend fun testConnection(apiKey: String, modelMode: String): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext Result.failure(Exception("API key is blank"))
        }
        val modelChain = resolveModelChain(modelMode)
        val pingClient = client.newBuilder()
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(18, TimeUnit.SECONDS)
            .build()

        var lastError: Exception? = null
        for ((index, modelId) in modelChain.withIndex()) {
            try {
                val url = "$BASE_URL/v1beta/models/$modelId:generateContent?key=$cleanKey"
                val payload = buildPingPayload(modelId)
                val request = Request.Builder()
                    .url(url)
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()

                pingClient.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (response.isSuccessful) {
                        recordUsageIfPresent(body)
                        val msg = if (modelMode.equals("AUTO", ignoreCase = true) && index > 0) {
                            "Connected via fallback ($modelId)"
                        } else {
                            "Connected ($modelId)"
                        }
                        return@withContext Result.success(msg)
                    } else {
                        if (response.code == 429) {
                            quotaTracker?.recordRateLimit429()
                        }
                        val err = extractConciseApiError(body, response.code)
                        throw GeminiApiException(response.code, "HTTP ${response.code} ($modelId): $err")
                    }
                }
            } catch (e: Exception) {
                lastError = e
                val hasNext = index < modelChain.lastIndex
                if (hasNext && shouldFallbackToNextModel(e)) {
                    logW("testConnection $modelId failed (${e.message}); falling back to ${modelChain[index + 1]}")
                    continue
                }
                return@withContext Result.failure(e)
            }
        }
        Result.failure(lastError ?: Exception("Connection test failed"))
    }

    override suspend fun analyzeReel(
        apiKey: String,
        videoFile: File,
        prompt: String
    ): GeminiReelAnalysis = analyzeReel(apiKey, videoFile, prompt, "AUTO") { _, _, _ -> }

    override suspend fun analyzeReel(
        apiKey: String,
        videoFile: File,
        prompt: String,
        modelMode: String
    ): GeminiReelAnalysis = analyzeReel(apiKey, videoFile, prompt, modelMode) { _, _, _ -> }

    override suspend fun analyzeReel(
        apiKey: String,
        videoFile: File,
        prompt: String,
        modelMode: String,
        onProgress: (stage: String, progressPct: Float, detail: String) -> Unit
    ): GeminiReelAnalysis = analyzeReel(
        apiKey = apiKey,
        videoFile = videoFile,
        prompt = prompt,
        modelMode = modelMode,
        lowMediaResolution = false,
        onProgress = onProgress
    )

    override suspend fun analyzeReel(
        apiKey: String,
        videoFile: File,
        prompt: String,
        modelMode: String,
        lowMediaResolution: Boolean,
        onProgress: (stage: String, progressPct: Float, detail: String) -> Unit
    ): GeminiReelAnalysis = withContext(Dispatchers.IO) {
        require(apiKey.isNotBlank()) { "Gemini API key is not configured. Please enter your key in Settings." }
        require(videoFile.exists() && videoFile.length() > 0) { "Video file does not exist or is empty" }

        val modelChain = resolveModelChain(modelMode)
        var remoteFileName: String? = null
        val analyzeClient = client.newBuilder()
            .readTimeout(55, TimeUnit.SECONDS)
            .callTimeout(65, TimeUnit.SECONDS)
            .build()

        try {
            // 1. Upload once via Resumable Files API
            logI("Starting resumable upload for ${videoFile.name} (${videoFile.length()} bytes)")
            onProgress("UPLOADING", 0f, "Starting upload...")
            val fileResource = try {
                executeWithRetry("Upload") {
                    uploadFileResumable(apiKey, videoFile, "video/mp4") { pct ->
                        onProgress("UPLOADING", pct * 0.85f, "Uploading video · ${pct.toInt()}%")
                    }
                }
            } catch (e: Exception) {
                throw GeminiStageException("Upload", e.message ?: "Video upload failed", e)
            }
            val fileUri = fileResource.fileUri
            remoteFileName = fileResource.fileName
            logI("Uploaded video: name=$remoteFileName uri=$fileUri")

            // 2. Poll until ACTIVE before calling generateContent
            onProgress("UPLOADING", 90f, "Processing video on Gemini...")
            try {
                waitForFileActive(apiKey, remoteFileName)
            } catch (e: Exception) {
                throw GeminiStageException("Upload", e.message ?: "Uploaded file processing failed", e)
            }
            onProgress("UPLOADING", 100f, "Upload complete")

            // 3. Iterate model fallback chain reusing the exact same fileUri
            var lastError: Exception? = null
            for ((index, modelId) in modelChain.withIndex()) {
                try {
                    val label = GeminiModelOption.fromModeKey(modelId).let {
                        if (it == GeminiModelOption.AUTO) modelId else it.displayName
                    }
                    val detailMsg = if (index == 0) "Analyzing with $label..." else "Switching to $label..."
                    onProgress("ANALYZING", (index * 15f).coerceAtMost(45f), detailMsg)
                    logI("Attempting generateContent with model=$modelId (${index + 1}/${modelChain.size})")
                    val analysis = generateContentWithFile(
                        httpClient = analyzeClient,
                        apiKey = apiKey,
                        modelId = modelId,
                        fileUri = fileUri,
                        prompt = prompt,
                        lowMediaResolution = lowMediaResolution
                    )
                    return@withContext analysis.copy(modelUsed = modelId)
                } catch (e: Exception) {
                    lastError = e
                    val hasNext = index < modelChain.lastIndex
                    if (hasNext && shouldFallbackToNextModel(e)) {
                        logW("Model $modelId failed (${e.message}); falling back to ${modelChain[index + 1]}")
                        continue
                    }
                    throw GeminiStageException("AI Analysis", e.message ?: "AI analysis failed", e)
                }
            }
            throw GeminiStageException(
                "AI Analysis",
                lastError?.message ?: "All Gemini models failed",
                lastError
            )
        } finally {
            remoteFileName?.let { name ->
                try {
                    deleteRemoteFile(apiKey, name)
                    logI("Deleted remote Gemini file: $name")
                } catch (e: Exception) {
                    logW("Failed to delete remote file $name: ${e.message}")
                }
            }
        }
    }

    override suspend fun analyzePhotoPost(
        apiKey: String,
        imageFiles: List<File>,
        prompt: String,
        modelMode: String,
        onProgress: (stage: String, progressPct: Float, detail: String) -> Unit
    ): GeminiReelAnalysis = withContext(Dispatchers.IO) {
        require(apiKey.isNotBlank()) { "Gemini API key is not configured. Please enter your key in Settings." }
        val validImages = imageFiles.filter { it.exists() && it.length() > 0L }
        require(validImages.isNotEmpty()) { "No image files available for photo post" }

        val modelChain = resolveModelChain(modelMode)
        val analyzeClient = client.newBuilder()
            .readTimeout(55, TimeUnit.SECONDS)
            .callTimeout(65, TimeUnit.SECONDS)
            .build()

        onProgress("UPLOADING", 70f, "Preparing images...")
        val cappedImages = validImages.take(12)
        val inlineParts = cappedImages.flatMapIndexed { idx, file ->
            val mime = when {
                file.name.endsWith(".webp", ignoreCase = true) -> "image/webp"
                file.name.endsWith(".png", ignoreCase = true) -> "image/png"
                else -> "image/jpeg"
            }
            val b64 = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
            listOf(
                mapOf("text" to "Slide ${idx + 1} of ${cappedImages.size}:"),
                mapOf(
                    "inline_data" to mapOf(
                        "mime_type" to mime,
                        "data" to b64
                    )
                )
            )
        }
        onProgress("UPLOADING", 100f, "Images ready")

        var lastError: Exception? = null
        for ((index, modelId) in modelChain.withIndex()) {
            try {
                onProgress("ANALYZING", (index * 15f).coerceAtMost(45f), "Analyzing post images...")
                val url = "$BASE_URL/v1beta/models/$modelId:generateContent?key=$apiKey"
                val generationConfig = LinkedHashMap<String, Any>().apply {
                    put("responseMimeType", "application/json")
                    put("maxOutputTokens", MAX_OUTPUT_TOKENS)
                    if (modelId in THINKING_LOW_MODELS) {
                        put("thinkingConfig", mapOf("thinkingLevel" to "low"))
                    }
                }
                val payload = gson.toJson(
                    mapOf(
                        "contents" to listOf(
                            mapOf(
                                "role" to "user",
                                "parts" to inlineParts + listOf(mapOf("text" to prompt))
                            )
                        ),
                        "generationConfig" to generationConfig
                    )
                )
                val request = Request.Builder()
                    .url(url)
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()

                val (statusCode, responseBody) = analyzeClient.newCall(request).execute().use { resp ->
                    Pair(resp.code, resp.body?.string().orEmpty())
                }
                if (statusCode !in 200..299) {
                    if (statusCode == 429) {
                        quotaTracker?.recordRateLimit429()
                    }
                    val err = extractConciseApiError(responseBody, statusCode)
                    throw GeminiApiException(statusCode, "HTTP $statusCode ($modelId): $err")
                }
                recordUsageIfPresent(responseBody)
                return@withContext parseGeminiResponse(responseBody).copy(modelUsed = modelId)
            } catch (e: Exception) {
                lastError = e
                val hasNext = index < modelChain.lastIndex
                if (hasNext && shouldFallbackToNextModel(e)) {
                    logW("Photo post model $modelId failed (${e.message}); falling back to ${modelChain[index + 1]}")
                    continue
                }
                throw GeminiStageException("AI Analysis", e.message ?: "AI analysis failed", e)
            }
        }
        throw GeminiStageException("AI Analysis", lastError?.message ?: "All Gemini models failed", lastError)
    }

    internal fun shouldFallbackToNextModel(e: Exception): Boolean {
        val msg = e.message.orEmpty()
        if (msg.contains("API key not valid", ignoreCase = true) ||
            msg.contains("API_KEY_INVALID", ignoreCase = true) ||
            msg.contains("PERMISSION_DENIED", ignoreCase = true)
        ) {
            return false
        }
        if (e is InterruptedIOException || e is java.net.SocketTimeoutException || e is java.io.IOException) return true
        if (e is GeminiApiException) {
            if (e.statusCode in listOf(401, 403)) return false
            return e.statusCode in listOf(400, 404, 429, 500, 502, 503, 504)
        }
        return listOf(
            "MAX_TOKENS",
            "truncated",
            "timeout",
            "canceled",
            "429",
            "503",
            "500",
            "404",
            "400",
            "JsonSyntaxException",
            "MalformedJsonException",
            "End of input"
        ).any { msg.contains(it, ignoreCase = true) } || e is JsonSyntaxException
    }

    private suspend fun <T> executeWithRetry(
        tag: String = "API",
        maxAttempts: Int = 3,
        backoffDelaysMs: List<Long> = listOf(1500L, 3500L, 7000L),
        block: suspend () -> T
    ): T {
        var lastException: Exception? = null
        for (attempt in 1..maxAttempts) {
            try {
                return block()
            } catch (e: Exception) {
                lastException = e
                val isTransient = isTransientError(e)
                if (!isTransient || attempt == maxAttempts) {
                    logE("[$tag] Fatal or exhausted attempt $attempt/$maxAttempts (${e.message})")
                    throw e
                }
                val delayMs = backoffDelaysMs.getOrElse(attempt - 1) { 7000L }
                logW("[$tag] Transient error on attempt $attempt/$maxAttempts (${e.message}). Retrying in ${delayMs}ms...")
                delay(delayMs)
            }
        }
        throw lastException ?: Exception("[$tag] Operation failed after $maxAttempts attempts")
    }

    private fun isTransientError(e: Exception): Boolean {
        if (e is java.net.SocketTimeoutException || e is java.io.IOException) return true
        if (e is GeminiApiException) {
            return e.statusCode in listOf(429, 500, 502, 503, 504)
        }
        val msg = e.message ?: ""
        return listOf("429", "500", "502", "503", "504", "timeout", "SocketTimeout", "UNAVAILABLE", "RESOURCE_EXHAUSTED").any {
            msg.contains(it, ignoreCase = true)
        }
    }

    @Keep
    private data class RemoteFileResource(val fileName: String, val fileUri: String)

    private fun uploadFileResumable(
        apiKey: String,
        mediaFile: File,
        mimeType: String,
        onUploadProgress: (Float) -> Unit = {}
    ): RemoteFileResource {
        val fileLength = mediaFile.length()
        val startUrl = "$BASE_URL/upload/v1beta/files?key=$apiKey"
        val metadataJson = """{"file": {"display_name": "${mediaFile.nameWithoutExtension}"}}"""

        val startRequest = Request.Builder()
            .url(startUrl)
            .post(metadataJson.toRequestBody("application/json".toMediaType()))
            .header("X-Goog-Upload-Protocol", "resumable")
            .header("X-Goog-Upload-Command", "start")
            .header("X-Goog-Upload-Header-Content-Length", fileLength.toString())
            .header("X-Goog-Upload-Header-Content-Type", mimeType)
            .build()

        val uploadUrl = client.newCall(startRequest).execute().use { resp ->
            if (!resp.isSuccessful) {
                val err = extractConciseApiError(resp.body?.string().orEmpty(), resp.code)
                throw GeminiApiException(resp.code, "HTTP ${resp.code}: $err")
            }
            resp.header("X-Goog-Upload-URL")
                ?: throw Exception("Missing X-Goog-Upload-URL in upload initiation response")
        }

        val raf = RandomAccessFile(mediaFile, "r")
        var offset = 0L
        var finalResponseBody = ""

        try {
            while (offset < fileLength) {
                val remaining = fileLength - offset
                val currentChunkSize = minOf(CHUNK_SIZE.toLong(), remaining).toInt()
                val isLastChunk = (offset + currentChunkSize) >= fileLength

                val buffer = ByteArray(currentChunkSize)
                raf.seek(offset)
                raf.readFully(buffer)

                val command = if (isLastChunk) "upload, finalize" else "upload"
                val chunkRequest = Request.Builder()
                    .url(uploadUrl)
                    .post(buffer.toRequestBody("application/octet-stream".toMediaType()))
                    .header("X-Goog-Upload-Offset", offset.toString())
                    .header("X-Goog-Upload-Command", command)
                    .build()

                client.newCall(chunkRequest).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val err = extractConciseApiError(resp.body?.string().orEmpty(), resp.code)
                        throw GeminiApiException(resp.code, "Chunk upload HTTP ${resp.code}: $err")
                    }
                    if (isLastChunk) {
                        finalResponseBody = resp.body?.string().orEmpty()
                    }
                }
                offset += currentChunkSize
                val pct = ((offset.toFloat() / fileLength.coerceAtLeast(1L).toFloat()) * 100f).coerceIn(0f, 100f)
                onUploadProgress(pct)
            }
        } finally {
            raf.close()
        }

        val json = JsonParser.parseString(finalResponseBody).asJsonObject
        val fileObj = json.getAsJsonObject("file")
            ?: throw Exception("Invalid upload response: $finalResponseBody")

        val name = fileObj.get("name").asString
        val uri = fileObj.get("uri").asString
        return RemoteFileResource(fileName = name, fileUri = uri)
    }

    private suspend fun waitForFileActive(apiKey: String, fileName: String) {
        val checkUrl = "$BASE_URL/v1beta/$fileName?key=$apiKey"
        val backoffMs = listOf(500L, 800L, 1200L, 1500L)
        var attempts = 0
        while (attempts < 30) {
            val request = Request.Builder().url(checkUrl).get().build()
            val state = client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val err = extractConciseApiError(resp.body?.string().orEmpty(), resp.code)
                    throw GeminiApiException(resp.code, "File status HTTP ${resp.code}: $err")
                }
                val json = JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject
                json.get("state")?.asString
                    ?: json.getAsJsonObject("file")?.get("state")?.asString
                    ?: "UNKNOWN"
            }

            if (state == "ACTIVE") {
                logI("File $fileName is ACTIVE")
                return
            }
            if (state == "FAILED") {
                throw Exception("Remote Gemini file processing failed (state=FAILED)")
            }

            delay(backoffMs.getOrElse(attempts) { 1500L })
            attempts++
        }
        throw Exception("Timeout waiting for file $fileName to become ACTIVE")
    }

    internal fun buildGenerateContentPayload(
        modelId: String,
        fileUri: String,
        prompt: String,
        lowMediaResolution: Boolean = false
    ): String {
        val generationConfig = LinkedHashMap<String, Any>().apply {
            put("responseMimeType", "application/json")
            put("maxOutputTokens", MAX_OUTPUT_TOKENS)
            if (lowMediaResolution) {
                put("mediaResolution", "MEDIA_RESOLUTION_LOW")
            }
            if (modelId in THINKING_LOW_MODELS) {
                put("thinkingConfig", mapOf("thinkingLevel" to "low"))
            }
        }

        val payload = mapOf(
            "contents" to listOf(
                mapOf(
                    "role" to "user",
                    "parts" to listOf(
                        mapOf(
                            "file_data" to mapOf(
                                "file_uri" to fileUri,
                                "mime_type" to "video/mp4"
                            )
                        ),
                        mapOf(
                            "text" to prompt
                        )
                    )
                )
            ),
            "generationConfig" to generationConfig
        )
        return gson.toJson(payload)
    }

    internal fun buildPingPayload(modelId: String): String {
        val generationConfig = LinkedHashMap<String, Any>().apply {
            put("maxOutputTokens", 256)
            if (modelId in THINKING_LOW_MODELS) {
                put("thinkingConfig", mapOf("thinkingLevel" to "low"))
            }
        }
        val payload = mapOf(
            "contents" to listOf(
                mapOf(
                    "role" to "user",
                    "parts" to listOf(mapOf("text" to "Reply with OK"))
                )
            ),
            "generationConfig" to generationConfig
        )
        return gson.toJson(payload)
    }

    private fun generateContentWithFile(
        httpClient: OkHttpClient,
        apiKey: String,
        modelId: String,
        fileUri: String,
        prompt: String,
        lowMediaResolution: Boolean = false
    ): GeminiReelAnalysis {
        val url = "$BASE_URL/v1beta/models/$modelId:generateContent?key=$apiKey"
        val requestBodyJson = buildGenerateContentPayload(modelId, fileUri, prompt, lowMediaResolution)

        val request = Request.Builder()
            .url(url)
            .post(requestBodyJson.toRequestBody("application/json".toMediaType()))
            .build()

        val (statusCode, responseBody) = httpClient.newCall(request).execute().use { resp ->
            Pair(resp.code, resp.body?.string().orEmpty())
        }

        if (statusCode !in 200..299) {
            if (statusCode == 429) {
                quotaTracker?.recordRateLimit429()
            }
            val err = extractConciseApiError(responseBody, statusCode)
            throw GeminiApiException(statusCode, "HTTP $statusCode ($modelId): $err")
        }

        recordUsageIfPresent(responseBody)
        return parseGeminiResponse(responseBody)
    }

    private fun recordUsageIfPresent(responseJson: String) {
        val tracker = quotaTracker ?: return
        runCatching {
            val apiResponse = gson.fromJson(responseJson, GeminiApiResponse::class.java)
            val totalTokens = apiResponse?.usageMetadata?.totalTokenCount ?: 0L
            tracker.recordSuccess(totalTokens)
        }
    }

    fun parseGeminiResponse(responseJson: String): GeminiReelAnalysis {
        val apiResponse = gson.fromJson(responseJson, GeminiApiResponse::class.java)
            ?: throw Exception("Empty response from Gemini")
        val candidates = apiResponse.candidates
            ?: throw Exception("No candidates returned from Gemini")

        if (candidates.isEmpty()) throw Exception("Empty candidates array from Gemini")

        val firstCandidate = candidates[0]
        val finishReason = firstCandidate.finishReason
        if (finishReason.equals("MAX_TOKENS", ignoreCase = true)) {
            throw Exception("Response truncated (finishReason=MAX_TOKENS)")
        }

        val parts = firstCandidate.content?.parts
        if (parts.isNullOrEmpty()) {
            throw Exception("Gemini returned no parts (finishReason=${finishReason ?: "UNKNOWN"})")
        }

        // Skip internal reasoning parts where thought == true
        val nonThoughtText = parts
            .filter { part -> part.thought != true && !part.text.isNullOrBlank() }
            .joinToString("") { it.text!! }
            .ifBlank {
                throw Exception("Gemini returned no non-thought text payload (finishReason=${finishReason ?: "UNKNOWN"})")
            }

        var cleanedJson = nonThoughtText.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        if (!cleanedJson.startsWith("{")) {
            val firstBrace = cleanedJson.indexOf('{')
            val lastBrace = cleanedJson.lastIndexOf('}')
            if (firstBrace >= 0 && lastBrace > firstBrace) {
                cleanedJson = cleanedJson.substring(firstBrace, lastBrace + 1)
            }
        }

        val raw = RESILIENT_GSON.fromJson(cleanedJson, GeminiReelAnalysis::class.java)
            ?: throw Exception("Failed to deserialize Gemini JSON response")

        @Suppress("USELESS_ELVIS")
        return raw.copy(
            title = raw.title ?: "",
            category = raw.category ?: "Other",
            tags = raw.tags ?: emptyList(),
            summary = raw.summary ?: "",
            useWhen = raw.useWhen ?: "",
            visualMemory = raw.visualMemory ?: "",
            sourceLanguage = raw.sourceLanguage ?: "English",
            transcript = raw.transcript ?: "",
            keyTakeaways = raw.keyTakeaways ?: emptyList(),
            caveats = raw.caveats ?: emptyList(),
            keyMoments = raw.keyMoments ?: emptyList(),
            extractedResources = raw.extractedResources ?: emptyList(),
            unnamedProducts = raw.unnamedProducts ?: emptyList(),
            modelUsed = raw.modelUsed ?: ""
        )
    }

    override suspend fun identifyProductsWithSearch(
        apiKey: String,
        productFrames: List<Pair<UnnamedProductHint, File>>,
        modelMode: String
    ): List<IdentifiedProduct> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank() || productFrames.isEmpty()) return@withContext emptyList()
        val modelId = resolveModelChain(modelMode).firstOrNull() ?: MODEL_NAME
        val searchClient = client.newBuilder()
            .readTimeout(25, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .build()

        val results = mutableListOf<IdentifiedProduct>()
        for ((hint, imageFile) in productFrames.take(3)) {
            if (!imageFile.exists() || imageFile.length() <= 0L) continue
            val identified = runCatching {
                identifySingleProduct(searchClient, apiKey, modelId, hint, imageFile)
            }.getOrNull()
            if (identified != null && identified.name.isNotBlank()) {
                results.add(identified)
            }
        }
        results
    }

    private fun identifySingleProduct(
        httpClient: OkHttpClient,
        apiKey: String,
        modelId: String,
        hint: UnnamedProductHint,
        imageFile: File
    ): IdentifiedProduct? {
        val mime = when {
            imageFile.name.endsWith(".webp", ignoreCase = true) -> "image/webp"
            imageFile.name.endsWith(".png", ignoreCase = true) -> "image/png"
            else -> "image/jpeg"
        }
        val b64 = Base64.encodeToString(imageFile.readBytes(), Base64.NO_WRAP)
        val promptText = """
Look closely at the product in this frame (${hint.visualDescription}; category: ${hint.category.ifBlank { "product" }}).
Identify the exact brand and product model using visual details and web search.
Respond ONLY with raw JSON (no markdown fences) matching:
{
  "name": "Exact Brand & Model Name (or Best Visual Category Guess)",
  "confidence": "FOR_SURE or MAYBE",
  "reason": "1 short sentence explaining why (e.g. visible logo/distinctive design vs similar silhouette)",
  "search_url": "Official or verified product page URL if certain, else empty string"
}
Use "FOR_SURE" ONLY if branding, logo, or unmistakable design makes the match certain; otherwise use "MAYBE".
        """.trimIndent()

        val url = "$BASE_URL/v1beta/models/$modelId:generateContent?key=$apiKey"
        // First attempt with Google Search grounding tool; fall back without tools if unsupported (400)
        for (useSearchTool in listOf(true, false)) {
            val payloadMap = LinkedHashMap<String, Any>().apply {
                put(
                    "contents",
                    listOf(
                        mapOf(
                            "role" to "user",
                            "parts" to listOf(
                                mapOf("inline_data" to mapOf("mime_type" to mime, "data" to b64)),
                                mapOf("text" to promptText)
                            )
                        )
                    )
                )
                if (useSearchTool) {
                    put("tools", listOf(mapOf("google_search" to emptyMap<String, Any>())))
                }
                val genCfg = LinkedHashMap<String, Any>().apply {
                    put("maxOutputTokens", 1024)
                    if (!useSearchTool) {
                        put("responseMimeType", "application/json")
                    }
                    if (modelId in THINKING_LOW_MODELS) {
                        put("thinkingConfig", mapOf("thinkingLevel" to "low"))
                    }
                }
                put("generationConfig", genCfg)
            }

            val req = Request.Builder()
                .url(url)
                .post(gson.toJson(payloadMap).toRequestBody("application/json".toMediaType()))
                .build()

            val (code, body) = httpClient.newCall(req).execute().use { resp ->
                Pair(resp.code, resp.body?.string().orEmpty())
            }
            if (code == 400 && useSearchTool) {
                logW("Google Search grounding not accepted for $modelId; retrying pure visual match")
                continue
            }
            if (code !in 200..299) {
                return null
            }
            recordUsageIfPresent(body)
            return parseIdentifiedProductResponse(body, hint)
        }
        return null
    }

    internal fun parseIdentifiedProductResponse(responseBody: String, hint: UnnamedProductHint): IdentifiedProduct? {
        val root = runCatching { JsonParser.parseString(responseBody).asJsonObject }.getOrNull() ?: return null
        val firstCandidate = root.getAsJsonArray("candidates")?.firstOrNull()?.asJsonObject ?: return null
        val parts = firstCandidate.getAsJsonObject("content")?.getAsJsonArray("parts") ?: return null
        val text = parts.mapNotNull { elem ->
            val obj = elem.asJsonObject
            if (obj.get("thought")?.asBoolean == true) null else obj.get("text")?.asString
        }.joinToString("").trim()

        var jsonText = text
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val firstBrace = jsonText.indexOf('{')
        val lastBrace = jsonText.lastIndexOf('}')
        if (firstBrace >= 0 && lastBrace > firstBrace) {
            jsonText = jsonText.substring(firstBrace, lastBrace + 1)
        }

        val parsed = runCatching { gson.fromJson(jsonText, IdentifiedProduct::class.java) }.getOrNull()
            ?: return null
        if (parsed.name.isBlank()) return null

        val groundedUrl = runCatching {
            firstCandidate.getAsJsonObject("groundingMetadata")
                ?.getAsJsonArray("groundingChunks")
                ?.firstOrNull()
                ?.asJsonObject
                ?.getAsJsonObject("web")
                ?.get("uri")
                ?.asString
        }.getOrNull().orEmpty()

        val resolvedUrl = LinkExtractor.normalizeUrl(parsed.searchUrl)
            ?: LinkExtractor.normalizeUrl(groundedUrl)
            ?: "https://www.google.com/search?q=${java.net.URLEncoder.encode(parsed.name.trim(), "UTF-8")}"

        val normalizedConfidence = if (parsed.confidence.trim().uppercase().contains("SURE")) {
            "FOR_SURE"
        } else {
            "MAYBE"
        }
        val cleanReason = parsed.reason.trim().ifBlank { hint.visualDescription.trim() }

        return IdentifiedProduct(
            name = parsed.name.trim(),
            confidence = normalizedConfidence,
            reason = cleanReason,
            searchUrl = resolvedUrl
        )
    }

    internal fun buildYouTubeInteractionPayload(
        modelId: String,
        videoId: String,
        prompt: String,
        isAgentic: Boolean,
        includeResponseFormat: Boolean = true
    ): String {
        val videoUri = PlatformUrlParser.youtubeWatchUrl(videoId)
        val videoInput = if (isAgentic) {
            mapOf(
                "type" to "video",
                "uri" to videoUri,
                "processing" to "agentic"
            )
        } else {
            mapOf(
                "type" to "video",
                "uri" to videoUri,
                "resolution" to "low"
            )
        }

        val generationConfig = LinkedHashMap<String, Any>().apply {
            put("max_output_tokens", MAX_OUTPUT_TOKENS)
            if (modelId in THINKING_LOW_MODELS) {
                put("thinking_level", "low")
            }
        }

        val payload = LinkedHashMap<String, Any>().apply {
            put("model", modelId)
            put(
                "input",
                listOf(
                    videoInput,
                    mapOf("type" to "text", "text" to prompt)
                )
            )
            put("generation_config", generationConfig)
            if (includeResponseFormat && !isAgentic) {
                put(
                    "response_format",
                    mapOf(
                        "type" to "text",
                        "mime_type" to "application/json"
                    )
                )
            }
            if (isAgentic) {
                put("background", true)
                put("store", true)
            }
        }
        return gson.toJson(payload)
    }

    override suspend fun analyzeYouTubeVideo(
        apiKey: String,
        videoId: String,
        platform: SourcePlatform,
        durationSec: Int?,
        prompt: String,
        modelMode: String,
        storageKey: String,
        checkpointStore: InteractionCheckpointStore?,
        onProgress: (stage: String, progressPct: Float, detail: String) -> Unit
    ): GeminiReelAnalysis = withContext(Dispatchers.IO) {
        require(apiKey.isNotBlank()) { "Gemini API key is not configured. Please enter your key in Settings." }
        val isAgentic = shouldUseAgenticYouTubeMode(platform, durationSec)
        val modelChain = resolveYouTubeModelChain(modelMode)
        val ytClient = client.newBuilder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .callTimeout(105, TimeUnit.SECONDS)
            .build()
        val syncGenerateClient = client.newBuilder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .callTimeout(150, TimeUnit.SECONDS)
            .build()

        // Resume active background agentic interaction if checkpoint exists from prior attempt/handoff
        if (isAgentic) {
            val savedInteractionId = checkpointStore?.getInteractionId(storageKey)
            if (!savedInteractionId.isNullOrBlank()) {
                logI("Resuming checkpointed YouTube agentic interaction $savedInteractionId for $storageKey")
                onProgress("ANALYZING", 15f, "Resuming long-video analysis...")
                try {
                    val resumed = pollInteractionUntilDone(
                        httpClient = ytClient,
                        apiKey = apiKey,
                        interactionId = savedInteractionId,
                        storageKey = storageKey,
                        checkpointStore = checkpointStore,
                        onProgress = onProgress
                    )
                    return@withContext resumed.copy(modelUsed = modelChain.first())
                } catch (resumeErr: Exception) {
                    val isTransient = isTransientError(resumeErr) ||
                        resumeErr.message?.contains("timed out", ignoreCase = true) == true
                    if (isTransient) {
                        throw GeminiStageException(
                            "AI Analysis",
                            resumeErr.message ?: "Network drop while resuming YouTube analysis",
                            resumeErr
                        )
                    }
                    logW("Checkpoint $savedInteractionId no longer valid (${resumeErr.message}); starting fresh")
                    checkpointStore.clearInteractionId(storageKey)
                }
            }
        }

        var lastError: Exception? = null
        for ((index, modelId) in modelChain.withIndex()) {
            try {
                val modeDesc = if (isAgentic) "Analyzing long video (agentic)..." else "Analyzing YouTube video..."
                onProgress("ANALYZING", (index * 15f).coerceAtMost(45f), modeDesc)
                val analysis = executeYouTubeInteraction(
                    httpClient = ytClient,
                    apiKey = apiKey,
                    modelId = modelId,
                    videoId = videoId,
                    prompt = prompt,
                    isAgentic = isAgentic,
                    storageKey = storageKey,
                    checkpointStore = checkpointStore,
                    onProgress = onProgress
                )
                return@withContext analysis.copy(modelUsed = modelId)
            } catch (e: Exception) {
                val hasNext = index < modelChain.lastIndex
                val mappedMsg = mapYouTubeErrorMessage((e as? GeminiApiException)?.statusCode ?: 0, e.message.orEmpty())
                val isPrivateOrQuota = mappedMsg.startsWith("Only public YouTube") ||
                    mappedMsg.startsWith("Daily YouTube or AI quota")
                val isPollTimeout = e is GeminiApiException &&
                    e.statusCode == 504 &&
                    (e.message?.contains("timed out", ignoreCase = true) == true)

                if (isPrivateOrQuota || isPollTimeout) {
                    throw GeminiStageException("AI Analysis", mappedMsg, e)
                }

                // Fallback to :generateContent with file_uri for YouTube videos if /v1beta/interactions fails
                logW("YouTube Interactions API failed for $modelId (${e.message}); trying :generateContent fallback")
                try {
                    val fallbackAnalysis = generateYouTubeViaGenerateContent(
                        httpClient = syncGenerateClient,
                        apiKey = apiKey,
                        modelId = modelId,
                        videoId = videoId,
                        prompt = prompt,
                        lowMediaResolution = true
                    )
                    return@withContext fallbackAnalysis.copy(modelUsed = modelId)
                } catch (fbErr: Exception) {
                    lastError = fbErr
                    val fbMapped = mapYouTubeErrorMessage(
                        (fbErr as? GeminiApiException)?.statusCode ?: 0,
                        fbErr.message.orEmpty()
                    )
                    val fbPrivateOrQuota = fbMapped.startsWith("Only public YouTube") ||
                        fbMapped.startsWith("Daily YouTube or AI quota")
                    if (hasNext && !fbPrivateOrQuota && shouldFallbackToNextModel(fbErr)) {
                        logW("YouTube fallback model $modelId failed (${fbErr.message}); falling back to ${modelChain[index + 1]}")
                        continue
                    }
                    throw GeminiStageException("AI Analysis", fbMapped, fbErr)
                }
            }
        }
        val finalMsg = mapYouTubeErrorMessage(
            (lastError as? GeminiApiException)?.statusCode ?: 0,
            lastError?.message.orEmpty()
        )
        throw GeminiStageException("AI Analysis", finalMsg, lastError)
    }

    private suspend fun executeYouTubeInteraction(
        httpClient: OkHttpClient,
        apiKey: String,
        modelId: String,
        videoId: String,
        prompt: String,
        isAgentic: Boolean,
        storageKey: String,
        checkpointStore: InteractionCheckpointStore?,
        onProgress: (stage: String, progressPct: Float, detail: String) -> Unit
    ): GeminiReelAnalysis {
        val url = "$BASE_URL/v1beta/interactions"
        var payloadJson = buildYouTubeInteractionPayload(
            modelId = modelId,
            videoId = videoId,
            prompt = prompt,
            isAgentic = isAgentic,
            includeResponseFormat = true
        )

        var respCode = 0
        var respBody = ""
        for (attempt in 0..1) {
            val req = Request.Builder()
                .url(url)
                .header("x-goog-api-key", apiKey)
                .header("Content-Type", "application/json")
                .header("Api-Revision", API_REVISION)
                .post(payloadJson.toRequestBody("application/json".toMediaType()))
                .build()

            val pair = httpClient.newCall(req).execute().use { resp ->
                resp.code to resp.body?.string().orEmpty()
            }
            respCode = pair.first
            respBody = pair.second
            if (respCode == 400 && attempt == 0 && !isAgentic &&
                respBody.contains("response_format", ignoreCase = true)
            ) {
                payloadJson = buildYouTubeInteractionPayload(
                    modelId = modelId,
                    videoId = videoId,
                    prompt = prompt,
                    isAgentic = false,
                    includeResponseFormat = false
                )
                continue
            }
            break
        }

        if (respCode !in 200..299) {
            if (respCode == 429) {
                quotaTracker?.recordRateLimit429()
            }
            val err = extractConciseApiError(respBody, respCode)
            throw GeminiApiException(respCode, mapYouTubeErrorMessage(respCode, err))
        }

        val initial = gson.fromJson(respBody, InteractionResponse::class.java)
            ?: throw Exception("Empty response from Gemini Interactions API")

        val status = initial.status?.trim()?.lowercase().orEmpty()
        if (status == "completed" || (!isAgentic && status.isEmpty() && !initial.steps.isNullOrEmpty())) {
            recordInteractionUsageIfPresent(initial)
            checkpointStore?.clearInteractionId(storageKey)
            return parseInteractionAnalysisResponse(respBody)
        }

        if (status in setOf("failed", "cancelled", "incomplete")) {
            checkpointStore?.clearInteractionId(storageKey)
            logE("YouTube initial interaction failed ($modelId): $respBody")
            val errText = buildInteractionFailureMessage(initial.error, status, respBody)
            throw GeminiApiException(500, mapYouTubeErrorMessage(0, errText))
        }

        val interactionId = initial.id?.takeIf { it.isNotBlank() }
            ?: throw Exception("Missing interaction id for background polling")

        // Checkpoint interaction ID so network drops / retries resume cleanly
        checkpointStore?.saveInteractionId(storageKey, interactionId)
        return pollInteractionUntilDone(
            httpClient = httpClient,
            apiKey = apiKey,
            interactionId = interactionId,
            storageKey = storageKey,
            checkpointStore = checkpointStore,
            onProgress = onProgress
        )
    }

    private suspend fun pollInteractionUntilDone(
        httpClient: OkHttpClient,
        apiKey: String,
        interactionId: String,
        storageKey: String,
        checkpointStore: InteractionCheckpointStore?,
        onProgress: (stage: String, progressPct: Float, detail: String) -> Unit
    ): GeminiReelAnalysis {
        val getUrl = "$BASE_URL/v1beta/interactions/$interactionId"
        val startMs = System.currentTimeMillis()
        var consecutiveTransientErrors = 0
        var pollCount = 0

        while (true) {
            val elapsedMs = System.currentTimeMillis() - startMs
            if (elapsedMs > maxPollDurationMs) {
                throw GeminiApiException(504, "YouTube analysis timed out — tap Retry to resume")
            }

            delayFn(pollIntervalMs)
            pollCount++

            val req = Request.Builder()
                .url(getUrl)
                .header("x-goog-api-key", apiKey)
                .header("Api-Revision", API_REVISION)
                .get()
                .build()

            val (code, body) = try {
                httpClient.newCall(req).execute().use { resp ->
                    resp.code to resp.body?.string().orEmpty()
                }
            } catch (ioe: Exception) {
                consecutiveTransientErrors++
                if (consecutiveTransientErrors > 6) {
                    throw ioe
                }
                logW("Transient network drop during interaction poll #$pollCount ($consecutiveTransientErrors/6): ${ioe.message}")
                continue
            }

            if (code == 429) {
                quotaTracker?.recordRateLimit429()
                checkpointStore?.clearInteractionId(storageKey)
                throw GeminiApiException(429, mapYouTubeErrorMessage(429, body))
            }

            if (code in listOf(500, 502, 503, 504)) {
                consecutiveTransientErrors++
                if (consecutiveTransientErrors > 6) {
                    val err = extractConciseApiError(body, code)
                    throw GeminiApiException(code, mapYouTubeErrorMessage(code, err))
                }
                continue
            }

            if (code !in 200..299) {
                checkpointStore?.clearInteractionId(storageKey)
                val err = extractConciseApiError(body, code)
                throw GeminiApiException(code, mapYouTubeErrorMessage(code, err))
            }

            consecutiveTransientErrors = 0
            val polled = gson.fromJson(body, InteractionResponse::class.java)
                ?: throw Exception("Invalid polled interaction JSON")

            when (val status = polled.status?.trim()?.lowercase().orEmpty()) {
                "completed" -> {
                    recordInteractionUsageIfPresent(polled)
                    checkpointStore?.clearInteractionId(storageKey)
                    return parseInteractionAnalysisResponse(body)
                }
                "failed", "cancelled", "incomplete" -> {
                    checkpointStore?.clearInteractionId(storageKey)
                    logE("YouTube polled interaction failed ($interactionId): $body")
                    val errMsg = buildInteractionFailureMessage(polled.error, status, body)
                    throw GeminiApiException(400, mapYouTubeErrorMessage(400, errMsg))
                }
                else -> {
                    val pct = (20f + pollCount * 4f).coerceAtMost(85f)
                    onProgress("ANALYZING", pct, "Analyzing video timeline...")
                }
            }
        }
    }

    internal fun buildYouTubeGenerateContentPayload(
        modelId: String,
        videoId: String,
        prompt: String,
        lowMediaResolution: Boolean = true
    ): String {
        val videoUri = PlatformUrlParser.youtubeWatchUrl(videoId)
        val generationConfig = LinkedHashMap<String, Any>().apply {
            put("responseMimeType", "application/json")
            put("maxOutputTokens", MAX_OUTPUT_TOKENS)
            if (lowMediaResolution) {
                put("mediaResolution", "MEDIA_RESOLUTION_LOW")
            }
            if (modelId in THINKING_LOW_MODELS) {
                put("thinkingConfig", mapOf("thinkingLevel" to "low"))
            }
        }
        val payload = mapOf(
            "contents" to listOf(
                mapOf(
                    "role" to "user",
                    "parts" to listOf(
                        mapOf(
                            "file_data" to mapOf(
                                "file_uri" to videoUri
                            )
                        ),
                        mapOf(
                            "text" to prompt
                        )
                    )
                )
            ),
            "generationConfig" to generationConfig
        )
        return gson.toJson(payload)
    }

    private fun generateYouTubeViaGenerateContent(
        httpClient: OkHttpClient,
        apiKey: String,
        modelId: String,
        videoId: String,
        prompt: String,
        lowMediaResolution: Boolean = true
    ): GeminiReelAnalysis {
        val url = "$BASE_URL/v1beta/models/$modelId:generateContent?key=$apiKey"
        val payload = buildYouTubeGenerateContentPayload(
            modelId = modelId,
            videoId = videoId,
            prompt = prompt,
            lowMediaResolution = lowMediaResolution
        )
        val request = Request.Builder()
            .url(url)
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()

        val (statusCode, responseBody) = httpClient.newCall(request).execute().use { resp ->
            Pair(resp.code, resp.body?.string().orEmpty())
        }
        if (statusCode !in 200..299) {
            if (statusCode == 429) {
                quotaTracker?.recordRateLimit429()
            }
            val err = extractConciseApiError(responseBody, statusCode)
            throw GeminiApiException(statusCode, "HTTP $statusCode ($modelId): $err")
        }
        recordUsageIfPresent(responseBody)
        return parseGeminiResponse(responseBody)
    }

    private fun buildInteractionFailureMessage(
        error: InteractionError?,
        status: String,
        rawBody: String
    ): String {
        val msg = error?.message?.trim().orEmpty()
        val code = error?.code?.trim().orEmpty()
        if (msg.isNotBlank() && code.isNotBlank()) return "$code: $msg"
        if (msg.isNotBlank()) return msg
        val fallbackDetail = runCatching {
            val root = JsonParser.parseString(rawBody).asJsonObject
            root.get("status_detail")?.takeIf { it.isJsonPrimitive }?.asString
                ?: root.getAsJsonObject("error")?.get("status")?.asString
        }.getOrNull().orEmpty()
        return fallbackDetail.ifBlank { "YouTube interaction failed (status=$status)" }
    }

    private fun recordInteractionUsageIfPresent(interaction: InteractionResponse) {
        val tracker = quotaTracker ?: return
        val total = interaction.usage?.totalTokens ?: return
        tracker.recordSuccess(total)
    }

    fun parseInteractionAnalysisResponse(responseJson: String): GeminiReelAnalysis {
        val interaction = gson.fromJson(responseJson, InteractionResponse::class.java)
            ?: throw Exception("Empty response from Gemini Interactions API")

        val outputText = extractModelOutputTextFromInteraction(interaction)
            .ifBlank { throw Exception("Gemini Interactions API returned no model output") }

        return parseReelAnalysisFromRawText(outputText)
    }

    internal fun extractModelOutputTextFromInteraction(interaction: InteractionResponse): String {
        val steps = interaction.steps.orEmpty()
        return steps
            .filter { step -> step.type.equals("model_output", ignoreCase = true) }
            .flatMap { step -> step.content.orEmpty() }
            .filter { block ->
                block.thought != true &&
                    !block.type.equals("thought", ignoreCase = true) &&
                    !block.text.isNullOrBlank()
            }
            .joinToString("") { it.text!! }
            .trim()
    }

    internal fun parseReelAnalysisFromRawText(rawText: String): GeminiReelAnalysis {
        var cleanedJson = rawText.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        if (!cleanedJson.startsWith("{")) {
            val firstBrace = cleanedJson.indexOf('{')
            val lastBrace = cleanedJson.lastIndexOf('}')
            if (firstBrace >= 0 && lastBrace > firstBrace) {
                cleanedJson = cleanedJson.substring(firstBrace, lastBrace + 1)
            }
        }

        val raw = RESILIENT_GSON.fromJson(cleanedJson, GeminiReelAnalysis::class.java)
            ?: throw Exception("Failed to deserialize Gemini JSON response")

        @Suppress("USELESS_ELVIS")
        return raw.copy(
            title = raw.title ?: "",
            category = raw.category ?: "Other",
            tags = raw.tags ?: emptyList(),
            summary = raw.summary ?: "",
            useWhen = raw.useWhen ?: "",
            visualMemory = raw.visualMemory ?: "",
            sourceLanguage = raw.sourceLanguage ?: "English",
            transcript = raw.transcript ?: "",
            originalTranscript = raw.originalTranscript,
            keyTakeaways = raw.keyTakeaways ?: emptyList(),
            caveats = raw.caveats ?: emptyList(),
            keyMoments = raw.keyMoments ?: emptyList(),
            extractedResources = raw.extractedResources ?: emptyList(),
            unnamedProducts = raw.unnamedProducts,
            modelUsed = raw.modelUsed ?: ""
        )
    }

    private fun extractConciseApiError(body: String, statusCode: Int): String {
        if (body.isBlank()) return "Request failed (HTTP $statusCode)"
        return try {
            val root = JsonParser.parseString(body).asJsonObject
            root.getAsJsonObject("error")?.get("message")?.asString ?: body.take(140)
        } catch (_: Exception) {
            body.replace(Regex("\\s+"), " ").trim().take(140)
        }
    }

    private fun deleteRemoteFile(apiKey: String, fileName: String) {
        val url = "$BASE_URL/v1beta/$fileName?key=$apiKey"
        val request = Request.Builder().url(url).delete().build()
        client.newCall(request).execute().close()
    }
}
