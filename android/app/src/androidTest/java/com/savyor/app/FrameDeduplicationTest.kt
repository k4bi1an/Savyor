package com.savyor.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.savyor.app.data.remote.FrameExtractor
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FrameDeduplicationTest {

    @Test
    fun skipsMomentsWithin3SecondsOfCoverAndDropsNearIdenticalFrames() {
        val coverTimeUs = 1_500_000L // 1.5s
        assertTrue(FrameExtractor.shouldSkipMomentNearCover(1_000_000L, coverTimeUs))
        assertTrue(FrameExtractor.shouldSkipMomentNearCover(3_000_000L, coverTimeUs))
        assertTrue(FrameExtractor.shouldSkipMomentNearCover(4_000_000L, coverTimeUs))
        assertFalse(FrameExtractor.shouldSkipMomentNearCover(4_500_000L, coverTimeUs))
        assertFalse(FrameExtractor.shouldSkipMomentNearCover(6_000_000L, coverTimeUs))

        // Near-identical bitmaps (diff by tiny 1px stroke) -> dropped
        val bmpA = Bitmap.createBitmap(120, 160, Bitmap.Config.ARGB_8888).apply {
            Canvas(this).apply {
                drawColor(Color.rgb(30, 40, 50))
                drawRect(20f, 30f, 100f, 120f, Paint().apply { color = Color.rgb(210, 210, 220) })
            }
        }
        val bmpNearCopy = bmpA.copy(Bitmap.Config.ARGB_8888, true).apply {
            Canvas(this).drawPoint(5f, 5f, Paint().apply { color = Color.WHITE })
        }
        val bmpDifferent = Bitmap.createBitmap(120, 160, Bitmap.Config.ARGB_8888).apply {
            Canvas(this).apply {
                drawColor(Color.rgb(220, 200, 180))
                drawCircle(60f, 80f, 40f, Paint().apply { color = Color.rgb(20, 20, 30) })
            }
        }

        try {
            val sigA = FrameExtractor.compute16x16LumaSignature(bmpA)
            val sigNear = FrameExtractor.compute16x16LumaSignature(bmpNearCopy)
            val sigDiff = FrameExtractor.compute16x16LumaSignature(bmpDifferent)

            assertTrue(
                "Near-identical frame must be detected as duplicate",
                FrameExtractor.isNearDuplicateSignature(sigNear, listOf(sigA))
            )
            assertFalse(
                "Visually distinct frame must be kept",
                FrameExtractor.isNearDuplicateSignature(sigDiff, listOf(sigA))
            )
        } finally {
            bmpA.recycle()
            bmpNearCopy.recycle()
            bmpDifferent.recycle()
        }
    }
}
