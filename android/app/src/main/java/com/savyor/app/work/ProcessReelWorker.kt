package com.savyor.app.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.google.gson.Gson
import com.savyor.app.R
import com.savyor.app.data.local.EncryptedSettingsManager
import com.savyor.app.data.local.QuotaTracker
import com.savyor.app.data.local.SavyorDatabase
import com.savyor.app.data.local.SnapshotCacheManager
import com.savyor.app.data.remote.*
import com.savyor.app.domain.model.ExtractedResource
import com.savyor.app.domain.model.IdentifiedProduct
import com.savyor.app.domain.model.StructuredContent
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import kotlin.math.abs

object PipelineDependencies {
    var downloaderOverride: IReelDownloader? = null
    var geminiClientOverride: IGeminiClient? = null
    var frameExtractorOverride: IFrameExtractor? = null
    var youtubeMetadataOverride: IYouTubeMetadataClient? = null

    fun reset() {
        downloaderOverride = null
        geminiClientOverride = null
        frameExtractorOverride = null
        youtubeMetadataOverride = null
    }
}

class ProcessReelWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        const val KEY_SHORTCODE = "shortcode"
        private const val TAG = "ProcessReelWorker"
        private const val NOTIFICATION_CHANNEL_ID = "savyor_processing"
        private const val NOTIFICATION_BASE_ID = 4100
    }

    private val gson = Gson()
    private val notificationManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    override suspend fun doWork(): Result {
        val shortcode = inputData.getString(KEY_SHORTCODE) ?: run {
            Log.e(TAG, "ProcessReelWorker missing shortcode argument")
            return Result.failure()
        }

        Log.i(TAG, "Starting processing job for shortcode: $shortcode")
        val db = SavyorDatabase.getInstance(applicationContext)
        val reelDao = db.reelDao()
        val correctionDao = db.categoryCorrectionDao()
        val settings = EncryptedSettingsManager(applicationContext)
        val latencyAverages = StageLatencyTracker.getAverages(applicationContext)

        val reel = reelDao.getReelByShortcode(shortcode) ?: run {
            Log.e(TAG, "Reel $shortcode not found in database")
            return Result.failure()
        }

        if (reel.title.startsWith("Processing reel @", ignoreCase = true)) {
            reelDao.clearLegacyPlaceholderTitle(shortcode)
        }

        val platform = SourcePlatform.fromDb(reel.sourcePlatform)
        ensureNotificationChannel()
        val notificationId = NOTIFICATION_BASE_ID + (shortcode.hashCode() and 0x0FFF)
        val startDetail = when {
            platform.isYouTube() -> "Fetching YouTube metadata..."
            platform == SourcePlatform.TIKTOK -> "Starting TikTok analysis..."
            else -> "Starting reel analysis..."
        }
        runCatching { setForeground(createForegroundInfo(notificationId, 5, startDetail, platform)) }

        val downloader = PipelineDependencies.downloaderOverride ?: YtDlpEngine(applicationContext)
        val geminiClient = PipelineDependencies.geminiClientOverride
            ?: GeminiFilesClient(quotaTracker = QuotaTracker(applicationContext))
        val frameExtractor = PipelineDependencies.frameExtractorOverride ?: FrameExtractor(applicationContext)
        val youtubeClient = PipelineDependencies.youtubeMetadataOverride ?: YouTubeMetadataClient()
        val checkpointStore = PrefsInteractionCheckpointStore(applicationContext)

        var downloadedVideoFile: File? = null
        var downloadedImages: List<File> = emptyList()
        val totalStartMs = SystemClock.elapsedRealtime()
        var currentStage = "Download"
        var ytDurationMs = 0L
        var aiDurationMs = 0L
        var frameDurationMs = 0L

        val progressMutex = Mutex()
        var lastEmitAtMs = 0L
        var lastEmitProgress = -1
        var lastEmitState = ""

        suspend fun emitProgress(
            state: String,
            progress: Int,
            detail: String,
            force: Boolean = false
        ) {
            val clamped = progress.coerceIn(0, 100)
            progressMutex.withLock {
                val now = SystemClock.elapsedRealtime()
                val stateChanged = state != lastEmitState
                val progressDelta = abs(clamped - lastEmitProgress)
                if (!force && !stateChanged && progressDelta < 2 && (now - lastEmitAtMs) < 350L) {
                    return
                }
                lastEmitAtMs = now
                lastEmitProgress = clamped
                lastEmitState = state
                reelDao.updateProcessingProgress(shortcode, state, clamped, detail)
                runCatching {
                    notificationManager?.notify(
                        notificationId,
                        buildNotification(clamped, detail, platform)
                    )
                }
            }
        }

        return try {
            val recentCorrections = correctionDao.getRecentCorrections(5)
            val availableCategories = db.categoryDao().getAllCategoriesList().map { it.name }
            val apiKey = settings.geminiApiKey

            if (platform.isYouTube()) {
                // ZERO VIDEO DOWNLOAD BRANCH (YouTube Shorts & Long YouTube Videos)
                val videoId = PlatformUrlParser.extractYouTubeIdFromUrl(reel.cleanUrl)
                    ?: reel.shortcode.removePrefix("yt_")

                currentStage = "Metadata"
                reelDao.updateProcessingAndStatus(shortcode, "DOWNLOADING", "PROCESSING", null, 10, "Fetching YouTube info...")
                emitProgress("DOWNLOADING", 10, "Fetching YouTube info...", force = true)

                val metaStartMs = SystemClock.elapsedRealtime()
                val metadata = youtubeClient.fetchMetadata(videoId)
                val coverResult = youtubeClient.downloadCoverAsWebp(
                    videoId = videoId,
                    storageKey = shortcode,
                    filesDir = applicationContext.filesDir,
                    fallbackThumbUrl = metadata.thumbnailUrl
                )
                ytDurationMs = SystemClock.elapsedRealtime() - metaStartMs

                val creator = metadata.authorName.ifBlank { reel.creator }
                val creatorUsername = creator.replace(Regex("\\s+"), "").lowercase()
                val durationSec = metadata.durationSeconds

                emitProgress("ANALYZING", 38, "Connecting to Gemini...", force = true)
                currentStage = "AI Analysis"
                val prompt = GeminiPromptBuilder.buildSystemPrompt(
                    originalCaption = metadata.title,
                    creatorHandle = creator,
                    availableCategories = availableCategories,
                    recentCorrections = recentCorrections,
                    videoDurationSec = durationSec,
                    platform = platform
                )

                val aiStartMs = SystemClock.elapsedRealtime()
                val analysis = coroutineScope {
                    geminiClient.analyzeYouTubeVideo(
                        apiKey = apiKey,
                        videoId = videoId,
                        platform = platform,
                        durationSec = durationSec,
                        prompt = prompt,
                        modelMode = settings.geminiModelMode,
                        storageKey = shortcode,
                        checkpointStore = checkpointStore
                    ) { _, stagePct, detail ->
                        val mapped = (40 + (stagePct * 0.50f).toInt()).coerceIn(40, 92)
                        launch {
                            emitProgress("ANALYZING", mapped, detail)
                        }
                    }
                }
                aiDurationMs = SystemClock.elapsedRealtime() - aiStartMs

                val validatedCategory = if (availableCategories.any { it.equals(analysis.category, ignoreCase = true) }) {
                    availableCategories.first { it.equals(analysis.category, ignoreCase = true) }
                } else {
                    "Other"
                }

                val mergedLinks = LinkExtractor.extractAndMerge(
                    aiLinks = analysis.extractedResources,
                    caption = metadata.title,
                    summary = analysis.summary,
                    takeaways = analysis.keyTakeaways,
                    transcript = analysis.transcript
                )

                val boundedMoments = GeminiFilesClient.filterValidKeyMoments(analysis.keyMoments, durationSec)
                    .map { KeyMomentWithImage(timestampSec = it.timestampSec, label = it.label, webpPath = "") }

                SnapshotCacheManager.enforceSnapshotLruCap(applicationContext.filesDir)
                val totalDurationMs = SystemClock.elapsedRealtime() - totalStartMs
                val resolvedModel = analysis.modelUsed.ifBlank { GeminiFilesClient.YOUTUBE_PRIMARY_MODEL }
                val updatedReel = reel.copy(
                    creator = creator,
                    creatorUsername = creatorUsername,
                    sourceLanguage = analysis.sourceLanguage,
                    title = analysis.title.ifBlank { metadata.title },
                    summary = analysis.summary,
                    category = validatedCategory,
                    tags = gson.toJson(analysis.tags),
                    transcript = analysis.transcript,
                    originalTranscript = analysis.originalTranscript,
                    keyTakeaways = gson.toJson(analysis.keyTakeaways),
                    keyMoments = gson.toJson(boundedMoments),
                    structuredContent = gson.toJson(analysis.structuredContent ?: StructuredContent()),
                    extractedResources = gson.toJson(mergedLinks),
                    caveats = gson.toJson(analysis.caveats),
                    useWhen = analysis.useWhen,
                    visualMemory = analysis.visualMemory,
                    thumbnailPath = coverResult.thumbnailPath,
                    status = "UNREAD",
                    processingState = "COMPLETED",
                    processingProgress = 100,
                    processingDetail = null,
                    errorMessage = null,
                    updatedAt = System.currentTimeMillis(),
                    ytDlpDurationMs = ytDurationMs,
                    frameExtractDurationMs = 0L,
                    aiAnalysisDurationMs = aiDurationMs,
                    totalProcessingDurationMs = totalDurationMs,
                    videoDurationSec = durationSec,
                    durationSeconds = durationSec,
                    downloadedVideoBytes = 0L,
                    coverSizeBytes = coverResult.coverSizeBytes,
                    framesExtractedCount = 0,
                    linksExtractedCount = mergedLinks.size,
                    aiModelUsed = resolvedModel,
                    processingError = null
                )
                reelDao.update(updatedReel)

                runCatching {
                    ReelNotificationHelper.postReelSavedNotification(
                        context = applicationContext,
                        shortcode = shortcode,
                        title = updatedReel.title,
                        category = validatedCategory
                    )
                }

                Log.i(TAG, "Successfully processed YouTube note $shortcode in ${totalDurationMs}ms (0 MB video downloaded)")
                return Result.success()
            }

            // 1. Mark as DOWNLOADING (6%..45%) — Instagram & TikTok
            currentStage = "Download"
            val connectMsg = if (platform == SourcePlatform.TIKTOK) "Connecting to TikTok..." else "Connecting to Instagram..."
            reelDao.updateProcessingAndStatus(shortcode, "DOWNLOADING", "PROCESSING", null, 6, connectMsg)
            emitProgress("DOWNLOADING", 6, connectMsg, force = true)

            // 2. Download reel, TikTok video, or /p/ post
            Log.i(TAG, "Downloading media (${platform.dbValue}): ${reel.cleanUrl}")
            val ytStartMs = SystemClock.elapsedRealtime()
            val downloadResult = coroutineScope {
                downloader.downloadReel(reel.cleanUrl, shortcode) { pct, detail ->
                    val mapped = 6 + (pct * 0.39f).toInt()
                    launch {
                        emitProgress("DOWNLOADING", mapped, detail)
                    }
                }
            }
            ytDurationMs = SystemClock.elapsedRealtime() - ytStartMs
            downloadedVideoFile = downloadResult.videoFile
            downloadedImages = downloadResult.imageFiles
            val downloadedBytes = downloadResult.fileSizeBytes
            val creator = downloadResult.creator.ifBlank { reel.creator }
            val creatorUsername = downloadResult.creatorUsername.ifBlank { reel.creatorUsername }

            // 3. Mark as UPLOADING (48%..66%)
            currentStage = "Upload"
            emitProgress("UPLOADING", 48, "Preparing media...", force = true)

            val videoDurationSec = if (downloadResult.isPhotoPost) {
                null
            } else {
                (frameExtractor as? FrameExtractor)
                    ?.readVideoDurationSec(downloadedVideoFile)
                    ?.takeIf { it > 0 }
            }

            // 4. Build prompt
            val slideCount = downloadedImages.size.takeIf { downloadResult.isPhotoPost && it > 1 }
            val prompt = GeminiPromptBuilder.buildSystemPrompt(
                originalCaption = downloadResult.caption,
                creatorHandle = creatorUsername.ifBlank { creator },
                availableCategories = availableCategories,
                recentCorrections = recentCorrections,
                videoDurationSec = videoDurationSec,
                slideCount = slideCount,
                platform = platform,
                filteredComments = downloadResult.comments
            )

            // 5. Call Gemini with telemetry-paced ticker (68%..89%)
            Log.i(TAG, "Sending media to Gemini (mode=${settings.geminiModelMode}, platform=${platform.dbValue}, photo=${downloadResult.isPhotoPost})...")
            val aiStartMs = SystemClock.elapsedRealtime()
            val expectedAiMs = latencyAverages.avgAiMs.coerceAtLeast(4_000L)
            val effectiveModelMode = if (platform == SourcePlatform.TIKTOK && settings.geminiModelMode.equals("AUTO", ignoreCase = true)) {
                GeminiFilesClient.YOUTUBE_PRIMARY_MODEL // gemini-3.5-flash-lite primary for TikTok
            } else {
                settings.geminiModelMode
            }
            val useLowRes = platform == SourcePlatform.TIKTOK
            val analysis = coroutineScope {
                var analyzingStarted = false
                var currentAnalyzeDetail = "Analyzing with AI..."
                var currentAnalyzeProgress = 68

                val tickerJob = launch {
                    while (isActive) {
                        delay(700L)
                        if (analyzingStarted && currentAnalyzeProgress < 88) {
                            val elapsedAi = (SystemClock.elapsedRealtime() - aiStartMs).coerceAtLeast(0L)
                            val paced = 68 + ((elapsedAi.toFloat() / expectedAiMs.toFloat()) * 20f).toInt()
                            val next = paced.coerceIn(currentAnalyzeProgress + 1, 88)
                            if (next > currentAnalyzeProgress) {
                                currentAnalyzeProgress = next
                                emitProgress("ANALYZING", currentAnalyzeProgress, currentAnalyzeDetail)
                            }
                        }
                    }
                }

                try {
                    val onStageProgress: (String, Float, String) -> Unit = { stage, stagePct, detail ->
                        if (stage == "UPLOADING") {
                            currentStage = "Upload"
                            val mapped = 48 + (stagePct * 0.18f).toInt()
                            launch {
                                emitProgress("UPLOADING", mapped, detail)
                            }
                        } else {
                            currentStage = "AI Analysis"
                            analyzingStarted = true
                            currentAnalyzeDetail = detail
                            val base = (68 + (stagePct * 0.15f).toInt()).coerceIn(68, 86)
                            if (base > currentAnalyzeProgress) {
                                currentAnalyzeProgress = base
                            }
                            launch {
                                emitProgress("ANALYZING", currentAnalyzeProgress, detail, force = true)
                            }
                        }
                    }
                    if (downloadResult.isPhotoPost && downloadedImages.isNotEmpty()) {
                        geminiClient.analyzePhotoPost(
                            apiKey = apiKey,
                            imageFiles = downloadedImages,
                            prompt = prompt,
                            modelMode = effectiveModelMode,
                            onProgress = onStageProgress
                        )
                    } else {
                        geminiClient.analyzeReel(
                            apiKey = apiKey,
                            videoFile = downloadedVideoFile,
                            prompt = prompt,
                            modelMode = effectiveModelMode,
                            lowMediaResolution = useLowRes,
                            onProgress = onStageProgress
                        )
                    }
                } finally {
                    tickerJob.cancel()
                }
            }
            aiDurationMs = SystemClock.elapsedRealtime() - aiStartMs

            val validatedCategory = if (availableCategories.any { it.equals(analysis.category, ignoreCase = true) }) {
                availableCategories.first { it.equals(analysis.category, ignoreCase = true) }
            } else {
                "Other"
            }

            // 6b. Reverse-image / Google Search lookup for any unnamed products shown on screen
            val identifiedProducts = identifyUnnamedProducts(
                apiKey = apiKey,
                analysis = analysis,
                isPhotoPost = downloadResult.isPhotoPost,
                downloadedVideoFile = downloadedVideoFile,
                downloadedImages = downloadedImages,
                frameExtractor = frameExtractor,
                geminiClient = geminiClient,
                modelMode = settings.geminiModelMode,
                shortcode = shortcode,
                onProgress = { emitProgress("ANALYZING", 89, "Identifying unnamed products...", force = true) }
            )

            val enrichedStructuredContent = if (identifiedProducts.isNotEmpty()) {
                (analysis.structuredContent ?: StructuredContent(noteType = "product_review"))
                    .copy(identifiedProducts = identifiedProducts)
            } else {
                analysis.structuredContent
            }

            val productLinks = identifiedProducts.map { prod ->
                val certaintyLabel = if (prod.confidence == "FOR_SURE") "For sure" else "Maybe"
                val desc = if (prod.reason.isNotBlank()) "$certaintyLabel · ${prod.reason}" else certaintyLabel
                ExtractedResource(
                    name = prod.name,
                    url = prod.searchUrl,
                    description = desc,
                    kind = "SEARCH"
                )
            }

            val mergedLinks = LinkExtractor.extractAndMerge(
                aiLinks = analysis.extractedResources + productLinks,
                caption = downloadResult.caption,
                summary = analysis.summary,
                takeaways = analysis.keyTakeaways,
                transcript = analysis.transcript
            )

            // 7. Extract thumbnail and key moment frames (90%..98%)
            currentStage = "Frames"
            emitProgress("FRAMES", 90, "Capturing visual moments...", force = true)
            val frameStartMs = SystemClock.elapsedRealtime()
            val framesResult = if (downloadResult.isPhotoPost && downloadedImages.isNotEmpty()) {
                extractPhotoCarouselSnapshots(shortcode, downloadedImages)
            } else {
                val boundedMoments = GeminiFilesClient.filterValidKeyMoments(analysis.keyMoments, videoDurationSec)
                coroutineScope {
                    frameExtractor.extractFrames(
                        videoFile = downloadedVideoFile,
                        shortcode = shortcode,
                        keyMoments = boundedMoments
                    ) { done, total ->
                        val mapped = 90 + ((done.toFloat() / total.coerceAtLeast(1).toFloat()) * 8f).toInt()
                        val detail = if (total > 1) "Capturing visual moments ($done/$total)..." else "Capturing cover snapshot..."
                        launch {
                            emitProgress("FRAMES", mapped, detail)
                        }
                    }
                }
            }
            frameDurationMs = SystemClock.elapsedRealtime() - frameStartMs
            SnapshotCacheManager.enforceSnapshotLruCap(applicationContext.filesDir)

            val totalDurationMs = SystemClock.elapsedRealtime() - totalStartMs
            StageLatencyTracker.recordCompletion(applicationContext, ytDurationMs, aiDurationMs, frameDurationMs)

            // 8. Update database with complete note & transition PROCESSING -> UNREAD
            val resolvedModel = analysis.modelUsed.ifBlank { GeminiFilesClient.MODEL_NAME }
            val updatedReel = reel.copy(
                creator = creator,
                creatorUsername = creatorUsername,
                sourceLanguage = analysis.sourceLanguage,
                title = analysis.title,
                summary = analysis.summary,
                category = validatedCategory,
                tags = gson.toJson(analysis.tags),
                transcript = analysis.transcript,
                originalTranscript = analysis.originalTranscript,
                keyTakeaways = gson.toJson(analysis.keyTakeaways),
                keyMoments = gson.toJson(framesResult.keyMomentsWithImages),
                structuredContent = gson.toJson(enrichedStructuredContent),
                extractedResources = gson.toJson(mergedLinks),
                caveats = gson.toJson(analysis.caveats),
                useWhen = analysis.useWhen,
                visualMemory = analysis.visualMemory,
                thumbnailPath = framesResult.thumbnailPath,
                status = "UNREAD",
                processingState = "COMPLETED",
                processingProgress = 100,
                processingDetail = null,
                errorMessage = null,
                updatedAt = System.currentTimeMillis(),
                ytDlpDurationMs = ytDurationMs,
                frameExtractDurationMs = frameDurationMs,
                aiAnalysisDurationMs = aiDurationMs,
                totalProcessingDurationMs = totalDurationMs,
                videoDurationSec = videoDurationSec ?: framesResult.videoDurationSec.takeIf { it > 0 },
                durationSeconds = videoDurationSec ?: framesResult.videoDurationSec.takeIf { it > 0 },
                downloadedVideoBytes = downloadedBytes,
                coverSizeBytes = framesResult.coverSizeBytes,
                framesExtractedCount = framesResult.keyMomentsWithImages.size,
                linksExtractedCount = mergedLinks.size,
                aiModelUsed = resolvedModel,
                processingError = null
            )

            reelDao.update(updatedReel)

            // Post actionable saved notification (Favorite / Mark Reviewed / Remind Later)
            runCatching {
                ReelNotificationHelper.postReelSavedNotification(
                    context = applicationContext,
                    shortcode = shortcode,
                    title = updatedReel.title,
                    category = validatedCategory
                )
            }

            // Anonymous diagnostics (opt-in only, no-op when blank URL)
            AnonymousTelemetryReporter.reportIfEnabled(
                context = applicationContext,
                payload = AnonymousTelemetryReporter.buildPayload(
                    modelUsed = resolvedModel,
                    ytDlpDurationMs = ytDurationMs,
                    aiAnalysisDurationMs = aiDurationMs,
                    frameExtractDurationMs = frameDurationMs,
                    totalProcessingDurationMs = totalDurationMs
                )
            )

            Log.i(TAG, "Successfully processed note for $shortcode in ${totalDurationMs}ms: \"${analysis.title}\"")
            Result.success()
        } catch (e: Exception) {
            val failingStage = (e as? GeminiStageException)?.stage ?: currentStage
            val rawMsg = (e.cause?.message ?: e.message ?: e.toString())
                .replace(Regex("\\s+"), " ")
                .trim()
            val maxRetries = 3
            val initialMapped = ErrorMessageMapper.map(
                throwable = e,
                stage = failingStage,
                platform = platform,
                retriesExhausted = runAttemptCount >= maxRetries
            )

            if (initialMapped.isTransient && runAttemptCount < maxRetries) {
                val retryDetail = ErrorMessageMapper.formatRetryingStatus(
                    mapped = initialMapped,
                    attempt = runAttemptCount + 1,
                    maxAttempts = maxRetries
                )
                Log.w(TAG, "Transient failure for $shortcode [$failingStage] (attempt ${runAttemptCount + 1}/$maxRetries): $rawMsg", e)
                reelDao.updateProcessingAndStatus(
                    shortcode = shortcode,
                    state = "QUEUED",
                    status = "PROCESSING",
                    errorMessage = null,
                    progress = 0,
                    detail = retryDetail
                )
                return Result.retry()
            }

            val finalMapped = ErrorMessageMapper.map(
                throwable = e,
                stage = failingStage,
                platform = platform,
                retriesExhausted = true
            )
            Log.e(TAG, "Failed processing $shortcode [$failingStage]: $rawMsg -> ${finalMapped.userMessage}", e)
            reelDao.updateProcessingAndStatus(shortcode, "FAILED", "FAILED", finalMapped.userMessage, 0, null)

            val errCode = (e as? GeminiApiException)?.statusCode?.toString()
                ?: (e.cause as? GeminiApiException)?.statusCode?.toString()
                ?: e.javaClass.simpleName
            AnonymousTelemetryReporter.reportIfEnabled(
                context = applicationContext,
                payload = AnonymousTelemetryReporter.buildPayload(
                    stageFailed = failingStage,
                    errorCode = errCode,
                    ytDlpDurationMs = ytDurationMs.takeIf { it > 0 },
                    aiAnalysisDurationMs = aiDurationMs.takeIf { it > 0 },
                    frameExtractDurationMs = frameDurationMs.takeIf { it > 0 },
                    totalProcessingDurationMs = SystemClock.elapsedRealtime() - totalStartMs
                )
            )
            Result.failure()
        } finally {
            downloadedVideoFile?.let { file ->
                if (file.exists()) {
                    file.delete()
                }
            }
            downloadedImages.forEach { img ->
                if (img.exists()) {
                    img.delete()
                }
            }
        }
    }

    private fun extractPhotoCarouselSnapshots(
        shortcode: String,
        imageFiles: List<File>
    ): ExtractedFramesResult {
        val outputDir = File(applicationContext.filesDir, "snapshots/$shortcode").apply { mkdirs() }
        // Remove stale moment snapshots on re-analysis so old slides never linger
        outputDir.listFiles()?.forEach { existing ->
            if (existing.isFile && existing.name.startsWith("moment_")) {
                runCatching { existing.delete() }
            }
        }
        val uniqueImages = imageFiles.distinctBy { it.name }
        var thumbPath: String? = null
        var coverBytes = 0L
        val moments = mutableListOf<KeyMomentWithImage>()

        uniqueImages.forEachIndexed { idx, src ->
            val bmp = BitmapFactory.decodeFile(src.absolutePath) ?: return@forEachIndexed
            try {
                if (idx == 0) {
                    val thumbFile = File(outputDir, "thumb.webp")
                    coverBytes = ImageCompressor.saveOptimizedWebp(bmp, thumbFile, maxWidthPx = 540, quality = 78)
                    thumbPath = thumbFile.absolutePath
                } else {
                    val slideFile = File(outputDir, "moment_${idx}_slide.webp")
                    ImageCompressor.saveOptimizedWebp(bmp, slideFile, maxWidthPx = 720, quality = 80)
                    moments.add(
                        KeyMomentWithImage(
                            timestampSec = idx,
                            label = "Slide ${idx + 1}",
                            webpPath = slideFile.absolutePath
                        )
                    )
                }
            } finally {
                bmp.recycle()
            }
        }

        return ExtractedFramesResult(
            thumbnailPath = thumbPath,
            keyMomentsWithImages = moments,
            videoDurationSec = 0,
            coverSizeBytes = coverBytes
        )
    }

    private suspend fun identifyUnnamedProducts(
        apiKey: String,
        analysis: com.savyor.app.domain.model.GeminiReelAnalysis,
        isPhotoPost: Boolean,
        downloadedVideoFile: File,
        downloadedImages: List<File>,
        frameExtractor: IFrameExtractor,
        geminiClient: IGeminiClient,
        modelMode: String,
        shortcode: String,
        onProgress: suspend () -> Unit
    ): List<IdentifiedProduct> {
        val hints = analysis.unnamedProducts?.filter { it.visualDescription.isNotBlank() }.orEmpty()
        if (hints.isEmpty() || apiKey.isBlank()) return emptyList()

        onProgress()
        val tempFiles = mutableListOf<File>()
        return try {
            val pairs = hints.take(3).mapIndexedNotNull { idx, hint ->
                if (isPhotoPost && downloadedImages.isNotEmpty()) {
                    val slideIdx = ((hint.slideNumber ?: 1) - 1).coerceIn(0, downloadedImages.lastIndex)
                    hint to downloadedImages[slideIdx]
                } else {
                    val extractor = frameExtractor as? FrameExtractor ?: return@mapIndexedNotNull null
                    val outFile = File(applicationContext.cacheDir, "reels_temp/${shortcode}_prod_$idx.jpg")
                    val frameFile = extractor.extractSharpestFrameForSearch(
                        videoFile = downloadedVideoFile,
                        timestampSec = hint.timestampSec.coerceAtLeast(0),
                        outFile = outFile
                    )
                    if (frameFile != null) {
                        tempFiles.add(frameFile)
                        hint to frameFile
                    } else null
                }
            }
            if (pairs.isEmpty()) emptyList()
            else runCatching {
                geminiClient.identifyProductsWithSearch(apiKey, pairs, modelMode)
            }.getOrDefault(emptyList())
        } finally {
            tempFiles.forEach { f -> runCatching { if (f.exists()) f.delete() } }
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "Reel Analysis",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows real-time progress while downloading and analyzing saved reels"
                setShowBadge(false)
            }
            notificationManager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(
        progress: Int,
        detail: String,
        platform: SourcePlatform = SourcePlatform.INSTAGRAM
    ) =
        NotificationCompat.Builder(applicationContext, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(
                when {
                    platform.isYouTube() -> "Analyzing YouTube Video"
                    platform == SourcePlatform.TIKTOK -> "Analyzing TikTok Video"
                    else -> "Analyzing Instagram Reel"
                }
            )
            .setContentText(detail)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress.coerceIn(0, 100), progress <= 0)
            .build()

    private fun createForegroundInfo(
        notificationId: Int,
        progress: Int,
        detail: String,
        platform: SourcePlatform = SourcePlatform.INSTAGRAM
    ): ForegroundInfo {
        val notification = buildNotification(progress, detail, platform)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }
}
