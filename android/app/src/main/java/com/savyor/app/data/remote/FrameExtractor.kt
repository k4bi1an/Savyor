package com.savyor.app.data.remote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.util.Log
import com.savyor.app.domain.model.KeyMomentAnalysis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

data class ExtractedFramesResult(
    val thumbnailPath: String?,
    val keyMomentsWithImages: List<KeyMomentWithImage>,
    val videoDurationSec: Int = 0,
    val coverSizeBytes: Long = 0L
)

data class KeyMomentWithImage(
    val timestampSec: Int,
    val label: String,
    val webpPath: String
)

interface IFrameExtractor {
    suspend fun extractFrames(
        videoFile: File,
        shortcode: String,
        keyMoments: List<KeyMomentAnalysis>
    ): ExtractedFramesResult

    suspend fun extractFrames(
        videoFile: File,
        shortcode: String,
        keyMoments: List<KeyMomentAnalysis>,
        onProgress: (Int, Int) -> Unit
    ): ExtractedFramesResult = extractFrames(videoFile, shortcode, keyMoments)
}

class FrameExtractor(private val context: Context) : IFrameExtractor {

    companion object {
        private const val TAG = "FrameExtractor"
        private const val DARK_LUMA_THRESHOLD = 22.0
        private const val BRIGHT_LUMA_THRESHOLD = 242.0
        private const val MIN_LUMA_VARIANCE = 140.0
        const val DUPLICATE_MAD_THRESHOLD = 10.0
        const val COVER_MOMENT_MIN_GAP_US = 3_000_000L

        fun shouldSkipMomentNearCover(
            momentTimeUs: Long,
            coverTimeUs: Long,
            minGapUs: Long = COVER_MOMENT_MIN_GAP_US
        ): Boolean {
            if (coverTimeUs < 0L) return false
            return abs(momentTimeUs - coverTimeUs) < minGapUs
        }

        fun compute16x16LumaSignature(bitmap: Bitmap): IntArray {
            val sample = Bitmap.createScaledBitmap(bitmap, 16, 16, false)
            val sig = IntArray(256)
            try {
                var idx = 0
                for (y in 0 until 16) {
                    for (x in 0 until 16) {
                        val p = sample.getPixel(x, y)
                        sig[idx++] = (0.299 * Color.red(p) + 0.587 * Color.green(p) + 0.114 * Color.blue(p)).toInt()
                    }
                }
            } finally {
                if (sample !== bitmap) sample.recycle()
            }
            return sig
        }

        fun meanAbsoluteDifference(a: IntArray, b: IntArray): Double {
            if (a.size != b.size || a.isEmpty()) return Double.MAX_VALUE
            var total = 0L
            for (i in a.indices) {
                total += abs(a[i] - b[i])
            }
            return total.toDouble() / a.size.toDouble()
        }

        fun isNearDuplicateSignature(
            candidate: IntArray,
            existingSignatures: List<IntArray>,
            threshold: Double = DUPLICATE_MAD_THRESHOLD
        ): Boolean = existingSignatures.any { prev ->
            meanAbsoluteDifference(prev, candidate) < threshold
        }
    }

    private data class CoverFrameSelection(
        val bitmap: Bitmap,
        val timestampUs: Long
    )

