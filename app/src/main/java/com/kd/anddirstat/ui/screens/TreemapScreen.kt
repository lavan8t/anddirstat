package com.kd.anddirstat.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kd.anddirstat.model.CompactNode
import com.kd.anddirstat.ui.components.ActionDropdownMenu
import com.kd.anddirstat.ui.components.DriveSelectorCompactChip
import com.kd.anddirstat.ui.components.FilterDropdownMenu
import com.kd.anddirstat.ui.components.MaterialSymbol
import com.kd.anddirstat.ui.components.AnimatedAppTitle
import com.kd.anddirstat.util.StorageVolumeInfo

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TreemapScreen(
    rootNode: CompactNode,
    selectedNode: CompactNode?,
    selectedPath: String?,
    selectedTreeNodes: Map<CompactNode, String>,
    resetZoomKey: Int,
    isDark: Boolean,
    pureBlack: Boolean,
    isLandscape: Boolean,
    detectedVolumes: List<StorageVolumeInfo>,
    activeVolume: StorageVolumeInfo?,
    showSystemOS: Boolean,
    showSystemApps: Boolean,
    showFreeSpace: Boolean,
    showHiddenFiles: Boolean,
    onZoomChanged: (Boolean) -> Unit = {},
    onNodeSelected: (CompactNode, String, Offset?) -> Unit,
    onNavigate: (String) -> Unit,
    onRescanClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onAboutClick: () -> Unit = {},
    onSelectVolume: (StorageVolumeInfo) -> Unit,
    onOpenCustomDriveDialog: () -> Unit,
    onToggleShowSystemOS: (Boolean) -> Unit,
    onToggleShowSystemApps: (Boolean) -> Unit,
    onToggleShowFreeSpace: (Boolean) -> Unit,
    onToggleShowHiddenFiles: (Boolean) -> Unit,
    onClearSelection: () -> Unit,
    onRequestDeleteSelected: () -> Unit,
    onDismissPopup: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val layoutDirection = LocalLayoutDirection.current
    val cutoutStart = WindowInsets.displayCutout.asPaddingValues().calculateStartPadding(layoutDirection)
    var showFilterMenu by remember { mutableStateOf(false) }
    var showActionMenu by remember { mutableStateOf(false) }

    // Floating Material 3 Expressive top actions pill
    val topBar = @Composable {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = if (isLandscape) maxOf(cutoutStart, 16.dp) else 16.dp,
                    end = 16.dp,
                    top = 8.dp
                )
                .statusBarsPadding(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedAppTitle(fontSize = 19.sp)

            if (detectedVolumes.size > 1) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.90f),
                    tonalElevation = 6.dp,
                    shadowElevation = 8.dp
                ) {
                    DriveSelectorCompactChip(
                        detectedVolumes = detectedVolumes,
                        activeVolume = activeVolume,
                        onSelectVolume = onSelectVolume,
                        onOpenCustomDialog = onOpenCustomDriveDialog
                    )
                }
            }

            // Official Material 3 Expressive Connected Button Group (minimal 2.dp gap)
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    ToggleButton(
                        checked = showFilterMenu,
                        onCheckedChange = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showFilterMenu = true
                        },
                        shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                        colors = ToggleButtonDefaults.toggleButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            checkedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            checkedContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(width = 42.dp, height = 40.dp)
                    ) {
                        MaterialSymbol(
                            name = "filter_list",
                            active = showFilterMenu,
                            size = 20.dp,
                            tint = if (showFilterMenu) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                        )
                    }

                    FilterDropdownMenu(
                        expanded = showFilterMenu,
                        onDismissRequest = { showFilterMenu = false },
                        showSystemOS = showSystemOS,
                        onToggleShowSystemOS = onToggleShowSystemOS,
                        showSystemApps = showSystemApps,
                        onToggleShowSystemApps = onToggleShowSystemApps,
                        showFreeSpace = showFreeSpace,
                        onToggleShowFreeSpace = onToggleShowFreeSpace,
                        showHiddenFiles = showHiddenFiles,
                        onToggleShowHiddenFiles = onToggleShowHiddenFiles
                    )
                }

                Box {
                    ToggleButton(
                        checked = showActionMenu,
                        onCheckedChange = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showActionMenu = true
                        },
                        shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                        colors = ToggleButtonDefaults.toggleButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            checkedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            checkedContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(width = 42.dp, height = 40.dp)
                    ) {
                        MaterialSymbol(
                            name = "more_vert",
                            active = showActionMenu,
                            size = 20.dp,
                            tint = if (showActionMenu) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                        )
                    }

                    ActionDropdownMenu(
                        expanded = showActionMenu,
                        onDismissRequest = { showActionMenu = false },
                        onRescanClick = onRescanClick,
                        onSettingsClick = onSettingsClick,
                        onAboutClick = onAboutClick
                    )
                }
            }
        }
    }

    // Transparent container allowing the persistent background TreemapCanvas in MainActivity to shine through
    Box(modifier = modifier.fillMaxSize()) {
        topBar()
    }
}
