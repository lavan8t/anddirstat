package com.kd.anddirstat.treemap

import androidx.compose.ui.graphics.Color
import com.kd.anddirstat.model.CompactNode

/** Sign used by the shader to distinguish morphing categories. */
enum class TileDiffKind(val flag: Float) {
    UNDERLAY(-2f), REMOVED(-1f), KEPT(0f), ADDED(1f), GROWN(2f)
}

/** One tile's animation endpoints; geometry is treemap canvas coordinates. */
data class MorphTile(
    val path: String,
    val name: String,
    val startLeft: Float,
    val startTop: Float,
    val startWidth: Float,
    val startHeight: Float,
    val endLeft: Float,
    val endTop: Float,
    val endWidth: Float,
    val endHeight: Float,
    val baseColor: Color,
    val gradientColors: List<Color>,
    val isApp: Boolean,
    val pkgName: String?,
    val diffKind: TileDiffKind,
    val sizeBytes: Long
)

data class TreemapDiffResult(
    val morphTiles: List<MorphTile>,
    val addedCount: Int,
    val removedCount: Int,
    val movedOrResizedCount: Int,
    val addedSampleName: String?,
    val removedSampleName: String?,
    val grownCount: Int = 0,
    val grownSampleName: String? = null
)

private const val MIN_MEANINGFUL_GROWTH_BYTES = 64L * 1024L

object TreemapDiff {

    private class BoundsAccumulator(
        var minL: Float,
        var minT: Float,
        var maxR: Float,
        var maxB: Float
    ) {
        fun include(l: Float, t: Float, w: Float, h: Float) {
            if (l < minL) minL = l
            if (t < minT) minT = t
            val r = l + w
            val b = t + h
            if (r > maxR) maxR = r
            if (b > maxB) maxB = b
        }

        val width: Float get() = (maxR - minL).coerceAtLeast(0f)
        val height: Float get() = (maxB - minT).coerceAtLeast(0f)
    }

    /**
     * Snapshots the live interpolated geometry at progress [m] so rapid consecutive updates
     * continue smoothly from where tiles currently sit on screen without snapping.
     */
    fun snapshotAt(morphTiles: List<MorphTile>, m: Float): List<TreemapTile> {
        val t = m.coerceIn(0f, 1f)
        val result = ArrayList<TreemapTile>(morphTiles.size)
        for (mt in morphTiles) {
            if (mt.diffKind == TileDiffKind.UNDERLAY || mt.diffKind == TileDiffKind.REMOVED) continue
            val l = mt.startLeft + (mt.endLeft - mt.startLeft) * t
            val top = mt.startTop + (mt.endTop - mt.startTop) * t
            val w = (mt.startWidth + (mt.endWidth - mt.startWidth) * t).coerceAtLeast(0.01f)
            val h = (mt.startHeight + (mt.endHeight - mt.startHeight) * t).coerceAtLeast(0.01f)
            result.add(
                TreemapTile(
                    node = CompactNode(name = mt.name, isDirectory = false, size = mt.sizeBytes),
                    path = mt.path,
                    left = l,
                    top = top,
                    width = w,
                    height = h,
                    isApp = mt.isApp,
                    pkgName = mt.pkgName,
                    baseColor = mt.baseColor,
                    gradientColors = mt.gradientColors
                )
            )
        }
        return result
    }

