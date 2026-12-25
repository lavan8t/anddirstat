package com.kd.anddirstat.treemap

/**
 * Shared entrance timing for the GPU treemap and the perimeter glow overlay.
 * Both layers must use the same stagger and gravity curve or the bloom detaches from the tiles.
 */
object TreemapEntrancePhysics {
    const val SPREAD_MS = 650f
    const val FULL_FALL_MS = 520f
    const val TOTAL_MS = SPREAD_MS + FULL_FALL_MS

    /** 0 = bottom row drops first, 1 = top row drops last. */
    fun computeEntranceOrder(
        left: Float,
        top: Float,
        height: Float,
        minLeft: Float,
        maxLeft: Float,
        minBottom: Float,
        maxBottom: Float
    ): Float {
        val verticalOrder = ((maxBottom - (top + height)) / (maxBottom - minBottom).coerceAtLeast(1f)).coerceIn(0f, 1f)
        val horizOrder = ((left - minLeft) / (maxLeft - minLeft).coerceAtLeast(1f)).coerceIn(0f, 1f)
        return (verticalOrder * 0.88f + horizOrder * 0.12f).coerceIn(0f, 1f)
    }

    /** Constant g = 2 * H / FULL_FALL_MS^2; fall time scales with sqrt(distance). */
    fun fallDurationMs(fallDistancePx: Float, viewportHeightPx: Float): Float {
        return FULL_FALL_MS * kotlin.math.sqrt(
            fallDistancePx.coerceAtLeast(1f) / viewportHeightPx.coerceAtLeast(1f)
        )
    }

    /** True gravity fall: d = 0.5 * g * t^2, so progress is quadratic in elapsed/duration. */
    fun fallProgress(
        elapsedMs: Float,
        entranceOrder: Float,
        fallDistancePx: Float,
        viewportHeightPx: Float
    ): Float {
        if (elapsedMs < 0f) return 1f
        val delay = entranceOrder.coerceIn(0f, 1f) * SPREAD_MS
        val dt = elapsedMs - delay
        if (dt <= 0f) return 0f
        val duration = fallDurationMs(fallDistancePx, viewportHeightPx)
        val u = (dt / duration).coerceIn(0f, 1f)
        return u * u
    }
}
