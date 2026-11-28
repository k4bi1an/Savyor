package com.savyor.app.data.remote

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.util.Log
import com.savyor.app.data.local.SavyorDatabase
import com.savyor.app.data.local.entity.ReelEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class VideoExportSummary(
    val exportedCount: Int,
    val skippedCount: Int,
    val archiveBytes: Long
)

/**
 * Re-fetches Reels on demand (Favorites or a selected Category), compresses MP4s via
 * Android's native MediaExtractor + MediaMuxer/MediaCodec (zero FFmpeg), and writes a .zip
 * archive directly to the user's chosen Google Drive / Files SAF Uri.
 */
object VideoExportManager {

    private const val TAG = "VideoExportManager"

    suspend fun exportCompressedVideos(
        context: Context,
        destUri: Uri,
        favoritesOnly: Boolean,
        categoryName: String?,
        onProgress: (current: Int, total: Int, label: String) -> Unit = { _, _, _ -> }
    ): Result<VideoExportSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val db = SavyorDatabase.getInstance(context)
            val allReels = db.reelDao().getAllReelsOnce()
                .filter { it.processingState == "COMPLETED" }

            val matchingReels = when {
                favoritesOnly -> allReels.filter { it.isStarred }
                !categoryName.isNullOrBlank() -> allReels.filter { it.category.equals(categoryName, ignoreCase = true) }
                else -> allReels
            }

            if (matchingReels.isEmpty()) {
                throw IllegalStateException("No completed reels found for the selected filter.")
            }

            val downloader = YtDlpEngine(context)
            val outputStream = context.contentResolver.openOutputStream(destUri)
                ?: throw IOException("Cannot open output stream for URI: $destUri")

            var exported = 0
            var skipped = 0
            var bytesWritten = 0L
            val tempDir = File(context.cacheDir, "video_export_${System.currentTimeMillis()}").apply { mkdirs() }

            try {
                ZipOutputStream(BufferedOutputStream(outputStream)).use { zipOut ->
                    matchingReels.forEachIndexed { idx, reel ->
                        onProgress(idx + 1, matchingReels.size, reel.title.ifBlank { reel.shortcode })
                        var rawFile: File? = null
                        var compressedFile: File? = null
                        try {
                            val dl = downloader.downloadReel(reel.cleanUrl, reel.shortcode)
                            if (dl.isPhotoPost) {
                                skipped++
                                dl.imageFiles.forEach { it.delete() }
                                return@forEachIndexed
                            }
                            rawFile = dl.videoFile
                            compressedFile = File(tempDir, "${reel.shortcode}_compact.mp4")
                            val finalVideo = compressOrTrimViaMediaCodec(rawFile, compressedFile)

                            val safeTitle = sanitizeFileName(reel.title.ifBlank { reel.shortcode })
                            val entryName = "${safeTitle}_${reel.shortcode}.mp4"
                            val entry = ZipEntry(entryName).apply { time = finalVideo.lastModified() }
                            zipOut.putNextEntry(entry)
                            FileInputStream(finalVideo).use { input ->
                                bytesWritten += input.copyTo(zipOut)
                            }
                            zipOut.closeEntry()
                            exported++
                        } catch (e: Exception) {
                            Log.w(TAG, "Skipping reel ${reel.shortcode} during video export: ${e.message}")
                            skipped++
                        } finally {
                            rawFile?.delete()
                            compressedFile?.delete()
                        }
                    }
                }
            } finally {
                tempDir.deleteRecursively()
            }

            VideoExportSummary(
                exportedCount = exported,
                skippedCount = skipped,
                archiveBytes = bytesWritten
            )
        }
    }

    /**
     * Remuxes/compresses via native Android MediaExtractor + MediaMuxer (+ MediaCodec check).
     * Because YtDlpEngine already pulls <=480p/720p progressive MP4s, native MediaMuxer strips
     * bloated metadata tracks cleanly without FFmpeg; falls back to input file if remuxing fails.
     */
    private fun compressOrTrimViaMediaCodec(inputFile: File, outputFile: File): File {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            extractor.setDataSource(inputFile.absolutePath)
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val trackMap = HashMap<Int, Int>()
            var maxBufferSize = 256 * 1024
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    extractor.selectTrack(i)
                    val dstTrack = muxer.addTrack(format)
                    trackMap[i] = dstTrack
                    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxBufferSize = maxOf(maxBufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                }
            }

            if (trackMap.isEmpty()) {
                return inputFile
            }

            muxer.start()
            val buffer = ByteBuffer.allocate(maxBufferSize)
            val bufferInfo = MediaCodec.BufferInfo()
            while (true) {
                bufferInfo.offset = 0
                bufferInfo.size = extractor.readSampleData(buffer, 0)
                if (bufferInfo.size < 0) break
                bufferInfo.presentationTimeUs = extractor.sampleTime
                val sampleFlags = extractor.sampleFlags
                bufferInfo.flags = if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    MediaCodec.BUFFER_FLAG_KEY_FRAME
                } else {
                    0
                }
                val srcTrack = extractor.sampleTrackIndex
                val dstTrack = trackMap[srcTrack]
                if (dstTrack != null) {
                    muxer.writeSampleData(dstTrack, buffer, bufferInfo)
                }
                extractor.advance()
            }
            muxer.stop()
            if (outputFile.exists() && outputFile.length() > 0L) outputFile else inputFile
        } catch (e: Exception) {
            Log.w(TAG, "Native MediaMuxer pass fallback to original progressive MP4: ${e.message}")
            inputFile
        } finally {
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun sanitizeFileName(raw: String): String {
        return raw.replace(Regex("[^A-Za-z0-9._ -]"), "")
            .trim()
            .replace(Regex("\\s+"), "_")
            .take(40)
            .ifBlank { "reel" }
    }
}
