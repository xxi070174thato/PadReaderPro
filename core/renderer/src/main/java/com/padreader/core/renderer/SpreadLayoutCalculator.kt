package com.padreader.core.renderer

data class SpreadPages(val leftPageIndex: Int?, val rightPageIndex: Int?)

object SpreadLayoutCalculator {
    fun getSpreadForPage(pageIndex: Int, totalPages: Int, isDualPage: Boolean): SpreadPages {
        if (totalPages <= 0) return SpreadPages(null, null)
        val safeIndex = pageIndex.coerceIn(0, totalPages - 1)
        if (!isDualPage) return SpreadPages(safeIndex, null)
        if (safeIndex == 0) return SpreadPages(null, 0)
        val left = if (safeIndex % 2 == 1) safeIndex else safeIndex - 1
        val right = if (left + 1 < totalPages) left + 1 else null
        return SpreadPages(left, right)
    }

    fun nextSpreadStart(current: SpreadPages, totalPages: Int, isDualPage: Boolean): Int {
        if (!isDualPage) return ((current.leftPageIndex ?: 0) + 1).coerceAtMost((totalPages - 1).coerceAtLeast(0))
        val maxVisible = current.rightPageIndex ?: current.leftPageIndex ?: 0
        return (maxVisible + 1).coerceAtMost((totalPages - 1).coerceAtLeast(0))
    }

    fun prevSpreadStart(current: SpreadPages, isDualPage: Boolean): Int {
        if (!isDualPage) return ((current.leftPageIndex ?: 0) - 1).coerceAtLeast(0)
        val minVisible = current.leftPageIndex ?: current.rightPageIndex ?: 0
        return if (minVisible <= 1) 0 else (minVisible - 2).coerceAtLeast(0)
    }
}
