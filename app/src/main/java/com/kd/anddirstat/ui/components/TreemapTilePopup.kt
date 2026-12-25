package com.kd.anddirstat.ui.components

import android.app.usage.StorageStatsManager
import android.os.Process
import android.os.storage.StorageManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.kd.anddirstat.cleanup.StagedQueueItem
import com.kd.anddirstat.model.CompactNode
import com.kd.anddirstat.tabular
import com.kd.anddirstat.util.AppNotifier
import com.kd.anddirstat.util.FavoritesManager
import com.kd.anddirstat.util.FileUtils
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Floating Treemap Tile Detail Popup.
 *
 * - Opens from and dismisses smoothly back into the tapped tile bounds.
 * - Matches the tile's accent color with a cushion-style gradient, soft shadow, and zero border.
 * - Adapts text and icon colors cleanly via WCAG relative luminance.
 * - Supports live updates when long-pressing and gliding across tiles.
 * - Shows a compact, divider-free App / Data / Cache / Total table for applications.
 * - Icons have no background fill; view-only (no selection mode); outside-arrow opens File Explorer.
 */
@Composable
fun TreemapTilePopup(
    node: CompactNode,
    path: String,
    tileRect: Rect?,
    tileColor: Color?,
    touchOffset: Offset,
    visible: Boolean,
    onDismiss: () -> Unit,
    stagedQueue: Map<CompactNode, StagedQueueItem> = emptyMap(),
    onToggleStaged: ((CompactNode, String, Long, Boolean, String?) -> Unit)? = null,
    onOpenFile: ((File) -> Unit)? = null,
    onOpenApp: ((String) -> Unit)? = null,
    onOpenAppInfo: ((String) -> Unit)? = null,
    onUninstallApp: ((String) -> Unit)? = null,
    onNavigateToExplorer: ((String) -> Unit)? = null,
    onRequestDelete: () -> Unit,
    onToggleStar: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    val isApp = remember(node, path) {
        FileUtils.extractPackageName(node, path, context) != null ||
            node.children?.any { it.name.startsWith("App Code") } == true
    }
    val pkgName = remember(node, path) { FileUtils.extractPackageName(node, path, context) }
    val isFreeSpace = node.name.equals("[free space]", ignoreCase = true) || node.name.equals("free space", ignoreCase = true)
    val isSystemOS = node.name.equals("[system & os]", ignoreCase = true) || node.name.equals("system & os", ignoreCase = true)
    val isSpecial = isFreeSpace || isSystemOS
    var isStarred by remember(path) { mutableStateOf(FavoritesManager.isStarred(context, path)) }

    val appBreakdown = remember(node, pkgName, isApp) {
        if (isApp && pkgName != null) {
            var code = node.children?.firstOrNull { it.name.startsWith("App Code") }?.size ?: 0L
            var data = node.children?.firstOrNull { it.name == "Data" }?.size ?: 0L
            var cache = node.children?.firstOrNull { it.name == "Cache" }?.size ?: 0L

            if (code == 0L && data == 0L && cache == 0L) {
                try {
                    val ssm = context.getSystemService(StorageStatsManager::class.java)
                    val stats = ssm?.queryStatsForPackage(StorageManager.UUID_DEFAULT, pkgName, Process.myUserHandle())
                    if (stats != null) {
                        code = stats.appBytes
                        cache = stats.cacheBytes
                        data = maxOf(0L, stats.dataBytes - cache)
                    }
                } catch (_: Exception) {}
            }
            if (code == 0L && data == 0L && cache == 0L) {
                code = node.size
            }
            Triple(code, data, cache)
        } else null
    }

    val folderName = remember(path) {
        val trimmed = path.trimEnd('/')
        val parts = trimmed.split('/')
        if (parts.size > 1) parts[parts.size - 2] else "Storage"
    }
    val symbolName = remember(node, isApp) { FileUtils.getNodeSymbolName(node, isApp) }

    // Screen metrics
    val configuration = LocalConfiguration.current
    val screenWidthPx = with(density) { configuration.screenWidthDp.dp.toPx() }
    val screenHeightPx = with(density) { configuration.screenHeightDp.dp.toPx() }

    val targetWidthPx = with(density) { 300.dp.toPx().coerceAtMost(screenWidthPx - 32.dp.toPx()) }
    val targetHeightPx = with(density) { (if (isApp) 224.dp else 164.dp).toPx() }
    val safeMarginPx = with(density) { 16.dp.toPx() }

    val clickPos = if (tileRect != null) {
        Offset(tileRect.center.x, tileRect.center.y)
    } else {
        touchOffset
    }

    val targetLeftPx = (clickPos.x - targetWidthPx / 2f).coerceIn(
        safeMarginPx,
        (screenWidthPx - targetWidthPx - safeMarginPx).coerceAtLeast(safeMarginPx)
    )
    val targetTopPx = if (clickPos.y > screenHeightPx * 0.55f) {
        (clickPos.y - targetHeightPx - safeMarginPx).coerceIn(
            safeMarginPx + 40f,
            (screenHeightPx - targetHeightPx - safeMarginPx - 60f).coerceAtLeast(safeMarginPx)
        )
    } else {
        (clickPos.y + safeMarginPx).coerceIn(
            safeMarginPx + 40f,
            (screenHeightPx - targetHeightPx - safeMarginPx - 60f).coerceAtLeast(safeMarginPx)
        )
    }

    val startRect = tileRect ?: Rect(
        clickPos.x - 24f,
        clickPos.y - 24f,
        clickPos.x + 24f,
        clickPos.y + 24f
    )
    val targetRect = Rect(targetLeftPx, targetTopPx, targetLeftPx + targetWidthPx, targetTopPx + targetHeightPx)

    // Keep animation state unkeyed across node switches so long-press gliding morphs smoothly
    val progress = remember { Animatable(0f) }
    var isDismissing by remember { mutableStateOf(false) }

    val swipeOffsetX = remember { Animatable(0f) }
    val swipeOffsetY = remember { Animatable(0f) }
    val dismissThreshold = with(density) { 56.dp.toPx() }

    fun triggerDismiss() {
        if (isDismissing) return
        isDismissing = true
        scope.launch {
            launch { swipeOffsetX.animateTo(0f, spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMedium)) }
            launch { swipeOffsetY.animateTo(0f, spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMedium)) }
            progress.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = 0.88f,
                    stiffness = Spring.StiffnessMedium
                )
            )
            onDismiss()
        }
    }

    LaunchedEffect(visible) {
        if (visible) {
            isDismissing = false
            swipeOffsetX.snapTo(0f)
            swipeOffsetY.snapTo(0f)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.84f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        } else if (!isDismissing) {
            triggerDismiss()
        }
    }

    if (progress.value <= 0.001f && !visible) return

    val p = progress.value
    val curLeft = startRect.left + (targetRect.left - startRect.left) * p
    val curTop = startRect.top + (targetRect.top - startRect.top) * p
    val curWidth = startRect.width + (targetRect.width - startRect.width) * p
    val curHeight = startRect.height + (targetRect.height - startRect.height) * p

    val curCorner = lerp(4.dp, 24.dp, p)
    val curElevation = lerp(0.dp, 16.dp, p)

    // Smooth tile-matched cushion gradient background (no border, soft shadow)
    val baseAccent by animateColorAsState(
        targetValue = tileColor ?: Color(0xFF2C3E50),
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "popupTileAccent"
    )
    val highlightColor = lerp(baseAccent, Color.White, 0.22f)
    val shadeColor = lerp(baseAccent, Color.Black, 0.26f)
    val cushionBrush = remember(highlightColor, baseAccent, shadeColor) {
        Brush.linearGradient(
            colors = listOf(highlightColor, baseAccent, shadeColor),
            start = Offset.Zero,
            end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
        )
    }

    // WCAG relative luminance for reliable adaptive contrast on any tile color
    val isLight = remember(baseAccent) { relativeLuminance(baseAccent) > 0.34f }
    val contentColor = if (isLight) Color(0xFF111318) else Color(0xFFFFFFFF)
    val contentVariantColor = if (isLight) Color(0xFF111318).copy(alpha = 0.72f) else Color(0xFFFFFFFF).copy(alpha = 0.80f)
    val deleteColor = MaterialTheme.colorScheme.error
    val starActiveColor = if (isLight) Color(0xFF8A5A00) else Color(0xFFFFDF73)

    val contentAlpha = if (isDismissing || !visible) {
        ((p - 0.62f) / 0.38f).coerceIn(0f, 1f)
    } else {
        ((p - 0.26f) / 0.74f).coerceIn(0f, 1f)
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Transparent dismiss backdrop
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    triggerDismiss()
                }
        )

        // Morphing Cushion-Gradient Card (shadow, no border)
        Surface(
            shape = RoundedCornerShape(curCorner),
            color = Color.Transparent,
            tonalElevation = 0.dp,
            shadowElevation = curElevation,
            border = null,
            modifier = Modifier
                .offset {
                    IntOffset(
                        (curLeft + swipeOffsetX.value).roundToInt(),
                        (curTop + swipeOffsetY.value).roundToInt()
                    )
                }
                .size(
                    width = with(density) { curWidth.toDp() },
                    height = with(density) { curHeight.toDp() }
                )
                .graphicsLayer {
                    val dist = sqrt(swipeOffsetX.value * swipeOffsetX.value + swipeOffsetY.value * swipeOffsetY.value)
                    alpha = (1f - dist / (dismissThreshold * 3.5f)).coerceIn(0.35f, 1f)
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragEnd = {
                            if (isDismissing) return@detectDragGestures
                            val dist = sqrt(swipeOffsetX.value * swipeOffsetX.value + swipeOffsetY.value * swipeOffsetY.value)
                            if (dist > dismissThreshold) {
                                triggerDismiss()
                            } else {
                                scope.launch {
                                    launch { swipeOffsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMedium)) }
                                    swipeOffsetY.animateTo(0f, spring(stiffness = Spring.StiffnessMedium))
                                }
                            }
                        },
                        onDragCancel = {
                            if (isDismissing) return@detectDragGestures
                            scope.launch {
                                launch { swipeOffsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMedium)) }
                                swipeOffsetY.animateTo(0f, spring(stiffness = Spring.StiffnessMedium))
                            }
                        }
                    ) { change, dragAmount ->
                        if (isDismissing) return@detectDragGestures
                        change.consume()
                        scope.launch {
                            swipeOffsetX.snapTo(swipeOffsetX.value + dragAmount.x)
                            swipeOffsetY.snapTo(swipeOffsetY.value + dragAmount.y)
                        }
                    }
                }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(cushionBrush)
            ) {
                if (contentAlpha > 0.01f) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = contentAlpha }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Top Header Row (no BG fills on icons)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f, fill = false)
                            ) {
                                if (isApp && pkgName != null) {
                                    AppIconView(
                                        packageName = pkgName,
                                        contentDescription = node.name,
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                    )
                                } else {
                                    MaterialSymbol(
                                        name = symbolName,
                                        active = true,
                                        size = 22.dp,
                                        tint = contentColor
                                    )
                                }

                                val typeLabel = if (isApp) {
                                    "APP"
                                } else if (node.isDirectory) {
                                    "FOLDER"
                                } else {
                                    node.name.substringAfterLast('.', "").uppercase().take(5).ifEmpty { "FILE" }
                                }
                                Text(
                                    text = typeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = contentVariantColor
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (!isSpecial) {
                                    PopupIconButton(
                                        icon = if (isStarred) "star" else "star_outline",
                                        active = isStarred,
                                        tint = if (isStarred) starActiveColor else contentColor,
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            isStarred = FavoritesManager.toggleStar(context, path)
                                            AppNotifier.notify(if (isStarred) "Starred & protected" else "Unstarred")
                                            onToggleStar?.invoke(path)
                                        }
                                    )
                                }

                                PopupIconButton(
                                    icon = "close",
                                    active = true,
                                    tint = contentColor,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        triggerDismiss()
                                    }
                                )
                            }
                        }

                        // Body Details
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                        ) {
                            Text(
                                text = FileUtils.cleanDisplayName(node.name),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = contentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Spacer(modifier = Modifier.height(4.dp))

                            if (isApp && appBreakdown != null) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    CompactBreakdownRow("App", FileUtils.formatFileSize(appBreakdown.first, context), contentVariantColor, contentColor)
                                    CompactBreakdownRow("Data", FileUtils.formatFileSize(appBreakdown.second, context), contentVariantColor, contentColor)
                                    CompactBreakdownRow("Cache", FileUtils.formatFileSize(appBreakdown.third, context), contentVariantColor, contentColor)
                                    CompactBreakdownRow("Total", FileUtils.formatFileSize(node.size, context), contentColor, contentColor, bold = true)
                                }
                            } else {
                                Text(
                                    text = "${FileUtils.formatFileSize(node.size, context)} • $folderName",
                                    style = MaterialTheme.typography.bodySmall.tabular(),
                                    color = contentVariantColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Bottom Action Bar (borderless, no BG fill on icons)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (isSpecial) Arrangement.SpaceBetween else Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isSpecial) {
                                Text(
                                    text = "Total: ${FileUtils.formatFileSize(node.size, context)}",
                                    style = MaterialTheme.typography.labelMedium.tabular(),
                                    color = contentVariantColor
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isApp && pkgName != null) {
                                    if (onOpenApp != null) {
                                        PopupIconButton(
                                            icon = "open_in_new",
                                            active = true,
                                            tint = contentColor,
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onOpenApp(pkgName)
                                                triggerDismiss()
                                            }
                                        )
                                    }
                                    if (onOpenAppInfo != null) {
                                        PopupIconButton(
                                            icon = "info",
                                            active = true,
                                            tint = contentColor,
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onOpenAppInfo(pkgName)
                                                triggerDismiss()
                                            }
                                        )
                                    }
                                    if (onUninstallApp != null) {
                                        PopupIconButton(
                                            icon = "delete",
                                            active = true,
                                            tint = deleteColor,
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                onUninstallApp(pkgName)
                                                triggerDismiss()
                                            }
                                        )
                                    }
                                } else {
                                    if (!isSpecial && onNavigateToExplorer != null) {
                                        PopupIconButton(
                                            icon = "open_in_new",
                                            active = true,
                                            tint = contentColor,
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onNavigateToExplorer(path)
                                                triggerDismiss()
                                            }
                                        )
                                    }
                                    if (!isSpecial) {
                                        PopupIconButton(
                                            icon = "delete",
                                            active = true,
                                            tint = deleteColor,
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                triggerDismiss()
                                                onRequestDelete()
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun relativeLuminance(color: Color): Float {
    fun linear(v: Float): Float =
        if (v <= 0.03928f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
    return 0.2126f * linear(color.red) + 0.7152f * linear(color.green) + 0.0722f * linear(color.blue)
}

@Composable
private fun CompactBreakdownRow(
    label: String,
    value: String,
    labelColor: Color,
    valueColor: Color,
    bold: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            color = labelColor
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.tabular(),
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
            color = valueColor
        )
    }
}

@Composable
private fun PopupIconButton(
    icon: String,
    active: Boolean,
    tint: Color,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(34.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
    ) {
        MaterialSymbol(
            name = icon,
            active = active,
            size = 20.dp,
            tint = tint
        )
    }
}
