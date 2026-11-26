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

    fun reset() {
        downloaderOverride = null
        geminiClientOverride = null
        frameExtractorOverride = null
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

        ensureNotificationChannel()
        val notificationId = NOTIFICATION_BASE_ID + (shortcode.hashCode() and 0x0FFF)
        runCatching { setForeground(createForegroundInfo(notificationId, 5, "Starting reel analysis...")) }

        val downloader = PipelineDependencies.downloaderOverride ?: YtDlpEngine(applicationContext)
        val geminiClient = PipelineDependencies.geminiClientOverride
            ?: GeminiFilesClient(quotaTracker = QuotaTracker(applicationContext))
        val frameExtractor = PipelineDependencies.frameExtractorOverride ?: FrameExtractor(applicationContext)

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
                        buildNotification(clamped, detail)
                    )
                }
            }
        }

        return try {
            // 1. Mark as DOWNLOADING (6%..45%)
            currentStage = "Download"
            reelDao.updateProcessingAndStatus(shortcode, "DOWNLOADING", "PROCESSING", null, 6, "Connecting to Instagram...")
            emitProgress("DOWNLOADING", 6, "Connecting to Instagram...", force = true)

            // 2. Download reel or /p/ post
            Log.i(TAG, "Downloading media: ${reel.cleanUrl}")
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

            // 4. Load recent 5 category corrections and dynamic categories
            val recentCorrections = correctionDao.getRecentCorrections(5)
            val availableCategories = db.categoryDao().getAllCategoriesList().map { it.name }

            // 5. Build prompt
            val prompt = GeminiPromptBuilder.buildSystemPrompt(
                originalCaption = downloadResult.caption,
                creatorHandle = creatorUsername.ifBlank { creator },
                availableCategories = availableCategories,
                recentCorrections = recentCorrections,
                videoDurationSec = videoDurationSec
            )

            // 6. Call Gemini with telemetry-paced ticker (68%..89%)
            Log.i(TAG, "Sending media to Gemini (mode=${settings.geminiModelMode}, photo=${downloadResult.isPhotoPost})...")
            val aiStartMs = SystemClock.elapsedRealtime()
            val apiKey = settings.geminiApiKey
            val expectedAiMs = latencyAverages.avgAiMs.coerceAtLeast(4_000L)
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
                            modelMode = settings.geminiModelMode,
                            onProgress = onStageProgress
                        )
                    } else {
                        geminiClient.analyzeReel(
                            apiKey = apiKey,
                            videoFile = downloadedVideoFile,
                            prompt = prompt,
                            modelMode = settings.geminiModelMode,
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

            val mergedLinks = LinkExtractor.extractAndMerge(
                aiLinks = analysis.extractedResources,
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
                structuredContent = gson.toJson(analysis.structuredContent),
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
                downloadedVideoBytes = downloadedBytes,
                coverSizeBytes = framesResult.coverSizeBytes,
                framesExtractedCount = framesResult.keyMomentsWithImages.size,
                linksExtractedCount = mergedLinks.size,
                aiModelUsed = resolvedModel,
                processingError = null
            )

            reelDao.update(updatedReel)

            // Post actionable saved notification (Favorite / Mark Reviewed)
            runCatching {
                ReelNotificationHelper.postReelSavedNotification(
                    context = applicationContext,
                    shortcode = shortcode,
                    title = updatedReel.title,
                    category = validatedCategory,
                    summary = updatedReel.summary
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
            val conciseReason = if (rawMsg.length > 140) rawMsg.take(137) + "..." else rawMsg
            val errorMsg = "$failingStage failed: $conciseReason"
            Log.e(TAG, "Failed processing $shortcode [$failingStage]: $rawMsg", e)
            reelDao.updateProcessingAndStatus(shortcode, "FAILED", "FAILED", errorMsg, 0, null)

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
        var thumbPath: String? = null
        var coverBytes = 0L
        val moments = mutableListOf<KeyMomentWithImage>()

        imageFiles.forEachIndexed { idx, src ->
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

    private fun buildNotification(progress: Int, detail: String) =
        NotificationCompat.Builder(applicationContext, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Analyzing Instagram Reel")
            .setContentText(detail)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress.coerceIn(0, 100), progress <= 0)
            .build()

    private fun createForegroundInfo(notificationId: Int, progress: Int, detail: String): ForegroundInfo {
        val notification = buildNotification(progress, detail)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }
}