    fun readVideoDurationSec(videoFile: File): Int {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(videoFile.absolutePath)
            val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            (ms / 1000L).toInt().coerceAtLeast(1)
        } catch (_: Exception) {
            0
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Extracts the clearest, sharpest non-blank frame near [timestampSec] for reverse-image product search.
     */
    suspend fun extractSharpestFrameForSearch(
        videoFile: File,
        timestampSec: Int,
        outFile: File
    ): File? = withContext(Dispatchers.IO) {
        if (!videoFile.exists() || videoFile.length() <= 0L) return@withContext null
        val retriever = MediaMetadataRetriever()
        var bestBmp: Bitmap? = null
        var bestScore = -1.0
        try {
            retriever.setDataSource(videoFile.absolutePath)
            val durationMs = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 10_000L).coerceAtLeast(500L)
            val durationUs = durationMs * 1000L
            val targetUs = (timestampSec.toLong() * 1_000_000L).coerceIn(0L, (durationUs - 100_000L).coerceAtLeast(0L))
            val offsets = listOf(0L, -500_000L, 500_000L, -1_000_000L, 1_000_000L)
            for (offset in offsets) {
                val tUs = (targetUs + offset).coerceIn(0L, (durationUs - 100_000L).coerceAtLeast(0L))
                val bmp = getFrameAtExactOrSync(retriever, tUs) ?: continue
                if (isBlankOrLowVarianceFrame(bmp)) {
                    bmp.recycle()
                    continue
                }
                val score = computeSharpnessScore(bmp)
                if (score > bestScore) {
                    bestBmp?.recycle()
                    bestBmp = bmp
                    bestScore = score
                } else {
                    bmp.recycle()
                }
            }
            val chosen = bestBmp ?: return@withContext null
            outFile.parentFile?.mkdirs()
            val maxDim = 1080
            val scale = minOf(1f, maxDim.toFloat() / maxOf(chosen.width, chosen.height).coerceAtLeast(1))
            val scaled = if (scale < 0.99f) {
                Bitmap.createScaledBitmap(
                    chosen,
                    (chosen.width * scale).toInt().coerceAtLeast(1),
                    (chosen.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                chosen
            }
            try {
                FileOutputStream(outFile).use { fos ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 90, fos)
                    fos.flush()
                }
            } finally {
                if (scaled !== chosen) scaled.recycle()
            }
            if (outFile.exists() && outFile.length() > 0L) outFile else null
        } catch (e: Exception) {
            Log.w(TAG, "Failed extracting sharpest frame at ${timestampSec}s: ${e.message}")
            null
        } finally {
            bestBmp?.recycle()
            runCatching { retriever.release() }
        }
    }

    private fun computeSharpnessScore(bitmap: Bitmap): Double {
        val sample = Bitmap.createScaledBitmap(bitmap, 64, 64, false)
        try {
            var gradSum = 0.0
            for (y in 0 until 63) {
                for (x in 0 until 63) {
                    val c = sample.getPixel(x, y)
                    val cx = sample.getPixel(x + 1, y)
                    val cy = sample.getPixel(x, y + 1)
                    val l = 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)
                    val lx = 0.299 * Color.red(cx) + 0.587 * Color.green(cx) + 0.114 * Color.blue(cx)
                    val ly = 0.299 * Color.red(cy) + 0.587 * Color.green(cy) + 0.114 * Color.blue(cy)
                    gradSum += abs(lx - l) + abs(ly - l)
                }
            }
            return gradSum / (63.0 * 63.0)
        } finally {
            if (sample !== bitmap) sample.recycle()
        }
    }

    override suspend fun extractFrames(
        videoFile: File,
        shortcode: String,
        keyMoments: List<KeyMomentAnalysis>
    ): ExtractedFramesResult = extractFrames(videoFile, shortcode, keyMoments) { _, _ -> }

    override suspend fun extractFrames(
        videoFile: File,
        shortcode: String,
        keyMoments: List<KeyMomentAnalysis>,
        onProgress: (Int, Int) -> Unit
    ): ExtractedFramesResult = withContext(Dispatchers.IO) {
        val outputDir = File(context.filesDir, "snapshots/$shortcode").apply { mkdirs() }
        val retriever = MediaMetadataRetriever()

        var thumbnailPath: String? = null
        var coverSizeBytes = 0L
        var durationSec = 0
        var coverTimeUs = -1L
        val momentsWithImages = mutableListOf<KeyMomentWithImage>()
        val savedSignatures = mutableListOf<IntArray>()

        try {
            retriever.setDataSource(videoFile.absolutePath)
            val durationMsStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val durationMs = (durationMsStr?.toLongOrNull() ?: 10_000L).coerceAtLeast(500L)
            val durationUs = durationMs * 1000L
            durationSec = (durationMs / 1000L).toInt().coerceAtLeast(1)

            // 1. Extract cover thumbnail (540px max width, quality 78 WebP)
            val coverSelection = extractBestCoverFrame(retriever, durationMs, durationUs, keyMoments)
            if (coverSelection != null) {
                coverTimeUs = coverSelection.timestampUs
                savedSignatures.add(compute16x16LumaSignature(coverSelection.bitmap))
                val thumbFile = File(outputDir, "thumb.webp")
                coverSizeBytes = ImageCompressor.saveOptimizedWebp(
                    bitmap = coverSelection.bitmap,
                    outFile = thumbFile,
                    maxWidthPx = 540,
                    quality = 78
                )
                thumbnailPath = thumbFile.absolutePath
                coverSelection.bitmap.recycle()
            }

            // 2. Extract up to 5 key-moment frames (720px max width, quality 80 WebP)
            //    skipping timestamps within 3s of the cover frame and dropping near-identical frames.
            val momentsToExtract = keyMoments.take(5)
            val totalSteps = (1 + momentsToExtract.size).coerceAtLeast(1)
            onProgress(1, totalSteps)
            momentsToExtract.forEachIndexed { index, moment ->
                val rawTimeUs = (moment.timestampSec.toLong() * 1_000_000L)
                    .coerceIn(0L, (durationUs - 100_000L).coerceAtLeast(0L))

                if (shouldSkipMomentNearCover(rawTimeUs, coverTimeUs)) {
                    Log.d(TAG, "Skipped moment at ${moment.timestampSec}s (within 3s of cover) for $shortcode")
                    onProgress(index + 2, totalSteps)
                    return@forEachIndexed
                }

                val frameRaw = extractNonBlankMomentFrame(retriever, rawTimeUs, durationUs)
                if (frameRaw != null) {
                    val signature = compute16x16LumaSignature(frameRaw)
                    if (!isNearDuplicateSignature(signature, savedSignatures)) {
                        savedSignatures.add(signature)
                        val frameFile = File(outputDir, "moment_${index}_${moment.timestampSec}s.webp")
                        ImageCompressor.saveOptimizedWebp(
                            bitmap = frameRaw,
                            outFile = frameFile,
                            maxWidthPx = 720,
                            quality = 80
                        )
                        momentsWithImages.add(
                            KeyMomentWithImage(
                                timestampSec = moment.timestampSec,
                                label = moment.label,
                                webpPath = frameFile.absolutePath
                            )
                        )
                    } else {
                        Log.d(TAG, "Skipped near-duplicate visual moment at ${moment.timestampSec}s for $shortcode")
                    }
                    frameRaw.recycle()
                }
                onProgress(index + 2, totalSteps)
            }

            Log.i(TAG, "Extracted ${momentsWithImages.size} key moment frames + thumb (${coverSizeBytes}B) for $shortcode")
            ExtractedFramesResult(
                thumbnailPath = thumbnailPath,
                keyMomentsWithImages = momentsWithImages,
                videoDurationSec = durationSec,
                coverSizeBytes = coverSizeBytes
            )
        } catch (e: Exception) {
            Log.e(TAG, "Frame extraction error for $shortcode: ${e.message}", e)
            ExtractedFramesResult(
                thumbnailPath = null,
                keyMomentsWithImages = emptyList(),
                videoDurationSec = durationSec,
                coverSizeBytes = 0L
            )
        } finally {
            try {
                retriever.release()
            } catch (e: Exception) {
                Log.w(TAG, "Retriever release error: ${e.message}")
            }
        }
    }

