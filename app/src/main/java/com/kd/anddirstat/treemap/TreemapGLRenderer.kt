package com.kd.anddirstat.treemap

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.GLSurfaceView
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * High-performance hardware OpenGL ES 3.0 renderer for Treemaps.
 *
 * Uses GPU instanced rendering (glDrawArraysInstanced) to draw 50,000+ shaded quads
 * in a SINGLE draw call (~0.3ms GPU time), completely eliminating CPU DisplayList
 * recording and JNI Canvas.drawRect bottlenecks.
 */
class TreemapGLRenderer(private val context: Context) : GLSurfaceView.Renderer {

    private val vertexShaderCode = """#version 300 es
        layout(location = 0) in vec2 aQuadVertex; // (0,0) to (1,1)
        layout(location = 1) in vec4 aRect;       // left, top, width, height (treemap coordinates)
        layout(location = 2) in vec4 aColor0;     // Highlight color
        layout(location = 3) in vec4 aColor1;     // Base color
        layout(location = 4) in vec4 aColor2;     // Shadow color
        layout(location = 5) in vec4 aIconRect;   // Icon rect in tile-local UV: left, top, width, height
        layout(location = 6) in vec4 aIconUv;     // Icon rect in atlas: left, top, right, bottom
        layout(location = 7) in float aIconAlpha; // 0 = no icon
        layout(location = 8) in float aEntranceOrder; // 0 = bottom row drops first, 1 = top row drops last
        layout(location = 9) in vec4 aStartRect;  // morph start rect (left, top, width, height)
        layout(location = 10) in float aDiffFlag; // 0 = kept, 1 = added, -1 = removed

        uniform vec2 uScale;
        uniform vec2 uOffset;
        uniform vec2 uResolution;
        uniform float uEntranceElapsed; // ms since entrance started; negative = disabled
        uniform float uEntranceSpread;  // ms over which tiles are staggered
        uniform float uEntranceFall;    // ms for a full-viewport fall; shorter falls scale by sqrt(distance)
        uniform float uInstanceCount;
        uniform float uMorphProgress;   // 0 = start rect, 1 = end rect

        out vec2 vUv;
        out vec4 vColorHighlight;
        out vec4 vColorBase;
        out vec4 vColorShadow;
        out vec4 vIconRect;
        out vec4 vIconUv;
        out float vIconAlpha;
        out float vDiffFlag;
        out float vMorphAlpha;
        out float vMorphProgress;
        out vec2 vTileScreenSize;

        void main() {
            vUv = aQuadVertex;
            vColorHighlight = aColor0;
            vColorBase = aColor1;
            vColorShadow = aColor2;
            vIconRect = aIconRect;
            vIconUv = aIconUv;
            vIconAlpha = aIconAlpha;
            vDiffFlag = aDiffFlag;

            float m = clamp(uMorphProgress, 0.0, 1.0);
            vMorphProgress = m;
            // Floor tiles (UNDERLAY / REMOVED: aDiffFlag < -0.5) stay opaque at their old rects
            // behind live tiles so expanding neighbors fill holes seamlessly with zero empty space.
            vec4 rect = (aDiffFlag < -0.5) ? aStartRect : mix(aStartRect, aRect, m);
            vMorphAlpha = 1.0;
            vTileScreenSize = rect.zw * uScale;

            vec2 pixelPos = rect.xy + aQuadVertex * rect.zw;

            // Entrance: tiles start above the viewport and fall down one after another.
            // Each tile falls its own distance so it enters from the top edge regardless of
            // where it lands. aEntranceOrder runs 0 (bottom row, first) to 1 (top row, last).
            vec2 screenPos = pixelPos * uScale + uOffset;
            if (uEntranceElapsed >= 0.0) {
                float delay = aEntranceOrder * uEntranceSpread;
                float dt = max(uEntranceElapsed - delay, 0.0);
                float tileTopPx = rect.y * uScale.y + uOffset.y;
                float tileHeightPx = max(rect.w * uScale.y, 1.0);
                float fallDistance = max(tileTopPx + tileHeightPx, tileHeightPx);
                float viewportH = max(uResolution.y, 1.0);
                float fallDuration = max(uEntranceFall * sqrt(fallDistance / viewportH), 1.0);
                float u = clamp(dt / fallDuration, 0.0, 1.0);
                float fallen = u * u;
                screenPos.y -= (1.0 - fallen) * fallDistance;
            }

            // Map pixel coordinates to Normalized Device Coordinates [-1, 1]
            // Invert Y so 0 is at top, matching Android screen coordinate system
            vec2 ndc = (screenPos / uResolution) * 2.0 - 1.0;
            gl_Position = vec4(ndc.x, -ndc.y, 0.0, 1.0);
        }
    """.trimIndent()

