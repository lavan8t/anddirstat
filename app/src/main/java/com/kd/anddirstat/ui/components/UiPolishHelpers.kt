package com.kd.anddirstat.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

private const val SCROLLBAR_FADE_DELAY_MS = 700L

@Composable
private fun rememberScrollbarAlpha(isScrollInProgress: Boolean): State<Float> {
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(isScrollInProgress) {
        if (isScrollInProgress) {
            alpha.animateTo(1f)
        } else {
            delay(SCROLLBAR_FADE_DELAY_MS)
            alpha.animateTo(0f)
        }
    }
    return alpha.asState()
}

@Composable
private fun scrollbarColor(color: Color): Color =
    if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f) else color

private fun DrawScope.drawScrollbarThumb(
    color: Color,
    alpha: Float,
    widthPx: Float,
    minThumbHeightPx: Float,
    trackHeightPx: Float,
    contentHeightPx: Float,
    scrollOffsetPx: Float
) {
    val maxScroll = contentHeightPx - trackHeightPx
    if (alpha <= 0f || maxScroll <= 0f) return
    val rawThumbHeight = trackHeightPx * trackHeightPx / contentHeightPx
    val thumbHeight = minOf(trackHeightPx, maxOf(minThumbHeightPx, rawThumbHeight))
    val progress = (scrollOffsetPx / maxScroll).coerceIn(0f, 1f)
    drawRoundRect(
        color = color,
        alpha = alpha,
        topLeft = Offset(size.width - widthPx, progress * (trackHeightPx - thumbHeight)),
        size = Size(widthPx, thumbHeight),
        cornerRadius = CornerRadius(widthPx / 2f)
    )
}

fun Modifier.verticalScrollbar(
    state: LazyListState,
    width: Dp = 4.dp,
    minThumbHeight: Dp = 28.dp,
    color: Color = Color.Unspecified
): Modifier = composed {
    val alpha by rememberScrollbarAlpha(state.isScrollInProgress)
    val thumbColor = scrollbarColor(color)
    val widthPx = with(LocalDensity.current) { width.toPx() }
    val minThumbPx = with(LocalDensity.current) { minThumbHeight.toPx() }
    drawWithContent {
        drawContent()
        if (!state.canScrollBackward && !state.canScrollForward) return@drawWithContent
        val info = state.layoutInfo
        val items = info.visibleItemsInfo
        val viewportHeight = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
        if (items.isEmpty() || viewportHeight <= 0f) return@drawWithContent
        val first = items.first()
        val last = items.last()
        val avgItemSize = items.sumOf { it.size }.toFloat() / items.size
        val step = avgItemSize + info.mainAxisItemSpacing
        val scrollOffsetPx = (first.index * step - first.offset).coerceAtLeast(0f)
        val remaining = (info.totalItemsCount - 1 - last.index).coerceAtLeast(0)
        val visibleBottomToEnd = (last.offset + last.size - info.viewportStartOffset).toFloat()
        val contentHeight = maxOf(viewportHeight, scrollOffsetPx + visibleBottomToEnd + remaining * step + info.afterContentPadding)
        drawScrollbarThumb(
            color = thumbColor,
            alpha = alpha,
            widthPx = widthPx,
            minThumbHeightPx = minThumbPx,
            trackHeightPx = viewportHeight,
            contentHeightPx = contentHeight,
            scrollOffsetPx = scrollOffsetPx
        )
    }
}

fun Modifier.verticalScrollbar(
    state: LazyGridState,
    width: Dp = 4.dp,
    minThumbHeight: Dp = 28.dp,
    color: Color = Color.Unspecified
): Modifier = composed {
    val alpha by rememberScrollbarAlpha(state.isScrollInProgress)
    val thumbColor = scrollbarColor(color)
    val widthPx = with(LocalDensity.current) { width.toPx() }
    val minThumbPx = with(LocalDensity.current) { minThumbHeight.toPx() }
    drawWithContent {
        drawContent()
        if (!state.canScrollBackward && !state.canScrollForward) return@drawWithContent
        val info = state.layoutInfo
        val items = info.visibleItemsInfo
        val viewportHeight = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
        if (items.isEmpty() || viewportHeight <= 0f) return@drawWithContent
        val columns = items.count { it.row == items.first().row }.coerceAtLeast(1)
        val distinctRows = items.groupBy { it.row }
        val avgRowHeight = distinctRows.values.map { rowItems -> rowItems.maxOf { it.size.height } }.average().toFloat()
        val rowStep = avgRowHeight + info.mainAxisItemSpacing
        val first = items.first()
        val last = items.last()
        val totalRows = (info.totalItemsCount + columns - 1) / columns
        val remainingRows = (totalRows - 1 - last.row).coerceAtLeast(0)
        val scrollOffsetPx = (first.row * rowStep - first.offset.y).coerceAtLeast(0f)
        val visibleBottomToEnd = (last.offset.y + last.size.height - info.viewportStartOffset).toFloat()
        val contentHeight = maxOf(viewportHeight, scrollOffsetPx + visibleBottomToEnd + remainingRows * rowStep + info.afterContentPadding)
        drawScrollbarThumb(
            color = thumbColor,
            alpha = alpha,
            widthPx = widthPx,
            minThumbHeightPx = minThumbPx,
            trackHeightPx = viewportHeight,
            contentHeightPx = contentHeight,
            scrollOffsetPx = scrollOffsetPx
        )
    }
}

