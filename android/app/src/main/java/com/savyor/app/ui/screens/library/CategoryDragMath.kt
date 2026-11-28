package com.savyor.app.ui.screens.library

/**
 * Horizontal span of a category chip inside the scrollable category strip's content coordinates.
 * Storing content-space coordinates (rather than screen/root bounds of only visible LazyRow items)
 * ensures insertion-index math and drop indicators remain exact even when tabs scroll offscreen.
 */
data class CategoryChipSpan(
    val left: Float,
    val right: Float
) {
    val centerX: Float get() = (left + right) / 2f
    val width: Float get() = (right - left).coerceAtLeast(0f)
}

object CategoryDragMath {

    /**
     * Computes the insertion index in 0..orderedIds.size using strip content-space coordinates.
     */
    fun computeInsertIndex(
        orderedIds: List<Long>,
        contentSpans: Map<Long, CategoryChipSpan>,
        fingerContentX: Float
    ): Int {
        var insertAt = 0
        for (id in orderedIds) {
            val span = contentSpans[id] ?: continue
            if (fingerContentX > span.centerX) {
                insertAt++
            }
        }
        return insertAt.coerceIn(0, orderedIds.size)
    }

    /**
     * Computes the "|" insertion bar X position in strip content-space coordinates.
     * Subtract the strip's horizontal scroll value to obtain viewport X.
     */
    fun computeInsertBarContentX(
        orderedIds: List<Long>,
        contentSpans: Map<Long, CategoryChipSpan>,
        insertIdx: Int,
        fallbackGapPx: Float = 14f
    ): Float? {
        if (orderedIds.isEmpty() || insertIdx < 0) return null
        return when {
            insertIdx <= 0 -> {
                val first = contentSpans[orderedIds.first()] ?: return null
                first.left - fallbackGapPx
            }
            insertIdx >= orderedIds.size -> {
                val last = contentSpans[orderedIds.last()] ?: return null
                last.right + fallbackGapPx
            }
            else -> {
                val prev = contentSpans[orderedIds[insertIdx - 1]]
                val next = contentSpans[orderedIds[insertIdx]]
                when {
                    prev != null && next != null -> (prev.right + next.left) / 2f
                    next != null -> next.left - fallbackGapPx
                    prev != null -> prev.right + fallbackGapPx
                    else -> null
                }
            }
        }
    }

    /**
     * Moves the item matching [draggedId] to [rawInsertIndex] (in 0..items.size) without
     * mutating the input list. Returns the original list if no position change occurs.
     */
    fun <T> applyReorder(
        items: List<T>,
        idSelector: (T) -> Long,
        draggedId: Long,
        rawInsertIndex: Int
    ): List<T> {
        if (items.size <= 1 || rawInsertIndex < 0) return items
        val curIdx = items.indexOfFirst { idSelector(it) == draggedId }
        if (curIdx < 0) return items
        val adjustedTarget = if (rawInsertIndex > curIdx) rawInsertIndex - 1 else rawInsertIndex
        val finalIdx = adjustedTarget.coerceIn(0, items.lastIndex)
        if (finalIdx == curIdx) return items
        val mutable = items.toMutableList()
        val moved = mutable.removeAt(curIdx)
        mutable.add(finalIdx, moved)
        return mutable
    }
}
