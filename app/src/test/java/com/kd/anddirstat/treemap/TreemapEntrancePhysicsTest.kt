package com.kd.anddirstat.treemap

import com.kd.anddirstat.treemap.TreemapEntrancePhysics.FULL_FALL_MS
import com.kd.anddirstat.treemap.TreemapEntrancePhysics.SPREAD_MS
import com.kd.anddirstat.treemap.TreemapEntrancePhysics.computeEntranceOrder
import com.kd.anddirstat.treemap.TreemapEntrancePhysics.fallDurationMs
import com.kd.anddirstat.treemap.TreemapEntrancePhysics.fallProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TreemapEntrancePhysicsTest {

    private val viewport = 2000f

    @Test
    fun fallDurationMs_shorterDistance_fallsStrictlyFaster() {
        val shortFall = fallDurationMs(200f, viewport)
        val midFall = fallDurationMs(1000f, viewport)
        val longFall = fallDurationMs(2000f, viewport)

        assertTrue(shortFall < midFall)
        assertTrue(midFall < longFall)

        // A fall across the whole viewport takes exactly FULL_FALL_MS; a quarter-distance fall
        // takes half that time, proving the sqrt(distance) curve rather than a constant duration.
        assertEquals(FULL_FALL_MS, longFall, 0.001f)
        assertEquals(FULL_FALL_MS * 0.5f, fallDurationMs(500f, viewport), 0.001f)
    }

    @Test
    fun fallProgress_halfFallTime_coversQuarterDistance() {
        // distance == viewport => duration == FULL_FALL_MS
        val halfTime = 0.5f * FULL_FALL_MS
        val progress = fallProgress(halfTime, 0f, viewport, viewport)

        // d = 0.5 * g * t^2 => halfway in time is only a quarter of the distance,
        // not the >0.5 value an ease-out curve would produce.
        assertEquals(0.25f, progress, 0.001f)
        assertTrue(progress < 0.5f)
        assertEquals(1f, fallProgress(FULL_FALL_MS, 0f, viewport, viewport), 0.001f)
    }

    @Test
    fun fallProgress_staggerAndNegativeTime() {
        // Bottom tile (order 0) starts falling immediately, before the spread window ends.
        assertTrue(fallProgress(SPREAD_MS * 0.5f, 0f, viewport, viewport) > 0f)
        assertTrue(fallProgress(1f, 0f, viewport, viewport) > 0f)

        // Top tile (order 1) stays parked until elapsedMs exceeds SPREAD_MS.
        assertEquals(0f, fallProgress(SPREAD_MS, 1f, viewport, viewport), 0.001f)
        assertTrue(fallProgress(SPREAD_MS + 1f, 1f, viewport, viewport) > 0f)

        // Time before the animation begins is treated as fully settled.
        assertEquals(1f, fallProgress(-1f, 1f, viewport, viewport), 0.001f)
    }

    @Test
    fun computeEntranceOrder_bottomTileScoresLowerThanTopTile() {
        val minLeft = 0f
        val maxLeft = 1000f
        val minBottom = 0f
        val maxBottom = 1000f

        val bottomTile = computeEntranceOrder(
            left = 0f, top = 900f, height = 100f,
            minLeft = minLeft, maxLeft = maxLeft,
            minBottom = minBottom, maxBottom = maxBottom
        )
        val topTile = computeEntranceOrder(
            left = 1000f, top = 0f, height = 100f,
            minLeft = minLeft, maxLeft = maxLeft,
            minBottom = minBottom, maxBottom = maxBottom
        )

        assertTrue("bottom tile should fall first: $bottomTile", bottomTile < 0.2f)
        assertTrue("top tile should fall last: $topTile", topTile > 0.8f)
        assertTrue(bottomTile < topTile)
    }
}
