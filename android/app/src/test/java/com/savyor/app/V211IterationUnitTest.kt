package com.savyor.app

import com.savyor.app.data.local.EncryptedSettingsManager
import com.savyor.app.data.remote.GeminiModelOption
import com.savyor.app.ui.screens.library.CategoryChipSpan
import com.savyor.app.ui.screens.library.CategoryDragMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V211IterationUnitTest {

    private data class FakeCat(val id: Long, val name: String)

    @Test
    fun `category drag math handles dragging first item all the way to the end when earlier tabs are scrolled offscreen`() {
        val cats = listOf(
            FakeCat(1L, "Looksmaxxing"),
            FakeCat(2L, "Recipes & Cooking"),
            FakeCat(3L, "Posture"),
            FakeCat(4L, "Fashion"),
            FakeCat(5L, "Tech & Code"),
            FakeCat(6L, "Health & Fitness"),
            FakeCat(7L, "Other")
        )
        // Content-space spans spanning 0..1450px (wider than a typical ~1080px viewport)
        val spans = mapOf(
            1L to CategoryChipSpan(40f, 220f),
            2L to CategoryChipSpan(260f, 500f),
            3L to CategoryChipSpan(540f, 670f),
            4L to CategoryChipSpan(710f, 840f),
            5L to CategoryChipSpan(880f, 1060f),
            6L to CategoryChipSpan(1100f, 1310f),
            7L to CategoryChipSpan(1350f, 1470f)
        )
        val ids = cats.map { it.id }

        // User drags "Looksmaxxing" (id=1) past the center of the last category "Other" (center=1410)
        val insertIdx = CategoryDragMath.computeInsertIndex(ids, spans, fingerContentX = 1460f)
        assertEquals(7, insertIdx)

        // Drop indicator "|" must appear AFTER the last item (1470 + gap), never jumping back to Tech & Code
        val barX = CategoryDragMath.computeInsertBarContentX(ids, spans, insertIdx, fallbackGapPx = 20f)
        assertNotNull(barX)
        assertEquals(1490f, barX!!, 0.01f)

        val reordered = CategoryDragMath.applyReorder(cats, { it.id }, draggedId = 1L, rawInsertIndex = insertIdx)
        assertEquals(listOf(2L, 3L, 4L, 5L, 6L, 7L, 1L), reordered.map { it.id })
        assertEquals("Looksmaxxing", reordered.last().name)
    }

    @Test
    fun `category drag math handles dragging last item to start and adjacent swaps`() {
        val cats = listOf(
            FakeCat(10L, "Tech"),
            FakeCat(20L, "Design"),
            FakeCat(30L, "Cooking"),
            FakeCat(40L, "Other")
        )
        val spans = mapOf(
            10L to CategoryChipSpan(0f, 100f),
            20L to CategoryChipSpan(140f, 260f),
            30L to CategoryChipSpan(300f, 440f),
            40L to CategoryChipSpan(480f, 580f)
        )
        val ids = cats.map { it.id }

        // Dragging last item (40) before first item (10)
        val startInsert = CategoryDragMath.computeInsertIndex(ids, spans, fingerContentX = 20f)
        assertEquals(0, startInsert)
        val barAtStart = CategoryDragMath.computeInsertBarContentX(ids, spans, startInsert, fallbackGapPx = 14f)
        assertEquals(-14f, barAtStart!!, 0.01f)
        val movedToFront = CategoryDragMath.applyReorder(cats, { it.id }, draggedId = 40L, rawInsertIndex = startInsert)
        assertEquals(listOf(40L, 10L, 20L, 30L), movedToFront.map { it.id })

        // Dragging item 10 between 20 (right=260) and 30 (left=300)
        val midInsert = CategoryDragMath.computeInsertIndex(ids, spans, fingerContentX = 280f)
        assertEquals(2, midInsert)
        val barBetween = CategoryDragMath.computeInsertBarContentX(ids, spans, midInsert)
        assertEquals(280f, barBetween!!, 0.01f)
        val movedMid = CategoryDragMath.applyReorder(cats, { it.id }, draggedId = 10L, rawInsertIndex = midInsert)
        assertEquals(listOf(20L, 10L, 30L, 40L), movedMid.map { it.id })
    }

    @Test
    fun `default gemini model for new users is 3_5 flash lite`() {
        assertEquals("gemini-3.5-flash-lite", EncryptedSettingsManager.DEFAULT_GEMINI_MODEL_MODE)
        assertEquals(
            GeminiModelOption.GEMINI_3_5_FLASH_LITE,
            GeminiModelOption.fromModeKey(EncryptedSettingsManager.DEFAULT_GEMINI_MODEL_MODE)
        )
    }

    @Test
    fun `reminder preset hours are streamlined to sensible intervals`() {
        assertEquals(listOf(1, 6, 24), EncryptedSettingsManager.REMINDER_PRESET_HOURS)
        assertFalse(EncryptedSettingsManager.REMINDER_PRESET_HOURS.contains(3))
        assertFalse(EncryptedSettingsManager.REMINDER_PRESET_HOURS.contains(8))
        assertFalse(EncryptedSettingsManager.REMINDER_PRESET_HOURS.contains(12))
        assertTrue(EncryptedSettingsManager.REMINDER_PRESET_HOURS.size <= 3)
    }
}
