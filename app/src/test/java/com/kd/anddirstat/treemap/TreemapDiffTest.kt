package com.kd.anddirstat.treemap

import androidx.compose.ui.graphics.Color
import com.kd.anddirstat.model.CompactNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TreemapDiffTest {

    private fun tile(
        name: String,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        size: Long = 100L,
        isApp: Boolean = false,
        pkgName: String? = null,
        path: String = name
    ) = TreemapTile(
        node = CompactNode(name = name, isDirectory = false, size = size),
        path = path,
        left = left,
        top = top,
        width = width,
        height = height,
        isApp = isApp,
        pkgName = pkgName,
        baseColor = Color.Blue,
        gradientColors = listOf(Color.Blue, Color.Cyan)
    )

    @Test
    fun keptTilesMapOldRectToNewRectAndIncludeUnderlayWhenChanged() {
        val old = listOf(tile("moved", 0f, 0f, 10f, 10f), tile("same", 20f, 20f, 5f, 5f, size = 250L))
        val new = listOf(tile("moved", 5f, 10f, 20f, 30f, size = 90L), tile("same", 20f, 20f, 5f, 5f, size = 250L))

        val result = TreemapDiff.computeTreemapMorph(old, new)

        // 2 UNDERLAY floor tiles + 2 KEPT live tiles
        assertEquals(4, result.morphTiles.size)
        val floor = result.morphTiles.take(2)
        val live = result.morphTiles.drop(2)
        assertTrue(floor.all { it.diffKind == TileDiffKind.UNDERLAY })
        assertTrue(live.all { it.diffKind == TileDiffKind.KEPT })
        live.first().let {
            assertEquals("moved", it.path)
            assertEquals(0f, it.startLeft, 0f)
            assertEquals(0f, it.startTop, 0f)
            assertEquals(10f, it.startWidth, 0f)
            assertEquals(10f, it.startHeight, 0f)
            assertEquals(5f, it.endLeft, 0f)
            assertEquals(10f, it.endTop, 0f)
            assertEquals(20f, it.endWidth, 0f)
            assertEquals(30f, it.endHeight, 0f)
            assertEquals(90L, it.sizeBytes)
            assertEquals(0f, it.diffKind.flag, 0f)
        }
        live[1].let {
            assertEquals(20f, it.startLeft, 0f)
            assertEquals(5f, it.endWidth, 0f)
            assertEquals(250L, it.sizeBytes)
        }
        assertEquals(1, result.movedOrResizedCount)
        assertEquals(0, result.addedCount)
        assertEquals(0, result.removedCount)
        assertNull(result.addedSampleName)
        assertNull(result.removedSampleName)
    }

    @Test
    fun addedTileExpandsFromExistingAncestorBoundsAndReportsSample() {
        val old = listOf(
            tile("old.mp4", 80f, 80f, 20f, 20f, size = 100L, path = "Files/Movies/old.mp4")
        )
        val new = listOf(
            tile("new-big", 0f, 0f, 80f, 100f, size = 900L, path = "Files/Movies/new-big"),
            tile("old.mp4", 80f, 0f, 20f, 100f, size = 100L, path = "Files/Movies/old.mp4")
        )

        val result = TreemapDiff.computeTreemapMorph(old, new)

        val added = result.morphTiles.first { it.diffKind == TileDiffKind.ADDED }
        assertEquals("Files/Movies/new-big", added.path)
        assertEquals("new-big", added.name)
        // Immediate ancestor Files/Movies was small (20x20 <= 80x100 * 2), so it expands from (80,80,20,20)
        assertEquals(80f, added.startLeft, 0f)
        assertEquals(80f, added.startTop, 0f)
        assertEquals(20f, added.startWidth, 0f)
        assertEquals(20f, added.startHeight, 0f)
        assertEquals(0f, added.endLeft, 0f)
        assertEquals(0f, added.endTop, 0f)
        assertEquals(80f, added.endWidth, 0f)
        assertEquals(100f, added.endHeight, 0f)
        assertEquals(1f, added.diffKind.flag, 0f)
        assertEquals(1, result.addedCount)
        assertEquals("new-big", result.addedSampleName)
        assertEquals(0, result.removedCount)
        assertNull(result.removedSampleName)
    }

    @Test
    fun removedTilesRenderFirstAsOpaqueFloorBehindExpandingKeepTiles() {
        val old = listOf(
            tile("keep", 0f, 0f, 10f, 10f),
            tile("small", 10f, 0f, 3f, 4f, size = 10L),
            tile("large-app", 13f, 0f, 7f, 10f, size = 900L, isApp = true, pkgName = "com.example")
        )
        val new = listOf(tile("keep", 0f, 0f, 20f, 10f))

        val result = TreemapDiff.computeTreemapMorph(old, new)

        // 3 floor tiles (1 UNDERLAY, 2 REMOVED) followed by 1 KEPT live tile
        assertEquals(4, result.morphTiles.size)
        assertEquals(TileDiffKind.UNDERLAY, result.morphTiles[0].diffKind)
        assertEquals(TileDiffKind.REMOVED, result.morphTiles[1].diffKind)
        assertEquals(TileDiffKind.REMOVED, result.morphTiles[2].diffKind)
        assertEquals(TileDiffKind.KEPT, result.morphTiles[3].diffKind)

        val large = result.morphTiles[2]
        assertEquals("large-app", large.path)
        assertEquals(13f, large.startLeft, 0f)
        assertEquals(13f, large.endLeft, 0f)
        assertEquals(7f, large.endWidth, 0f)
        assertEquals(900L, large.sizeBytes)
        assertTrue(large.isApp)
        assertEquals("com.example", large.pkgName)
        assertEquals(-1f, large.diffKind.flag, 0f)

        assertEquals(0, result.addedCount)
        assertEquals(2, result.removedCount)
        assertEquals(1, result.movedOrResizedCount)
        assertEquals("large-app", result.removedSampleName)
        assertNull(result.addedSampleName)
        assertFalse(result.morphTiles.any { it.diffKind == TileDiffKind.ADDED })
    }

    @Test
    fun grownTileMarksGrownAndMapsInitToEndRect() {
        val old = listOf(
            tile("big.bin", 0f, 0f, 20f, 20f, size = 10L * 1024L * 1024L),
            tile("neighbor.bin", 20f, 0f, 80f, 20f, size = 40L * 1024L * 1024L)
        )
        val new = listOf(
            tile("big.bin", 0f, 0f, 60f, 20f, size = 30L * 1024L * 1024L),
            tile("neighbor.bin", 60f, 0f, 40f, 20f, size = 40L * 1024L * 1024L)
        )

        val result = TreemapDiff.computeTreemapMorph(old, new)

        assertEquals(1, result.grownCount)
        assertEquals("big.bin", result.grownSampleName)
        assertEquals(2, result.movedOrResizedCount)
        val live = result.morphTiles.filter { it.diffKind != TileDiffKind.UNDERLAY && it.diffKind != TileDiffKind.REMOVED }
        assertEquals(TileDiffKind.GROWN, live[0].diffKind)
        assertEquals(2f, live[0].diffKind.flag, 0f)
        assertEquals(20f, live[0].startWidth, 0f)
        assertEquals(60f, live[0].endWidth, 0f)
        assertEquals(TileDiffKind.KEPT, live[1].diffKind)
        assertEquals(20f, live[1].startLeft, 0f)
        assertEquals(60f, live[1].endLeft, 0f)
    }

    @Test
    fun randomMultiDirectoryMutationsHaveZeroHolesAcrossEveryFrame() {
        val rng = Random(42)
        val w = 200f
        val h = 300f

        fun randomTree(step: Int): CompactNode {
            val dirs = (0 until 8).mapNotNull { d ->
                if (rng.nextFloat() < 0.2f && d > 2) return@mapNotNull null
                val fileCount = rng.nextInt(1, 6)
                val children = (0 until fileCount).map { f ->
                    val name = if (rng.nextFloat() < 0.35f) "rand_${step}_$f.bin" else "fixed_$f.dat"
                    val sz = rng.nextLong(50_000L, 50_000_000L)
                    CompactNode(name = name, isDirectory = false, size = sz)
                }.sortedByDescending { it.size }.toTypedArray()
                CompactNode(name = "Dir$d", isDirectory = true, size = children.sumOf { it.size }, children = children)
            }.sortedByDescending { it.size }.toTypedArray()
            return CompactNode(name = "Device Storage", isDirectory = true, size = dirs.sumOf { it.size }, children = dirs)
        }

        var prevTiles = computeTreemapTiles(randomTree(0), "Device Storage", w, h)
        assertCoverage100Percent(prevTiles.map { floatArrayOf(it.left, it.top, it.width, it.height) }, w.toInt(), h.toInt(), "initial")

        var settled = prevTiles
        var activeMorph: List<MorphTile>? = null

        for (step in 1..25) {
            val nextTiles = computeTreemapTiles(randomTree(step), "Device Storage", w, h)
            assertCoverage100Percent(nextTiles.map { floatArrayOf(it.left, it.top, it.width, it.height) }, w.toInt(), h.toInt(), "settled step $step")

            // Alternate between full settled morphs and interrupted rapid mid-morph changes!
            val interruptMidMorph = (step % 3 == 0) && activeMorph != null
            val startTiles = if (interruptMidMorph) {
                TreemapDiff.snapshotAt(activeMorph!!, 0.4f)
            } else {
                settled
            }
            val diff = TreemapDiff.computeTreemapMorph(startTiles, nextTiles, underlayTiles = settled)

            for (m in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
                val visible = diff.morphTiles.mapNotNull { mt ->
                    if (mt.diffKind == TileDiffKind.UNDERLAY || mt.diffKind == TileDiffKind.REMOVED) {
                        if (m >= 0.999f) null else floatArrayOf(mt.startLeft, mt.startTop, mt.startWidth, mt.startHeight)
                    } else {
                        val l = mt.startLeft + (mt.endLeft - mt.startLeft) * m
                        val t = mt.startTop + (mt.endTop - mt.startTop) * m
                        val rw = mt.startWidth + (mt.endWidth - mt.startWidth) * m
                        val rh = mt.startHeight + (mt.endHeight - mt.startHeight) * m
                        if (rw <= 0f || rh <= 0f) null else floatArrayOf(l, t, rw, rh)
                    }
                }
                assertCoverage100Percent(visible, w.toInt(), h.toInt(), "step=$step m=$m")
            }

            if (interruptMidMorph) {
                activeMorph = diff.morphTiles
            } else {
                settled = nextTiles
                activeMorph = null
            }
        }
    }

    private fun assertCoverage100Percent(rects: List<FloatArray>, width: Int, height: Int, label: String) {
        val covered = BooleanArray(width * height)
        for (r in rects) {
            val x0 = kotlin.math.ceil(r[0].toDouble() - 0.5).toInt().coerceIn(0, width)
            val y0 = kotlin.math.ceil(r[1].toDouble() - 0.5).toInt().coerceIn(0, height)
            val x1 = kotlin.math.floor((r[0] + r[2]).toDouble() + 0.5).toInt().coerceIn(0, width)
            val y1 = kotlin.math.floor((r[1] + r[3]).toDouble() + 0.5).toInt().coerceIn(0, height)
            for (y in y0 until y1) {
                val row = y * width
                for (x in x0 until x1) {
                    covered[row + x] = true
                }
            }
        }
        var uncovered = 0
        for (c in covered) if (!c) uncovered++
        assertEquals("Found $uncovered uncovered pixels at $label", 0, uncovered)
    }
}