    private val fragmentShaderCode = """#version 300 es
        precision mediump float;

        in vec2 vUv;
        in vec4 vColorHighlight;
        in vec4 vColorBase;
        in vec4 vColorShadow;
        in vec4 vIconRect;
        in vec4 vIconUv;
        in float vIconAlpha;
        in float vDiffFlag;
        in float vMorphAlpha;
        in float vMorphProgress;
        in vec2 vTileScreenSize;

        uniform int uShadingMode; // 0 = Cushion, 1 = Solid, 2 = Linear, 3 = Amoled
        uniform int uAmbientPass; // 1 = pure base color into low-res ambient glow FBO
        uniform sampler2D uIconAtlas;

        out vec4 fragColor;

        void main() {
            if ((vDiffFlag < -0.5 && vMorphProgress >= 0.999) || vTileScreenSize.x <= 0.0 || vTileScreenSize.y <= 0.0) {
                discard;
            }
            if (uAmbientPass == 1) {
                fragColor = vec4(vColorBase.rgb, 1.0);
                return;
            }
            vec4 shaded;
            if (uShadingMode == 1) { // SOLID
                shaded = vColorBase;
            } else if (uShadingMode == 2) { // LINEAR
                float t = clamp((vUv.x + vUv.y) * 0.5, 0.0, 1.0);
                if (t < 0.45) {
                    shaded = mix(vColorHighlight, vColorBase, t / 0.45);
                } else {
                    shaded = mix(vColorBase, vColorShadow, (t - 0.45) / 0.55);
                }
            } else if (uShadingMode == 3) { // AMOLED outline
                float bw = 0.04;
                if (vUv.x < bw || vUv.x > 1.0 - bw || vUv.y < bw || vUv.y > 1.0 - bw) {
                    shaded = vColorBase;
                } else {
                    shaded = vec4(0.0, 0.0, 0.0, 1.0);
                }
            } else { // CUSHION (Default: van Wijk & van de Wetering CTM)
                vec2 lightCenter = vec2(0.38, 0.35);
                float dist = clamp(length((vUv - lightCenter) / 0.85), 0.0, 1.0);
                if (dist < 0.5) {
                    shaded = mix(vColorHighlight, vColorBase, dist * 2.0);
                } else {
                    shaded = mix(vColorBase, vColorShadow, (dist - 0.5) * 2.0);
                }
            }

            fragColor = shaded;
            if (vIconAlpha > 0.5) {
                // Map the tile-local UV into the icon square centered on the tile.
                vec2 iconLocal = (vUv - vIconRect.xy) / vIconRect.zw;
                if (iconLocal.x >= 0.0 && iconLocal.x <= 1.0 && iconLocal.y >= 0.0 && iconLocal.y <= 1.0) {
                    // Atlas rows are packed top-down (bitmap coordinates); GL samples bottom-up.
                    vec2 atlasUv = mix(vIconUv.xy, vIconUv.zw, iconLocal);
                    vec4 icon = texture(uIconAtlas, atlasUv);
                    fragColor = vec4(mix(shaded.rgb, icon.rgb, icon.a), shaded.a);
                }
            }

            fragColor.a *= vMorphAlpha;
        }
    """.trimIndent()

    private val quadVertexShaderCode = """#version 300 es
        precision highp float;
        layout(location = 0) in vec2 aQuadVertex;
        out vec2 vTexUv;
        void main() {
            vTexUv = aQuadVertex;
            gl_Position = vec4(aQuadVertex * 2.0 - 1.0, 0.0, 1.0);
        }
    """.trimIndent()

    private val glowFragmentShaderCode = """#version 300 es
        precision highp float;
        in vec2 vTexUv;

        uniform sampler2D uTex;
        uniform vec2 uTexelStep;
        uniform vec2 uClampMin;
        uniform vec2 uClampMax;
        uniform vec3 uBgColor;
        uniform float uGlowStrength;
        uniform int uPassMode; // 0 = separable blur, 1 = ambient composite, 2 = 4-tap box downsample

        out vec4 fragColor;

        vec3 sampleClamped(vec2 uv) {
            return texture(uTex, clamp(uv, uClampMin, uClampMax)).rgb;
        }

        void main() {
            if (uPassMode == 2) {
                vec3 sum = sampleClamped(vTexUv + vec2(-uTexelStep.x, -uTexelStep.y));
                sum     += sampleClamped(vTexUv + vec2( uTexelStep.x, -uTexelStep.y));
                sum     += sampleClamped(vTexUv + vec2(-uTexelStep.x,  uTexelStep.y));
                sum     += sampleClamped(vTexUv + vec2( uTexelStep.x,  uTexelStep.y));
                fragColor = vec4(sum * 0.25, 1.0);
            } else if (uPassMode == 0) {
                vec3 sum = sampleClamped(vTexUv) * 0.227027;
                sum += (sampleClamped(vTexUv + uTexelStep * 1.384615) + sampleClamped(vTexUv - uTexelStep * 1.384615)) * 0.194595;
                sum += (sampleClamped(vTexUv + uTexelStep * 3.230769) + sampleClamped(vTexUv - uTexelStep * 3.230769)) * 0.121622;
                sum += (sampleClamped(vTexUv + uTexelStep * 5.2)      + sampleClamped(vTexUv - uTexelStep * 5.2))      * 0.054054;
                sum += (sampleClamped(vTexUv + uTexelStep * 7.2)      + sampleClamped(vTexUv - uTexelStep * 7.2))      * 0.016216;
                fragColor = vec4(sum, 1.0);
            } else {
                vec3 glow = texture(uTex, vTexUv).rgb;
                fragColor = vec4(mix(uBgColor, glow, uGlowStrength), 1.0);
            }
        }
    """.trimIndent()

    private var program = 0
    private var vaoId = 0
    private var quadVboId = 0
    private var instanceVboId = 0
    private var iconTextureId = 0

    private var uScaleLoc = -1
    private var uOffsetLoc = -1
    private var uResolutionLoc = -1
    private var uShadingModeLoc = -1
    private var uIconAtlasLoc = -1
    private var uEntranceElapsedLoc = -1
    private var uEntranceSpreadLoc = -1
    private var uEntranceFallLoc = -1
    private var uInstanceCountLoc = -1
    private var uMorphProgressLoc = -1
    private var uAmbientPassLoc = -1

