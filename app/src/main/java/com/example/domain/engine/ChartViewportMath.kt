package com.example.domain.engine

import kotlin.math.roundToInt

/**
 * Pure deterministic viewport math for interactive candlestick pinch-to-zoom,
 * horizontal drag/pan across historical candles, and crosshair inspection.
 *
 * `panOffsetFromRight == 0` displays the latest candles on the right edge.
 * Increasing `panOffsetFromRight` scrolls left into older historical candles.
 */
data class ChartViewportState(
    val visibleCount: Int = 55,
    val panOffsetFromRight: Int = 0
) {
    fun clamp(totalBars: Int, minVisible: Int = MIN_VISIBLE_BARS, maxVisible: Int = MAX_VISIBLE_BARS): ChartViewportState {
        if (totalBars <= 0) return ChartViewportState(visibleCount = minVisible, panOffsetFromRight = 0)
        val upper = totalBars.coerceAtLeast(minVisible).coerceAtMost(maxVisible.coerceAtLeast(totalBars))
        val clampedVisible = visibleCount.coerceIn(minVisible.coerceAtMost(totalBars), upper)
        val maxPan = (totalBars - clampedVisible).coerceAtLeast(0)
        val clampedPan = panOffsetFromRight.coerceIn(0, maxPan)
        return ChartViewportState(visibleCount = clampedVisible, panOffsetFromRight = clampedPan)
    }

    /**
     * Returns the inclusive [startIndex, endExclusive] window into the full candle list.
     */
    fun visibleRange(totalBars: Int): IntRange {
        if (totalBars <= 0) return IntRange.EMPTY
        val safe = clamp(totalBars)
        val endExclusive = (totalBars - safe.panOffsetFromRight).coerceIn(1, totalBars)
        val start = (endExclusive - safe.visibleCount).coerceAtLeast(0)
        return start until endExclusive
    }

    fun isViewingLatest(): Boolean = panOffsetFromRight == 0

    companion object {
        const val MIN_VISIBLE_BARS = 12
        const val MAX_VISIBLE_BARS = 240

        /**
         * Applies a pinch gesture `zoomFactor` (> 1f zooms IN showing fewer candles;
         * < 1f zooms OUT showing more candles) while keeping the right anchor stable.
         */
        fun applyPinchZoom(
            current: ChartViewportState,
            zoomFactor: Float,
            totalBars: Int
        ): ChartViewportState {
            if (!zoomFactor.isFinite() || zoomFactor <= 0.01f || totalBars <= 0) return current.clamp(totalBars)
            val targetVisible = (current.visibleCount / zoomFactor).roundToInt()
            return current.copy(visibleCount = targetVisible).clamp(totalBars)
        }

        /**
         * Applies a horizontal drag delta in pixels (`panDeltaPx > 0` = finger dragged right,
         * which pulls older historical candles from the left into view, increasing `panOffsetFromRight`).
         */
        fun applyHorizontalPan(
            current: ChartViewportState,
            panDeltaPx: Float,
            canvasWidthPx: Float,
            totalBars: Int
        ): ChartViewportState {
            if (!panDeltaPx.isFinite() || canvasWidthPx <= 1f || totalBars <= 0) return current.clamp(totalBars)
            val safe = current.clamp(totalBars)
            val pxPerBar = canvasWidthPx / safe.visibleCount.coerceAtLeast(1).toFloat()
            val deltaBars = (panDeltaPx / pxPerBar).roundToInt()
            if (deltaBars == 0) return safe
            return safe.copy(panOffsetFromRight = safe.panOffsetFromRight + deltaBars).clamp(totalBars)
        }

        /**
         * Computes the bar index inside the currently visible slice for a tap/drag x-coordinate.
         */
        fun barIndexForX(xPx: Float, canvasWidthPx: Float, visibleBarCount: Int): Int? {
            if (visibleBarCount <= 0 || canvasWidthPx <= 1f || !xPx.isFinite()) return null
            val norm = (xPx / canvasWidthPx).coerceIn(0f, 0.9999f)
            return (norm * visibleBarCount).toInt().coerceIn(0, visibleBarCount - 1)
        }
    }
}