fun Modifier.verticalScrollbar(
    state: ScrollState,
    width: Dp = 4.dp,
    minThumbHeight: Dp = 28.dp,
    color: Color = Color.Unspecified
): Modifier = composed {
    val alpha by rememberScrollbarAlpha(state.isScrollInProgress)
    val thumbColor = scrollbarColor(color)
    val widthPx = with(LocalDensity.current) { width.toPx() }
    val minThumbPx = with(LocalDensity.current) { minThumbHeight.toPx() }
    drawWithContent {
        drawContent()
        if (state.maxValue <= 0 || state.viewportSize <= 0) return@drawWithContent
        val viewportHeight = state.viewportSize.toFloat()
        drawScrollbarThumb(
            color = thumbColor,
            alpha = alpha,
            widthPx = widthPx,
            minThumbHeightPx = minThumbPx,
            trackHeightPx = viewportHeight,
            contentHeightPx = viewportHeight + state.maxValue,
            scrollOffsetPx = state.value.toFloat()
        )
    }
}

fun Modifier.horizontalScrollFade(
    state: LazyListState,
    fadeWidth: Dp = 24.dp
): Modifier = composed {
    val fadePx = with(LocalDensity.current) { fadeWidth.toPx() }
    val canScrollBackward by remember { derivedStateOf { state.canScrollBackward } }
    val canScrollForward by remember { derivedStateOf { state.canScrollForward } }
    graphicsLayer(
        compositingStrategy = if (canScrollBackward || canScrollForward) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    ).drawWithContent {
        drawContent()
        if (canScrollBackward) {
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, Color.Black),
                    startX = 0f,
                    endX = fadePx
                ),
                topLeft = Offset.Zero,
                size = Size(fadePx, size.height),
                blendMode = BlendMode.DstIn
            )
        }
        if (canScrollForward) {
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Black, Color.Transparent),
                    startX = size.width - fadePx,
                    endX = size.width
                ),
                topLeft = Offset(size.width - fadePx, 0f),
                size = Size(fadePx, size.height),
                blendMode = BlendMode.DstIn
            )
        }
    }
}

fun Modifier.topScrollFade(
    active: Boolean,
    fadeHeight: Dp = 20.dp
): Modifier = composed {
    val fadePx = with(LocalDensity.current) { fadeHeight.toPx() }
    graphicsLayer(
        compositingStrategy = if (active) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    ).drawWithContent {
        drawContent()
        if (active) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black),
                    startY = 0f,
                    endY = fadePx
                ),
                topLeft = Offset.Zero,
                size = Size(size.width, fadePx),
                blendMode = BlendMode.DstIn
            )
        }
    }
}

@Composable
fun DismissKeyboardOnScroll(isScrollInProgress: Boolean) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(isScrollInProgress) {
        if (isScrollInProgress) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }
}

@Composable
fun rememberClearFocusAndHideKeyboard(): () -> Unit {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    return remember(focusManager, keyboardController) {
        {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }
}

@Composable
fun ScrollChipIntoView(listState: LazyListState, selectedIndex: Int) {
    LaunchedEffect(selectedIndex) {
        if (selectedIndex >= 0) {
            if (listState.layoutInfo.totalItemsCount <= selectedIndex) {
                snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > selectedIndex }
            }
            listState.animateScrollToItem(selectedIndex)
        }
    }
}

@Composable
fun dynamicNavBarBottomPadding(extraBottom: Dp = 0.dp): Dp =
    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + extraBottom

@Composable
fun dynamicStatusBarTopPadding(extraTop: Dp = 0.dp): Dp =
    WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + extraTop