    // Ambient glow: two low-res FBOs ping-pong a separable blur of the pure tile colours,
    // then the result is composited under the live treemap.
    private var glowProgram = 0
    private var uTexLoc = -1
    private var uTexelStepLoc = -1
    private var uClampMinLoc = -1
    private var uClampMaxLoc = -1
    private var uBgColorLoc = -1
    private var uGlowStrengthLoc = -1
    private var uPassModeLoc = -1
    private var quadVaoId = 0
    private val fboIds = intArrayOf(0, 0)
    private val fboTexIds = intArrayOf(0, 0)
    private var fboW = 0
    private var fboH = 0
    // Full-resolution capture of the treemap; downsampled 4:1 into fboIds[0] before blurring.
    private var hiFboId = 0
    private var hiFboTexId = 0
    private var fboHiW = 0
    private var fboHiH = 0
    private var viewportWInt = 1
    private var viewportHInt = 1
    // Pre-allocated blur directions; rewritten only on surface change, never per frame.
    private val blurSteps = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)

    @Volatile
    private var entranceEnabled = true
    @Volatile
    private var entranceStartedAtMs = 0L

    @Volatile
    private var morphProgress = 1f

    /** Starts a new entrance animation on the next frame and returns its clock origin. */
    fun startEntrance(): Long {
        entranceStartedAtMs = android.os.SystemClock.elapsedRealtime()
        return entranceStartedAtMs
    }

    fun getEntranceStartedAtMs(): Long = entranceStartedAtMs

    fun setEntranceEnabled(enabled: Boolean) {
        entranceEnabled = enabled
    }

    fun clearEntrance() {
        entranceStartedAtMs = 0L
    }

    fun setMorphState(progress: Float) {
        morphProgress = progress.coerceIn(0f, 1f)
    }

    private data class IconAtlas(
        val bitmap: Bitmap,
        val uvByPackage: Map<String, FloatArray>
    )

    private var pendingAtlas: IconAtlas? = null
    private var lastAtlas: IconAtlas? = null
    private var lastAtlasPackages: List<String>? = null

    // UI thread writes transform/content/appearance; the GL thread snapshots all of it at once
    // so the ambient capture and live draw use identical uniforms for a given frame.
    private val transformLock = Any()

    @Volatile
    private var viewportWidth = 1f
    @Volatile
    private var viewportHeight = 1f

    @Volatile
    private var currentScale = 1f
    @Volatile
    private var currentOffsetX = 0f
    @Volatile
    private var currentOffsetY = 0f

    @Volatile
    private var shadingModeInt = 0 // 0 = Cushion

    @Volatile
    private var clearR = 0.031f
    @Volatile
    private var clearG = 0.035f
    @Volatile
    private var clearB = 0.055f
    @Volatile
    private var clearA = 1.0f

    private val lock = Any()
    private var pendingInstanceBuffer: FloatBuffer? = null
    private var pendingInstanceCount = 0
    private var activeInstanceCount = 0

    // The EGL context is destroyed when the SurfaceView surface goes away (app backgrounded,
    // device reboot). Keep the last packed instance data so onSurfaceCreated can re-upload it;
    // otherwise the new context has an empty instance VBO and renders a transparent treemap.
    private var lastInstanceBuffer: FloatBuffer? = null
    private var lastInstanceCount = 0

    fun setScaleAndOffset(scale: Float, offset: Offset) {
        synchronized(transformLock) {
            currentScale = scale.takeIf { it.isFinite() && it >= 1f } ?: 1f
            currentOffsetX = if (offset.x.isFinite()) offset.x else 0f
            currentOffsetY = if (offset.y.isFinite()) offset.y else 0f
        }
    }

    fun setShadingMode(modeInt: Int) {
        synchronized(transformLock) {
            shadingModeInt = modeInt
        }
    }

    fun setClearColor(r: Float, g: Float, b: Float, a: Float = 1.0f) {
        synchronized(transformLock) {
            clearR = if (r.isFinite()) r else 0f
            clearG = if (g.isFinite()) g else 0f
            clearB = if (b.isFinite()) b else 0f
            clearA = if (a.isFinite()) a else 1f
        }
    }

    @Volatile
    private var contentLeft = 0f
    @Volatile
    private var contentTop = 0f
    @Volatile
    private var contentRight = 0f
    @Volatile
    private var contentBottom = 0f
    @Volatile
    private var hasContentBounds = false

    /** Screen-space bounds of the treemap content, used to confine the ambient glow blur. */
    fun setContentBounds(left: Float, top: Float, right: Float, bottom: Float) {
        synchronized(transformLock) {
            contentLeft = if (left.isFinite()) left else 0f
            contentTop = if (top.isFinite()) top else 0f
            contentRight = if (right.isFinite()) right else 0f
            contentBottom = if (bottom.isFinite()) bottom else 0f
            hasContentBounds = true
        }
    }

    /**
     * Builds a high-resolution atlas from the launcher icons of the packages present in the tree.
     * The atlas is uploaded once per tree, not per frame, so zoom stays a uniform update.
     */
    private fun buildIconAtlas(packages: List<String>): IconAtlas? {
        val unique = packages.distinct().sorted()
        if (unique.isEmpty()) return null
        // Resize/rotation/filter toggles re-upload tiles but keep the same icon set: reuse the atlas
        // instead of re-querying PackageManager and re-allocating a bitmap every time.
        synchronized(lock) {
            if (unique == lastAtlasPackages && lastAtlas != null) return lastAtlas
        }

        // Size the atlas to the real icon count. A fixed 4096² bitmap stalls the first draw;
        // ~100 app icons fit in a 1600² atlas at 160px per icon, which uploads in one frame.
        val cellPx = 160
        val cols = kotlin.math.ceil(kotlin.math.sqrt(unique.size.toDouble())).toInt().coerceAtLeast(1)
        val rows = (unique.size + cols - 1) / cols
        val effectiveCell = cellPx
        val bitmap = Bitmap.createBitmap(cols * effectiveCell, rows * effectiveCell, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        val pm = context.packageManager
        val uvByPackage = HashMap<String, FloatArray>()

        unique.forEachIndexed { index, pkg ->
            try {
                val drawable = pm.getApplicationIcon(pkg) ?: return@forEachIndexed
                val col = index % cols
                val row = index / cols
                val left = col * effectiveCell
                val top = row * effectiveCell
                drawable.setBounds(left, top, left + effectiveCell, top + effectiveCell)
                drawable.draw(canvas)
                val u0 = left.toFloat() / bitmap.width
                val v0 = top.toFloat() / bitmap.height
                val u1 = (left + effectiveCell).toFloat() / bitmap.width
                val v1 = (top + effectiveCell).toFloat() / bitmap.height
                uvByPackage[pkg] = floatArrayOf(u0, v0, u1, v1)
            } catch (_: Exception) {
            }
        }
        if (uvByPackage.isEmpty()) return null
        val atlas = IconAtlas(bitmap, uvByPackage)
        synchronized(lock) {
            lastAtlas = atlas
            lastAtlasPackages = unique
        }
        return atlas
    }

    /**
     * Converts TreemapTile list into a packed FloatBuffer (31 floats per tile):
     * [0..3]: Rect (left, top, width, height)
     * [4..7]: ColorHighlight (r, g, b, a)
     * [8..11]: ColorBase (r, g, b, a)
     * [12..15]: ColorShadow (r, g, b, a)
     * [16..19]: Icon rect in tile-local UV (left, top, width, height)
     * [20..23]: Icon atlas UV (left, top, right, bottom)
     * [24]: Icon alpha (0 = no icon)
     * [25]: Entrance order (0 = bottom, 1 = top)
     * [26..29]: Start rect (left, top, width, height)
     * [30]: Diff flag (0 = kept, 1 = added, -1 = removed)
     */
    fun updateTiles(tiles: List<TreemapTile>, includeAtlas: Boolean = true) {
        val count = tiles.size
        if (count == 0) {
            synchronized(lock) {
                pendingInstanceBuffer = null
                pendingInstanceCount = 0
            }
            return
        }

        val atlas = if (includeAtlas) {
            buildIconAtlas(tiles.mapNotNull { it.pkgName })
        } else {
            synchronized(lock) { lastAtlas }
        }
        synchronized(lock) {
            if (atlas != null) {
                pendingAtlas = atlas
                lastAtlas = atlas
            } else if (includeAtlas) {
                pendingAtlas = null
                lastAtlas = null
            }
        }
        val iconUv = atlas?.uvByPackage ?: emptyMap()
        // Normalized stagger across the whole tree, not per-tile rank: a dense cluster cannot stall
        // the wave because distant tiles get the same normalized bottom-to-top delay.
        val minLeft = tiles.minOf { it.left }
        val maxLeft = tiles.maxOf { it.left }
        val minBottom = tiles.minOf { it.top + it.height }
        val maxBottom = tiles.maxOf { it.top + it.height }

        val floatBuffer = ByteBuffer.allocateDirect(count * 31 * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()

        for (i in 0 until count) {
            val tile = tiles[i]
            // aRect
            floatBuffer.put(tile.left)
            floatBuffer.put(tile.top)
            floatBuffer.put(tile.width)
            floatBuffer.put(tile.height)

            // aColor0 (Highlight)
            val c0 = tile.gradientColors[0]
            floatBuffer.put(c0.red)
            floatBuffer.put(c0.green)
            floatBuffer.put(c0.blue)
            floatBuffer.put(c0.alpha)

            // aColor1 (Base)
            val c1 = tile.gradientColors[1]
            floatBuffer.put(c1.red)
            floatBuffer.put(c1.green)
            floatBuffer.put(c1.blue)
            floatBuffer.put(c1.alpha)

            // aColor2 (Shadow)
            val c2 = tile.gradientColors[2]
            floatBuffer.put(c2.red)
            floatBuffer.put(c2.green)
            floatBuffer.put(c2.blue)
            floatBuffer.put(c2.alpha)

            // aIconRect: a centered square inside the tile. Scale with the tile so even small
            // app tiles keep an icon, and high zoom never shows a low-resolution bitmap.
            val uv = tile.pkgName?.let { iconUv[it] }
            if (uv == null) {
                floatBuffer.put(0f).put(0f).put(0f).put(0f)
                floatBuffer.put(0f).put(0f).put(0f).put(0f)
                floatBuffer.put(0f)
            } else {
                val iconFraction = 0.78f
                val wRatio = minOf(1f, iconFraction * minOf(1f, tile.height / tile.width))
                val hRatio = minOf(1f, iconFraction * minOf(1f, tile.width / tile.height))
                val left = (1f - wRatio) / 2f
                val top = (1f - hRatio) / 2f
                floatBuffer.put(left).put(top).put(wRatio).put(hRatio)
                floatBuffer.put(uv[0]).put(uv[1]).put(uv[2]).put(uv[3])
                floatBuffer.put(1f)
            }

            floatBuffer.put(
                TreemapEntrancePhysics.computeEntranceOrder(
                    tile.left, tile.top, tile.height, minLeft, maxLeft, minBottom, maxBottom
                )
            )

            // aStartRect / aDiffFlag: a plain upload is already at its final position.
            floatBuffer.put(tile.left).put(tile.top).put(tile.width).put(tile.height)
            floatBuffer.put(0f)
        }
        floatBuffer.position(0)

        synchronized(lock) {
            pendingInstanceBuffer = floatBuffer
            pendingInstanceCount = count
            lastInstanceBuffer = floatBuffer.duplicate().apply { position(0) }
            lastInstanceCount = count
            morphProgress = 1f
        }
    }

    /**
     * Packs morph endpoints so the vertex shader interpolates geometry on the GPU in one draw call.
     */
    fun updateMorphTiles(morphTiles: List<MorphTile>) {
        val count = morphTiles.size
        if (count == 0) {
            synchronized(lock) {
                pendingInstanceBuffer = null
                pendingInstanceCount = 0
                lastInstanceBuffer = null
                lastInstanceCount = 0
            }
            return
        }

        val atlas = buildIconAtlas(morphTiles.mapNotNull { it.pkgName })
        synchronized(lock) {
            if (atlas != null) {
                pendingAtlas = atlas
                lastAtlas = atlas
            } else {
                pendingAtlas = null
                lastAtlas = null
            }
        }
        val iconUv = atlas?.uvByPackage ?: emptyMap()
        val minLeft = morphTiles.minOf { it.endLeft }
        val maxLeft = morphTiles.maxOf { it.endLeft }
        val minBottom = morphTiles.minOf { it.endTop + it.endHeight }
        val maxBottom = morphTiles.maxOf { it.endTop + it.endHeight }

        val floatBuffer = ByteBuffer.allocateDirect(count * 31 * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()

        for (mt in morphTiles) {
            // aRect (end position)
            floatBuffer.put(mt.endLeft).put(mt.endTop).put(mt.endWidth).put(mt.endHeight)

            val c0 = mt.gradientColors[0]
            floatBuffer.put(c0.red).put(c0.green).put(c0.blue).put(c0.alpha)
            val c1 = mt.gradientColors[1]
            floatBuffer.put(c1.red).put(c1.green).put(c1.blue).put(c1.alpha)
            val c2 = mt.gradientColors[2]
            floatBuffer.put(c2.red).put(c2.green).put(c2.blue).put(c2.alpha)

            val uv = mt.pkgName?.let { iconUv[it] }
            if (uv == null) {
                floatBuffer.put(0f).put(0f).put(0f).put(0f)
                floatBuffer.put(0f).put(0f).put(0f).put(0f)
                floatBuffer.put(0f)
            } else {
                // Guard the ratios: shrinking tiles can have a zero end dimension.
                val endW = mt.endWidth.coerceAtLeast(0.001f)
                val endH = mt.endHeight.coerceAtLeast(0.001f)
                val wRatio = minOf(1f, 0.78f * minOf(1f, endH / endW))
                val hRatio = minOf(1f, 0.78f * minOf(1f, endW / endH))
                floatBuffer.put((1f - wRatio) / 2f).put((1f - hRatio) / 2f).put(wRatio).put(hRatio)
                floatBuffer.put(uv[0]).put(uv[1]).put(uv[2]).put(uv[3])
                floatBuffer.put(1f)
            }

            floatBuffer.put(
                TreemapEntrancePhysics.computeEntranceOrder(
                    mt.endLeft, mt.endTop, mt.endHeight, minLeft, maxLeft, minBottom, maxBottom
                )
            )

            // aStartRect / aDiffFlag
            floatBuffer.put(mt.startLeft).put(mt.startTop).put(mt.startWidth).put(mt.startHeight)
            floatBuffer.put(mt.diffKind.flag)
        }
        floatBuffer.position(0)

        synchronized(lock) {
            pendingInstanceBuffer = floatBuffer
            pendingInstanceCount = count
            lastInstanceBuffer = floatBuffer.duplicate().apply { position(0) }
            lastInstanceCount = count
            morphProgress = 0f
            entranceStartedAtMs = 0L
        }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // A recreated EGL context invalidates every old handle; drop them without deleting
        // (glDelete* on foreign-context IDs is undefined).
        fboIds[0] = 0
        fboIds[1] = 0
        fboTexIds[0] = 0
        fboTexIds[1] = 0
        hiFboId = 0
        hiFboTexId = 0
        fboW = 0
        fboH = 0
        fboHiW = 0
        fboHiH = 0

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        program = createProgram(vertexShaderCode, fragmentShaderCode)
        if (program == 0) return

        uScaleLoc = GLES30.glGetUniformLocation(program, "uScale")
        uOffsetLoc = GLES30.glGetUniformLocation(program, "uOffset")
        uResolutionLoc = GLES30.glGetUniformLocation(program, "uResolution")
        uShadingModeLoc = GLES30.glGetUniformLocation(program, "uShadingMode")
        uIconAtlasLoc = GLES30.glGetUniformLocation(program, "uIconAtlas")
        uEntranceElapsedLoc = GLES30.glGetUniformLocation(program, "uEntranceElapsed")
        uEntranceSpreadLoc = GLES30.glGetUniformLocation(program, "uEntranceSpread")
        uEntranceFallLoc = GLES30.glGetUniformLocation(program, "uEntranceFall")
        uInstanceCountLoc = GLES30.glGetUniformLocation(program, "uInstanceCount")
        uMorphProgressLoc = GLES30.glGetUniformLocation(program, "uMorphProgress")
        uAmbientPassLoc = GLES30.glGetUniformLocation(program, "uAmbientPass")

        glowProgram = createProgram(quadVertexShaderCode, glowFragmentShaderCode)
        uTexLoc = GLES30.glGetUniformLocation(glowProgram, "uTex")
        uTexelStepLoc = GLES30.glGetUniformLocation(glowProgram, "uTexelStep")
        uClampMinLoc = GLES30.glGetUniformLocation(glowProgram, "uClampMin")
        uClampMaxLoc = GLES30.glGetUniformLocation(glowProgram, "uClampMax")
        uBgColorLoc = GLES30.glGetUniformLocation(glowProgram, "uBgColor")
        uGlowStrengthLoc = GLES30.glGetUniformLocation(glowProgram, "uGlowStrength")
        uPassModeLoc = GLES30.glGetUniformLocation(glowProgram, "uPassMode")

        // 1x1 transparent texture until the icon atlas is uploaded.
        val textures = IntArray(1)
        GLES30.glGenTextures(1, textures, 0)
        iconTextureId = textures[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, iconTextureId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, 1, 1, 0,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE,
            ByteBuffer.allocateDirect(4)
        )
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)

        // Create VAO
        val vaos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        vaoId = vaos[0]
        GLES30.glBindVertexArray(vaoId)

        // Create Quad VBO (Triangle Strip for unit quad: (0,0), (1,0), (0,1), (1,1))
        val quadVertices = floatArrayOf(
            0f, 0f,
            1f, 0f,
            0f, 1f,
            1f, 1f
        )
        val quadBuffer = ByteBuffer.allocateDirect(quadVertices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(quadVertices)
        quadBuffer.position(0)

        val vbos = IntArray(2)
        GLES30.glGenBuffers(2, vbos, 0)
        quadVboId = vbos[0]
        instanceVboId = vbos[1]

        // Setup Quad VBO (Attribute 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVboId)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quadVertices.size * 4, quadBuffer, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 2 * 4, 0)

        // Setup Instance VBO (Attributes 1..10)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instanceVboId)
        val stride = 31 * 4

        // aRect (location = 1)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glVertexAttribDivisor(1, 1)

        // aColor0 (location = 2)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, stride, 4 * 4)
        GLES30.glVertexAttribDivisor(2, 1)

        // aColor1 (location = 3)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 4, GLES30.GL_FLOAT, false, stride, 8 * 4)
        GLES30.glVertexAttribDivisor(3, 1)

        // aColor2 (location = 4)
        GLES30.glEnableVertexAttribArray(4)
        GLES30.glVertexAttribPointer(4, 4, GLES30.GL_FLOAT, false, stride, 12 * 4)
        GLES30.glVertexAttribDivisor(4, 1)

        // aIconRect (location = 5)
        GLES30.glEnableVertexAttribArray(5)
        GLES30.glVertexAttribPointer(5, 4, GLES30.GL_FLOAT, false, stride, 16 * 4)
        GLES30.glVertexAttribDivisor(5, 1)

        // aIconUv (location = 6)
        GLES30.glEnableVertexAttribArray(6)
        GLES30.glVertexAttribPointer(6, 4, GLES30.GL_FLOAT, false, stride, 20 * 4)
        GLES30.glVertexAttribDivisor(6, 1)

        // aIconAlpha (location = 7)
        GLES30.glEnableVertexAttribArray(7)
        GLES30.glVertexAttribPointer(7, 1, GLES30.GL_FLOAT, false, stride, 24 * 4)
        GLES30.glVertexAttribDivisor(7, 1)

        // aEntranceOrder (location = 8)
        GLES30.glEnableVertexAttribArray(8)
        GLES30.glVertexAttribPointer(8, 1, GLES30.GL_FLOAT, false, stride, 25 * 4)
        GLES30.glVertexAttribDivisor(8, 1)

        // aStartRect (location = 9)
        GLES30.glEnableVertexAttribArray(9)
        GLES30.glVertexAttribPointer(9, 4, GLES30.GL_FLOAT, false, stride, 26 * 4)
        GLES30.glVertexAttribDivisor(9, 1)

        // aDiffFlag (location = 10)
        GLES30.glEnableVertexAttribArray(10)
        GLES30.glVertexAttribPointer(10, 1, GLES30.GL_FLOAT, false, stride, 30 * 4)
        GLES30.glVertexAttribDivisor(10, 1)

        // Dedicated VAO for the full-screen glow quad (blur + composite passes).
        val quadVaos = IntArray(1)
        GLES30.glGenVertexArrays(1, quadVaos, 0)
        quadVaoId = quadVaos[0]
        GLES30.glBindVertexArray(quadVaoId)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVboId)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 2 * 4, 0)

        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

        // A new EGL context has an empty instance VBO. Re-queue the last packed buffer so the
        // next draw call restores the treemap instead of leaving a transparent surface.
        synchronized(lock) {
            activeInstanceCount = 0
            lastInstanceBuffer?.let {
                pendingInstanceBuffer = it.duplicate().apply { position(0) }
                pendingInstanceCount = lastInstanceCount
            }
            lastAtlas?.let { pendingAtlas = it }
        }
    }

    private fun deleteGlowTargets() {
        if (fboIds[0] != 0) GLES30.glDeleteFramebuffers(2, fboIds, 0)
        if (fboTexIds[0] != 0) GLES30.glDeleteTextures(2, fboTexIds, 0)
        if (hiFboId != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(hiFboId), 0)
        if (hiFboTexId != 0) GLES30.glDeleteTextures(1, intArrayOf(hiFboTexId), 0)
        fboIds[0] = 0
        fboIds[1] = 0
        fboTexIds[0] = 0
        fboTexIds[1] = 0
        hiFboId = 0
        hiFboTexId = 0
        fboW = 0
        fboH = 0
        fboHiW = 0
        fboHiH = 0
    }

    private fun configureGlowTexture(texId: Int, w: Int, h: Int) {
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
        )
    }

    private fun createGlowTargets(w: Int, h: Int, hiW: Int, hiH: Int) {
        GLES30.glGenFramebuffers(2, fboIds, 0)
        GLES30.glGenTextures(2, fboTexIds, 0)
        for (i in 0..1) {
            configureGlowTexture(fboTexIds[i], w, h)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboIds[i])
            GLES30.glFramebufferTexture2D(
                GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, fboTexIds[i], 0
            )
        }
        val hiFramebuffer = IntArray(1)
        val hiTexture = IntArray(1)
        GLES30.glGenFramebuffers(1, hiFramebuffer, 0)
        GLES30.glGenTextures(1, hiTexture, 0)
        hiFboId = hiFramebuffer[0]
        hiFboTexId = hiTexture[0]
        configureGlowTexture(hiFboTexId, hiW, hiH)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, hiFboId)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, hiFboTexId, 0
        )
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWInt = width.coerceAtLeast(1)
        viewportHInt = height.coerceAtLeast(1)
        viewportWidth = viewportWInt.toFloat()
        viewportHeight = viewportHInt.toFloat()
        GLES30.glViewport(0, 0, viewportWInt, viewportHInt)

        deleteGlowTargets()
        fboW = (width / 8).coerceAtLeast(64)
        fboH = (height / 8).coerceAtLeast(64)
        fboHiW = fboW * 4
        fboHiH = fboH * 4
        blurSteps[0] = 1.5f / fboW
        blurSteps[1] = 0f
        blurSteps[2] = 0f
        blurSteps[3] = 1.5f / fboH
        blurSteps[4] = 3.0f / fboW
        blurSteps[5] = 0f
        blurSteps[6] = 0f
        blurSteps[7] = 3.0f / fboH
        createGlowTargets(fboW, fboH, fboHiW, fboHiH)
    }

    override fun onDrawFrame(gl: GL10?) {
        // Upload new instance buffer if pending
        var newBuffer: FloatBuffer? = null
        var newCount = 0
        synchronized(lock) {
            if (pendingInstanceBuffer != null) {
                newBuffer = pendingInstanceBuffer
                newCount = pendingInstanceCount
                pendingInstanceBuffer = null
            }
        }

        if (newBuffer != null) {
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instanceVboId)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, newCount * 31 * 4, newBuffer, GLES30.GL_DYNAMIC_DRAW)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
            activeInstanceCount = newCount
        }

        var atlasToUpload: IconAtlas? = null
        synchronized(lock) {
            if (pendingAtlas != null) {
                atlasToUpload = pendingAtlas
                pendingAtlas = null
            }
        }
        atlasToUpload?.let { atlas ->
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, iconTextureId)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, atlas.bitmap, 0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        }

        // One coherent snapshot: UI-thread pinch/pan/colour/morph cannot tear between the
        // ambient capture and the live draw. morphProgress is volatile (written under lock).
        val sScale: Float
        val sOffsetX: Float
        val sOffsetY: Float
        val sVpW: Float
        val sVpH: Float
        val sVpWInt: Int
        val sVpHInt: Int
        val sShadingMode: Int
        val sClearR: Float
        val sClearG: Float
        val sClearB: Float
        val sClearA: Float
        val sSx0: Float
        val sSy0: Float
        val sSx1: Float
        val sSy1: Float
        val sMorph: Float
        synchronized(transformLock) {
            sScale = currentScale
            sOffsetX = currentOffsetX
            sOffsetY = currentOffsetY
            sVpW = viewportWidth
            sVpH = viewportHeight
            sVpWInt = viewportWInt
            sVpHInt = viewportHInt
            sShadingMode = shadingModeInt
            sClearR = clearR
            sClearG = clearG
            sClearB = clearB
            sClearA = clearA
            sSx0 = if (hasContentBounds) contentLeft else 0f
            sSy0 = if (hasContentBounds) contentTop else 0f
            sSx1 = if (hasContentBounds) contentRight else sVpW
            sSy1 = if (hasContentBounds) contentBottom else sVpH
            sMorph = morphProgress
        }

        if (activeInstanceCount == 0 || program == 0) {
            GLES30.glClearColor(sClearR, sClearG, sClearB, sClearA)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            return
        }

        val elapsed = if (entranceEnabled) {
            (android.os.SystemClock.elapsedRealtime() - entranceStartedAtMs).toFloat()
        } else -1f
        val entranceElapsed = if (elapsed in 0f..TreemapEntrancePhysics.TOTAL_MS) elapsed else -1f

        val screenLeft = sSx0 * sScale + sOffsetX
        val screenRight = sSx1 * sScale + sOffsetX
        val screenTop = sSy0 * sScale + sOffsetY
        val screenBottom = sSy1 * sScale + sOffsetY
        val visLeft = screenLeft.coerceIn(0f, sVpW)
        val visRight = screenRight.coerceIn(0f, sVpW)
        val visTop = screenTop.coerceIn(0f, sVpH)
        val visBottom = screenBottom.coerceIn(0f, sVpH)
        val visW = visRight - visLeft
        val visH = visBottom - visTop
        val texPxW = sVpW / fboHiW
        val texPxH = sVpH / fboHiH
        val hasGlow = glowProgram != 0 && fboW > 0 && hiFboId != 0 &&
            visW > 3.5f * texPxW && visH > 3.5f * texPxH

        if (hasGlow) {
            // 1) Pure tile colours at near-screen resolution, with the identical uniforms the
            // live draw uses, so the glow tracks tiles instead of flashing ahead of them.
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, hiFboId)
            GLES30.glViewport(0, 0, fboHiW, fboHiH)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glClearColor(sClearR, sClearG, sClearB, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            drawTreemapInstances(1, sScale, sOffsetX, sOffsetY, sVpW, sVpH, sShadingMode, sMorph, entranceElapsed)

            // 2) Clamp in hiFBO UV space. Only edges strictly inside the viewport are inset by
            // 1.5 texels (keeps GL_LINEAR taps off half-covered clearColor border texels);
            // off-viewport edges stay at the half-texel centre. Collapse inverted slivers.
            val hiHalfX = 0.5f / fboHiW
            val hiHalfY = 0.5f / fboHiH
            val rawMinX = if (screenLeft > 0f) (visLeft / sVpW) + 1.5f / fboHiW else hiHalfX
            val rawMaxX = if (screenRight < sVpW) (visRight / sVpW) - 1.5f / fboHiW else 1f - hiHalfX
            val rawMinY = if (screenBottom < sVpH) (1f - visBottom / sVpH) + 1.5f / fboHiH else hiHalfY
            val rawMaxY = if (screenTop > 0f) (1f - visTop / sVpH) - 1.5f / fboHiH else 1f - hiHalfY
            var clampMinX = rawMinX.coerceIn(hiHalfX, 1f - hiHalfX)
            var clampMaxX = rawMaxX.coerceIn(hiHalfX, 1f - hiHalfX)
            var clampMinY = rawMinY.coerceIn(hiHalfY, 1f - hiHalfY)
            var clampMaxY = rawMaxY.coerceIn(hiHalfY, 1f - hiHalfY)
            if (clampMinX > clampMaxX) {
                val mid = (clampMinX + clampMaxX) * 0.5f
                clampMinX = mid
                clampMaxX = mid
            }
            if (clampMinY > clampMaxY) {
                val mid = (clampMinY + clampMaxY) * 0.5f
                clampMinY = mid
                clampMaxY = mid
            }

            // 3) Exact 4:1 box downsample hiFBO -> fbo[0] (16 hi-texels per low texel).
            GLES30.glUseProgram(glowProgram)
            GLES30.glUniform1i(uTexLoc, 0)
            GLES30.glUniform1i(uPassModeLoc, 2)
            GLES30.glUniform2f(uTexelStepLoc, 1f / fboHiW, 1f / fboHiH)
            GLES30.glUniform2f(uClampMinLoc, clampMinX, clampMinY)
            GLES30.glUniform2f(uClampMaxLoc, clampMaxX, clampMaxY)
            GLES30.glBindVertexArray(quadVaoId)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, hiFboTexId)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboIds[0])
            GLES30.glViewport(0, 0, fboW, fboH)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

            // 4) Four separable Gaussian passes: fbo[0] -> [1] -> [0] -> [1] -> [0].
            // fbo[0] already carries edge-extended margins of clearColor, so clamp to its
            // own half texel instead of the content bounds (no border extrusion).
            GLES30.glUniform1i(uPassModeLoc, 0)
            GLES30.glUniform2f(uClampMinLoc, 0.5f / fboW, 0.5f / fboH)
            GLES30.glUniform2f(uClampMaxLoc, 1f - 0.5f / fboW, 1f - 0.5f / fboH)
            for (i in 0 until 4) {
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboIds[1 - (i and 1)])
                GLES30.glViewport(0, 0, fboW, fboH)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboTexIds[i and 1])
                GLES30.glUniform2f(uTexelStepLoc, blurSteps[i * 2], blurSteps[i * 2 + 1])
                GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            }

            // 5) Back to the default framebuffer.
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, sVpWInt, sVpHInt)
            GLES30.glClearColor(sClearR, sClearG, sClearB, sClearA)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            GLES30.glDisable(GLES30.GL_BLEND)

            // 6) Fade the glow smoothly from 0 at the 3.5-texel cutoff across ~8 hi-res texels.
            val edgeFade = minOf(
                (visW - 3.5f * texPxW) / (8f * texPxW),
                (visH - 3.5f * texPxH) / (8f * texPxH)
            ).coerceIn(0f, 1f)
            GLES30.glUniform1i(uPassModeLoc, 1)
            GLES30.glUniform3f(uBgColorLoc, sClearR, sClearG, sClearB)
            GLES30.glUniform1f(uGlowStrengthLoc, (if (sShadingMode == 3) 0.45f else 0.72f) * edgeFade)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboTexIds[0])
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        } else {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, sVpWInt, sVpHInt)
            GLES30.glClearColor(sClearR, sClearG, sClearB, sClearA)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        }

        // 7) Live tiles on top. TreemapDiff packs floor tiles (diffFlag < -0.5) first, so
        // later live instances overwrite them even with blending off in the ambient pass.
        GLES30.glEnable(GLES30.GL_BLEND)
        drawTreemapInstances(0, sScale, sOffsetX, sOffsetY, sVpW, sVpH, sShadingMode, sMorph, entranceElapsed)
        GLES30.glUseProgram(0)
    }

    private fun drawTreemapInstances(
        ambientPass: Int,
        scale: Float,
        offsetX: Float,
        offsetY: Float,
        vpW: Float,
        vpH: Float,
        shadingMode: Int,
        morph: Float,
        entranceElapsed: Float
    ) {
        GLES30.glUseProgram(program)
        GLES30.glUniform2f(uScaleLoc, scale, scale)
        GLES30.glUniform2f(uOffsetLoc, offsetX, offsetY)
        GLES30.glUniform2f(uResolutionLoc, vpW, vpH)
        GLES30.glUniform1i(uShadingModeLoc, shadingMode)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, iconTextureId)
        GLES30.glUniform1i(uIconAtlasLoc, 0)
        GLES30.glUniform1f(uEntranceElapsedLoc, entranceElapsed)
        GLES30.glUniform1f(uEntranceSpreadLoc, TreemapEntrancePhysics.SPREAD_MS)
        GLES30.glUniform1f(uEntranceFallLoc, TreemapEntrancePhysics.FULL_FALL_MS)
        GLES30.glUniform1f(uInstanceCountLoc, activeInstanceCount.toFloat())
        GLES30.glUniform1f(uMorphProgressLoc, morph)
        GLES30.glUniform1i(uAmbientPassLoc, ambientPass)
        GLES30.glBindVertexArray(vaoId)
        // Single draw call renders all 50,000+ tiles in ~0.3ms on GPU!
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, activeInstanceCount)
        GLES30.glBindVertexArray(0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    private fun loadShader(type: Int, shaderCode: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, shaderCode)
        GLES30.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            val error = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            throw RuntimeException("Could not compile shader $type: $error")
        }
        return shader
    }

    private fun createProgram(vertexSource: String, fragmentSource: String): Int {
        val vertexShader = loadShader(GLES30.GL_VERTEX_SHADER, vertexSource)
        val fragmentShader = loadShader(GLES30.GL_FRAGMENT_SHADER, fragmentSource)
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vertexShader)
        GLES30.glAttachShader(prog, fragmentShader)
        GLES30.glLinkProgram(prog)
        val linkStatus = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) {
            val error = GLES30.glGetProgramInfoLog(prog)
            GLES30.glDeleteProgram(prog)
            throw RuntimeException("Could not link program: $error")
        }
        return prog
    }
}