    private fun extractBestCoverFrame(
        retriever: MediaMetadataRetriever,
        durationMs: Long,
        durationUs: Long,
        keyMoments: List<KeyMomentAnalysis>
    ): CoverFrameSelection? {
        val primaryUs = minOf(1_500_000L, (durationUs * 15L) / 100L).coerceAtLeast(250_000L)
        val candidatesUs = buildList {
            add(primaryUs)
            add(500_000L.coerceAtMost(durationUs))
            if (durationMs >= 3_000L) add(3_000_000L)
            keyMoments.firstOrNull { it.timestampSec > 0 }?.let { firstMoment ->
                add((firstMoment.timestampSec.toLong() * 1_000_000L).coerceIn(0L, durationUs))
            }
            add((durationUs * 35L) / 100L)
        }.distinct()

        var fallbackSelection: CoverFrameSelection? = null
        for (timeUs in candidatesUs) {
            val frame = getFrameAtExactOrSync(retriever, timeUs) ?: continue
            if (!isBlankOrLowVarianceFrame(frame)) {
                fallbackSelection?.bitmap?.recycle()
                return CoverFrameSelection(frame, timeUs)
            }
            if (fallbackSelection == null) {
                fallbackSelection = CoverFrameSelection(frame, timeUs)
            } else {
                frame.recycle()
            }
        }
        return fallbackSelection
    }

    private fun extractNonBlankMomentFrame(
        retriever: MediaMetadataRetriever,
        targetTimeUs: Long,
        durationUs: Long
    ): Bitmap? {
        val offsetsUs = listOf(0L, 400_000L, -400_000L)
        var fallback: Bitmap? = null
        for (offset in offsetsUs) {
            val candidateUs = (targetTimeUs + offset).coerceIn(0L, (durationUs - 100_000L).coerceAtLeast(0L))
            val frame = getFrameAtExactOrSync(retriever, candidateUs) ?: continue
            if (!isBlankOrLowVarianceFrame(frame)) {
                fallback?.recycle()
                return frame
            }
            if (fallback == null) {
                fallback = frame
            } else {
                frame.recycle()
            }
        }
        return fallback
    }

    private fun getFrameAtExactOrSync(retriever: MediaMetadataRetriever, timeUs: Long): Bitmap? {
        return retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
            ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    }

    private fun isBlankOrLowVarianceFrame(bitmap: Bitmap): Boolean {
        val sample = Bitmap.createScaledBitmap(bitmap, 32, 32, false)
        try {
            var sum = 0.0
            var sumSq = 0.0
            val n = 32 * 32
            for (y in 0 until 32) {
                for (x in 0 until 32) {
                    val pixel = sample.getPixel(x, y)
                    val luma = 0.299 * Color.red(pixel) + 0.587 * Color.green(pixel) + 0.114 * Color.blue(pixel)
                    sum += luma
                    sumSq += luma * luma
                }
            }
            val mean = sum / n
            val variance = (sumSq / n) - (mean * mean)
            return mean < DARK_LUMA_THRESHOLD || mean > BRIGHT_LUMA_THRESHOLD || variance < MIN_LUMA_VARIANCE
        } finally {
            if (sample !== bitmap) sample.recycle()
        }
    }
}
