package com.kd.anddirstat.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kd.anddirstat.model.CompactNode
import com.kd.anddirstat.tabular
import com.kd.anddirstat.ui.components.AppIconView
import com.kd.anddirstat.ui.components.AppTooltip
import com.kd.anddirstat.ui.components.MaterialSymbol
import com.kd.anddirstat.ui.components.MediaThumbnailView
import com.kd.anddirstat.ui.components.dynamicNavBarBottomPadding
import com.kd.anddirstat.ui.components.verticalScrollbar
import com.kd.anddirstat.util.FileMaintenanceEngine
import com.kd.anddirstat.util.FileUtils
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun ExpressiveNodeDetailsSheet(
    node: CompactNode,
    path: String,
    isSelected: Boolean = false,
    onToggleSelect: () -> Unit = {},
    onDismiss: () -> Unit,
    onDeleted: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var showDeleteConfirmation by remember { mutableStateOf(false) }
    val realFile = remember(path, node.name) {
        FileUtils.resolveActualFile(path, context) ?: FileUtils.resolveActualFile(node.name, context)
    }
    val isRealFile = realFile != null && realFile.exists()
    val appChildren = node.children
    val pkgName = remember(node, path) { FileUtils.extractPackageName(node, path, context) }
    val isAppNode = pkgName != null || (appChildren != null && appChildren.any {
        it.name.startsWith("App Code")
    })

    val nameLower = remember(node.name) { node.name.lowercase() }
    val isMediaFile = remember(nameLower) {
        nameLower.endsWith(".mp4") || nameLower.endsWith(".mkv") || nameLower.endsWith(".avi") ||
        nameLower.endsWith(".mov") || nameLower.endsWith(".webm") || nameLower.endsWith(".3gp") ||
        nameLower.endsWith(".jpg") || nameLower.endsWith(".jpeg") || nameLower.endsWith(".png") ||
        nameLower.endsWith(".webp") || nameLower.endsWith(".heic") || nameLower.endsWith(".gif") ||
        nameLower.endsWith(".apk")
    }

    val materialItemColor = when {
        isAppNode || nameLower.endsWith(".apk") -> MaterialTheme.colorScheme.error
        nameLower.endsWith(".mp4") || nameLower.endsWith(".mkv") || nameLower.endsWith(".avi") -> MaterialTheme.colorScheme.primary
        nameLower.endsWith(".jpg") || nameLower.endsWith(".png") || nameLower.endsWith(".webp") -> MaterialTheme.colorScheme.tertiary
        nameLower.endsWith(".mp3") || nameLower.endsWith(".flac") || nameLower.endsWith(".wav") -> MaterialTheme.colorScheme.secondary
        nameLower.endsWith(".pdf") || nameLower.endsWith(".doc") || nameLower.endsWith(".txt") -> MaterialTheme.colorScheme.secondary
        node.isDirectory -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.primary
    }

    val codeSize = appChildren?.firstOrNull { it.name.startsWith("App Code") }?.size ?: 0L
    val dataSize = appChildren?.firstOrNull { it.name == "Data" }?.size ?: 0L
    val cacheSize = appChildren?.firstOrNull { it.name == "Cache" }?.size ?: 0L

    val dateFormatted = remember(realFile) {
        if (realFile != null && realFile.exists() && realFile.lastModified() > 0) {
            FileUtils.formatDate(realFile.lastModified(), includeTime = true)
        } else null
    }

    val rawName = if (isAppNode) node.name else if (isRealFile) realFile!!.name else (if (path.contains('/')) path.substringAfterLast('/') else node.name)
    val displayName = FileUtils.cleanDisplayName(rawName)
    val cleanPath = FileUtils.cleanDisplayName(path)

    val scrollState = rememberScrollState()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(scrollState)
            .verticalScrollbar(scrollState)
            .padding(horizontal = 20.dp)
            .padding(top = 4.dp, bottom = dynamicNavBarBottomPadding(16.dp))
    ) {
        // Header Row: Icon/Thumbnail + Full Name + Path + Modified Date
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isAppNode && pkgName != null) {
                AppIconView(
                    packageName = pkgName,
                    contentDescription = node.name,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
            } else if (isMediaFile && isRealFile) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(44.dp)
                ) {
                    MediaThumbnailView(
                        node = node,
                        path = path,
                        fallbackTint = materialItemColor,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(44.dp)
                ) {
                    val symbolName = remember(node, isAppNode) { FileUtils.getNodeSymbolName(node, isAppNode) }
                    MaterialSymbol(
                        name = symbolName,
                        active = true,
                        size = 30.dp,
                        tint = materialItemColor
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = cleanPath,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (dateFormatted != null) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = dateFormatted,
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Total Size & App Breakdown Card (0 spacing)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp)
                ) {
                    Text(
                        text = "Total Size",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = FileUtils.formatFileSize(node.size, context),
                        style = MaterialTheme.typography.headlineSmall.tabular(),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                // App Size Breakdown (merged with 0 spacing)
                if (isAppNode && (codeSize > 0 || dataSize > 0 || cacheSize > 0)) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                        modifier = Modifier.padding(horizontal = 14.dp)
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp)
                    ) {
                        AppSizeRow(label = "App Code", size = codeSize)
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            modifier = Modifier.padding(horizontal = 14.dp)
                        )
                        AppSizeRow(label = "Data", size = dataSize)
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            modifier = Modifier.padding(horizontal = 14.dp)
                        )
                        AppSizeRow(label = "Cache", size = cacheSize)
                    }
                }
            }
        }

        val isFreeSpace = nameLower == "[free space]" || nameLower == "free space" || nameLower.contains("free space")
        val isSpecialNode = isFreeSpace || nameLower == "[system & os]" || nameLower == "system & os"

        if (!isFreeSpace) {
            Spacer(modifier = Modifier.height(12.dp))

            // Action Buttons Row: Actions on the left, Single Select button pinned to bottom right
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isAppNode && pkgName != null) {
                        val launchIntent = remember(pkgName) { context.packageManager.getLaunchIntentForPackage(pkgName) }
                        if (launchIntent != null) {
                            IconButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    try {
                                        context.startActivity(launchIntent)
                                        onDismiss()
                                    } catch (_: Exception) {}
                                },
                                colors = IconButtonDefaults.iconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier.size(52.dp)
                            ) {
                                MaterialSymbol("open_in_new", active = true, size = 24.dp, tint = MaterialTheme.colorScheme.onPrimary)
                            }
                        }

                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                try {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkgName"))
                                    )
                                } catch (_: Exception) {}
                            },
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = Color.Transparent,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            modifier = Modifier.size(48.dp)
                        ) {
                            MaterialSymbol("info", active = true, size = 24.dp, tint = MaterialTheme.colorScheme.onSurface)
                        }

                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                val targetPkg = pkgName ?: FileUtils.extractPackageName(node, path, context)
                                if (targetPkg != null) {
                                    scope.launch { FileMaintenanceEngine.uninstallAppGuarded(context, targetPkg) }
                                }
                                onDismiss()
                            },
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = Color.Transparent,
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier.size(48.dp)
                        ) {
                            MaterialSymbol("delete", active = true, size = 24.dp, tint = MaterialTheme.colorScheme.error)
                        }
                    } else if (!isAppNode && !isSpecialNode) {
                        val targetFile = realFile ?: File(path)
                        val isDir = targetFile.isDirectory || node.isDirectory
                        if (!isDir) {
                            IconButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    FileUtils.openFile(context, targetFile)
                                    onDismiss()
                                },
                                colors = IconButtonDefaults.iconButtonColors(
                                    containerColor = Color.Transparent,
                                    contentColor = MaterialTheme.colorScheme.primary
                                ),
                                modifier = Modifier.size(48.dp)
                            ) {
                                MaterialSymbol("open_in_new", active = true, size = 24.dp, tint = MaterialTheme.colorScheme.primary)
                            }
                        }

                        // Star / Favorite Button (Protects file from deletion)
                        var isStarred by remember(path) { mutableStateOf(com.kd.anddirstat.util.FavoritesManager.isStarred(context, path)) }
                        AppTooltip(text = if (isStarred) "Unstar (Remove protection)" else "Star (Protect from deletion)") {
                            IconButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    isStarred = com.kd.anddirstat.util.FavoritesManager.toggleStar(context, path)
                                    val msg = if (isStarred) "Starred & protected from deletion" else "Unstarred"
                                    com.kd.anddirstat.util.AppNotifier.notify(msg)
                                },
                                colors = IconButtonDefaults.iconButtonColors(
                                    containerColor = Color.Transparent,
                                    contentColor = if (isStarred) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.size(48.dp)
                            ) {
                                MaterialSymbol(
                                    name = if (isStarred) "star" else "star_outline",
                                    active = isStarred,
                                    size = 24.dp,
                                    tint = if (isStarred) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        IconButton(
                            onClick = {
                                if (isStarred) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    com.kd.anddirstat.util.AppNotifier.notify("Starred file is protected. Unstar it manually first to delete.")
                                } else {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    showDeleteConfirmation = true
                                }
                            },
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = Color.Transparent,
                                contentColor = if (isStarred) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f) else MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier.size(48.dp)
                        ) {
                            MaterialSymbol("delete", active = !isStarred, size = 24.dp, tint = if (isStarred) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f) else MaterialTheme.colorScheme.error)
                        }
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                if (!isSpecialNode) {
                    AppTooltip(text = if (isSelected) "Deselect item" else "Select item") {
                        Checkbox(
                            checked = isSelected,
                            onCheckedChange = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleSelect()
                            },
                            colors = CheckboxDefaults.colors(
                                checkedColor = MaterialTheme.colorScheme.primary,
                                uncheckedColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier.padding(end = 4.dp)
                        )
                    }
                }
            }
        }

        if (showDeleteConfirmation && realFile != null) {
            val isDir = realFile.isDirectory
            val isAlreadyTrashed = realFile.name.startsWith(".trashed") || realFile.parentFile?.name?.startsWith(".trashed") == true || realFile.parentFile?.name == "[Recycle Bin]"
            AlertDialog(
                onDismissRequest = { showDeleteConfirmation = false },
                icon = {
                    MaterialSymbol(
                        name = if (isAlreadyTrashed) "delete_forever" else "delete",
                        active = true,
                        size = 28.dp,
                        tint = MaterialTheme.colorScheme.error
                    )
                },
                title = {
                    Text(
                        text = when {
                            isAlreadyTrashed && isDir -> "Delete folder permanently?"
                            isAlreadyTrashed -> "Delete file permanently?"
                            isDir -> "Move folder to Recycle Bin?"
                            else -> "Move file to Recycle Bin?"
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Text(
                        text = when {
                            isAlreadyTrashed && isDir -> "This folder and all its contents will be permanently removed from device storage.\n\n${displayName}"
                            isAlreadyTrashed -> "This file will be permanently removed from device storage.\n\n${displayName}"
                            isDir -> "This folder will be moved to the Recycle Bin.\n\n${displayName}"
                            else -> "This file will be moved to the Recycle Bin.\n\n${displayName}"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showDeleteConfirmation = false
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            scope.launch {
                                val outcome = FileMaintenanceEngine.deleteFileGuarded(context, realFile, isPermanent = isAlreadyTrashed)
                                when {
                                    outcome.deleted -> {
                                        val msg = if (isAlreadyTrashed) "Deleted ${realFile.name}" else "Moved to Recycle Bin"
                                        com.kd.anddirstat.util.AppNotifier.notify(msg)
                                        onDeleted()
                                    }
                                    outcome.blockReason != null -> com.kd.anddirstat.util.AppNotifier.notify("Deletion blocked: ${outcome.blockReason}")
                                    else -> com.kd.anddirstat.util.AppNotifier.notify("Delete failed")
                                }
                            }
                        }
                    ) {
                        Text(if (isAlreadyTrashed) "Delete" else "Move to Bin", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        showDeleteConfirmation = false
                    }) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}

@Composable
private fun AppSizeRow(label: String, size: Long) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = FileUtils.formatFileSize(size, context),
            style = MaterialTheme.typography.titleSmall.tabular(),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}


