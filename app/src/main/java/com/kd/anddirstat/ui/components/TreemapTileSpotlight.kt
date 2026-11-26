package com.kd.anddirstat.ui.components

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kd.anddirstat.model.CompactNode
import com.kd.anddirstat.util.FileUtils
import kotlinx.coroutines.launch

/**
 * Tap a tile: it lifts and grows, a dark scrim covers the app, and its details sit below.
 * Reuses the same callbacks as the old popup so selection, open, star and delete still work.
 */
@Composable
fun TreemapTileSpotlight(
    node: CompactNode,
    path: String,
    tileRect: Rect?,
    tileColor: Color?,
    onDismiss: () -> Unit,
    onToggleSelect: () -> Unit,
    isSelected: Boolean,
    onOpenFile: ((java.io.File) -> Unit)? = null,
    onOpenApp: ((String) -> Unit)? = null,
    onOpenAppInfo: ((String) -> Unit)? = null,
    onUninstallApp: ((String) -> Unit)? = null,
    onRequestDelete: () -> Unit,
    onToggleStar: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val progress = remember { Animatable(0f) }
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()

    LaunchedEffect(Unit) { progress.animateTo(1f, spec) }

    val p = progress.value
    val accent = tileColor ?: MaterialTheme.colorScheme.primary
    val isApp = remember(node, path) { FileUtils.extractPackageName(node, path, context) != null }
    val pkg = remember(node, path) { FileUtils.extractPackageName(node, path, context) }
    val symbol = remember(node, isApp) { FileUtils.getNodeSymbolName(node, isApp) }

    val sizeText = FileUtils.formatFileSize(node.size)
    val (number, unit) = remember(sizeText) {
        val cut = sizeText.indexOfFirst { it.isLetter() }
        if (cut > 0) sizeText.substring(0, cut).trim() to sizeText.substring(cut).trim()
        else sizeText to ""
    }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = p * 0.72f }
                .background(Color.Black)
                .clickable { onDismiss() }
        )

        val rect = tileRect
        val tileW = with(density) { (rect?.width ?: 240f).toDp() }
        val tileH = with(density) { (rect?.height ?: 240f).toDp() }
        val scale = 1f + 0.08f * p
        val centerX = rect?.center?.x ?: 0f
        val centerY = rect?.center?.y ?: 0f

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = centerX * (scale - 1f) * -0.5f
                    translationY = centerY * (scale - 1f) * -0.5f
                    scaleX = scale
                    scaleY = scale
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(
                        width = (tileW * scale).coerceAtLeast(120.dp),
                        height = (tileH * scale).coerceAtLeast(120.dp)
                    )
                    .clip(RoundedCornerShape(20.dp))
                    .background(accent.copy(alpha = 0.85f))
                    .graphicsLayer {
                        shadowElevation = 20.dp.toPx() * p
                    },
                contentAlignment = Alignment.Center
            ) {
                MaterialSymbol(symbol, active = true, size = 72.dp, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .graphicsLayer { alpha = p; translationY = (1f - p) * 40f }
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = node.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = number,
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = unit,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }

            if (pkg != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionChip("Open", onOpenApp?.let { { it(pkg) } })
                    ActionChip("Info", onOpenAppInfo?.let { { it(pkg) } })
                    ActionChip("Uninstall", onUninstallApp?.let { { it(pkg) } })
                    ActionChip(if (isSelected) "Unselect" else "Select", onToggleSelect)
                    ActionChip("Delete", onRequestDelete)
                }
            } else {
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionChip("Open", onOpenFile?.let { { it(FileUtils.resolveActualFile(path, context) ?: java.io.File(path)) } })
                    ActionChip(if (isSelected) "Unselect" else "Select", onToggleSelect)
                    ActionChip("Delete", onRequestDelete)
                }
            }
        }
    }
}

@Composable
private fun ActionChip(label: String, onClick: (() -> Unit)?) {
    if (onClick == null) return
    androidx.compose.material3.AssistChip(
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelLarge) }
    )
}