    fun computeTreemapMorph(
        oldTiles: List<TreemapTile>,
        newTiles: List<TreemapTile>,
        underlayTiles: List<TreemapTile> = oldTiles
    ): TreemapDiffResult {
        val oldByPath = oldTiles.associateBy { it.path }
        val newByPath = newTiles.associateBy { it.path }

        // Build ancestor directory bounding boxes from oldTiles so added tiles emerge directly
        // from their existing parent/ancestor folder rather than opening a void in space.
        val ancestorBounds = HashMap<String, BoundsAccumulator>()
        for (old in oldTiles) {
            var idx = old.path.lastIndexOf('/')
            while (idx > 0) {
                val prefix = old.path.substring(0, idx)
                val acc = ancestorBounds[prefix]
                if (acc == null) {
                    ancestorBounds[prefix] = BoundsAccumulator(
                        old.left,
                        old.top,
                        old.left + old.width,
                        old.top + old.height
                    )
                } else {
                    acc.include(old.left, old.top, old.width, old.height)
                }
                idx = prefix.lastIndexOf('/')
            }
        }

        val liveTiles = ArrayList<MorphTile>(newTiles.size)
        val floorTiles = ArrayList<MorphTile>(underlayTiles.size)
        var addedCount = 0
        var grownCount = 0
        var movedOrResizedCount = 0
        var largestAdded: TreemapTile? = null
        var largestGrown: TreemapTile? = null
        var largestRemoved: TreemapTile? = null

        for (tile in newTiles) {
            val old = oldByPath[tile.path]
            if (old == null) {
                addedCount++
                if (largestAdded == null || tile.node.size > largestAdded!!.node.size) largestAdded = tile
                val (sL, sT, sW, sH) = seedStartRectForAdded(tile, ancestorBounds)
                liveTiles.add(
                    tile.morph(
                        startLeft = sL,
                        startTop = sT,
                        startWidth = sW,
                        startHeight = sH,
                        endLeft = tile.left,
                        endTop = tile.top,
                        endWidth = tile.width,
                        endHeight = tile.height,
                        diffKind = TileDiffKind.ADDED
                    )
                )
            } else {
                val growthDelta = tile.node.size - old.node.size
                val isGrown = growthDelta >= maxOf(MIN_MEANINGFUL_GROWTH_BYTES, old.node.size / 10L)
                if (isGrown) {
                    grownCount++
                    if (largestGrown == null || growthDelta > (largestGrown!!.node.size - (oldByPath[largestGrown!!.path]?.node?.size ?: 0L))) {
                        largestGrown = tile
                    }
                }
                if (old.left != tile.left || old.top != tile.top || old.width != tile.width || old.height != tile.height) {
                    movedOrResizedCount++
                }
                liveTiles.add(
                    tile.morph(
                        startLeft = old.left,
                        startTop = old.top,
                        startWidth = old.width,
                        startHeight = old.height,
                        endLeft = tile.left,
                        endTop = tile.top,
                        endWidth = tile.width,
                        endHeight = tile.height,
                        diffKind = if (isGrown) TileDiffKind.GROWN else TileDiffKind.KEPT
                    )
                )
            }
        }

        val removedPaths = HashSet<String>()
        for (tile in oldTiles) {
            if (!newByPath.containsKey(tile.path)) {
                removedPaths.add(tile.path)
                if (largestRemoved == null || tile.node.size > largestRemoved!!.node.size) largestRemoved = tile
            }
        }

        val hasAnyChange = addedCount > 0 || removedPaths.isNotEmpty() || grownCount > 0 || movedOrResizedCount > 0
        if (hasAnyChange) {
            // Floor tiles (REMOVED + UNDERLAY) render FIRST and stay opaque at their old rects
            // behind moving/expanding liveTiles so neighbors smoothly fill holes and zero
            // background pixels are ever exposed even when squarified partitions reorder in 2D.
            for (tile in underlayTiles) {
                val isRemoved = removedPaths.contains(tile.path)
                floorTiles.add(
                    tile.morph(
                        startLeft = tile.left,
                        startTop = tile.top,
                        startWidth = tile.width,
                        startHeight = tile.height,
                        endLeft = tile.left,
                        endTop = tile.top,
                        endWidth = tile.width,
                        endHeight = tile.height,
                        diffKind = if (isRemoved) TileDiffKind.REMOVED else TileDiffKind.UNDERLAY
                    )
                )
            }
        }

        return TreemapDiffResult(
            morphTiles = floorTiles + liveTiles,
            addedCount = addedCount,
            removedCount = removedPaths.size,
            movedOrResizedCount = movedOrResizedCount,
            addedSampleName = largestAdded?.node?.name,
            removedSampleName = largestRemoved?.node?.name,
            grownCount = grownCount,
            grownSampleName = largestGrown?.node?.name
        )
    }

    private fun seedStartRectForAdded(
        tile: TreemapTile,
        ancestorBounds: Map<String, BoundsAccumulator>
    ): FloatArray {
        val parentSlash = tile.path.lastIndexOf('/')
        val immediateParent = if (parentSlash > 0) tile.path.substring(0, parentSlash) else null
        val immediateAcc = immediateParent?.let { ancestorBounds[it] }
        if (immediateAcc != null) {
            val accArea = immediateAcc.width * immediateAcc.height
            val newArea = tile.width * tile.height
            if (accArea > 0f && accArea <= newArea * 2.0f) {
                // Parent folder grew sharply due to this new file: expand from the parent's old box.
                return floatArrayOf(immediateAcc.minL, immediateAcc.minT, immediateAcc.width, immediateAcc.height)
            }
        }

        var idx = parentSlash
        while (idx > 0) {
            val acc = ancestorBounds[tile.path.substring(0, idx)]
            if (acc != null && acc.width > 0f && acc.height > 0f) {
                val seedW = minOf(tile.width * 0.25f, acc.width * 0.35f).coerceAtLeast(1f)
                val seedH = minOf(tile.height * 0.25f, acc.height * 0.35f).coerceAtLeast(1f)
                val cx = (tile.left + tile.width * 0.5f).coerceIn(acc.minL, acc.maxR)
                val cy = (tile.top + tile.height * 0.5f).coerceIn(acc.minT, acc.maxB)
                val maxL = (acc.maxR - seedW).coerceAtLeast(acc.minL)
                val maxT = (acc.maxB - seedH).coerceAtLeast(acc.minT)
                return floatArrayOf(
                    (cx - seedW * 0.5f).coerceIn(acc.minL, maxL),
                    (cy - seedH * 0.5f).coerceIn(acc.minT, maxT),
                    seedW,
                    seedH
                )
            }
            idx = tile.path.lastIndexOf('/', idx - 1)
        }

        return floatArrayOf(
            tile.left + tile.width * 0.5f,
            tile.top + tile.height * 0.5f,
            0f,
            0f
        )
    }

    private fun TreemapTile.morph(
        startLeft: Float,
        startTop: Float,
        startWidth: Float,
        startHeight: Float,
        endLeft: Float,
        endTop: Float,
        endWidth: Float,
        endHeight: Float,
        diffKind: TileDiffKind
    ) = MorphTile(
        path = path,
        name = node.name,
        startLeft = startLeft,
        startTop = startTop,
        startWidth = startWidth,
        startHeight = startHeight,
        endLeft = endLeft,
        endTop = endTop,
        endWidth = endWidth,
        endHeight = endHeight,
        baseColor = baseColor,
        gradientColors = gradientColors,
        isApp = isApp,
        pkgName = pkgName,
        diffKind = diffKind,
        sizeBytes = node.size
    )
}
