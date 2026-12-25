package com.kd.anddirstat.ui.components

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kd.anddirstat.model.AppDestinations
import com.kd.anddirstat.model.CompactNode
import com.kd.anddirstat.tabular
import com.kd.anddirstat.util.FileUtils

private data class NavItemData(
    val label: String,
    val icon: String,
    val destination: String
)

private val NAV_ITEMS = listOf(
    NavItemData("Treemap", "grid_view", AppDestinations.TREE),
    NavItemData("Explorer", "folder", AppDestinations.EXPLORER),
    NavItemData("Usage", "pie_chart", AppDestinations.TYPES),
    NavItemData("Discover", "search", AppDestinations.DISCOVER)
)

/** Light, crisp keypad-press haptic that respects the system haptic toggle. */
private fun performKeypadHaptic(view: View) {
    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
}

/**
 * Landscape Nameless Navigation Rail with AndDirStat Branded Logo Header.
 */
@Composable
fun TreemapNavRail(
    currentDestination: String,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
    stagedQueueCount: Int = 0,
    stagedReclaimableBytes: Long = 0L,
    onOpenReviewSheet: () -> Unit = {},
    onClearStaged: () -> Unit = {},
    selectedTreeNodes: Map<CompactNode, String> = emptyMap(),
    onClearSelection: () -> Unit = {},
    onDeleteSelected: () -> Unit = {}
) {
    val haptic = LocalHapticFeedback.current
    val view = LocalView.current
    val layoutDirection = LocalLayoutDirection.current
    val cutoutStart = WindowInsets.displayCutout.asPaddingValues().calculateStartPadding(layoutDirection)
    val hasStaged = stagedQueueCount > 0
    val hasLegacySelection = selectedTreeNodes.isNotEmpty() && currentDestination == AppDestinations.TREE
    val hasSelection = hasStaged || hasLegacySelection

    Surface(
        modifier = modifier
            .fillMaxHeight()
            .width(72.dp + cutoutStart),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 4.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(start = cutoutStart, top = 12.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Section: AndDirStat Branded Logo Header + Navigation Icons
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Branded Logo Mark
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    tonalElevation = 2.dp,
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        MaterialSymbol(
                            name = "grid_view",
                            active = true,
                            size = 24.dp,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // Selection Actions if Active
                AnimatedVisibility(
                    visible = hasSelection,
                    enter = expandVertically(spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)) + fadeIn(spring(stiffness = Spring.StiffnessMedium)),
                    exit = shrinkVertically(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)) + fadeOut(spring(stiffness = Spring.StiffnessMedium))
                ) {
                    if (hasStaged) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AppTooltip(text = "Clear Cleanup Queue") {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onClearStaged()
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    MaterialSymbol("close", active = true, size = 18.dp, tint = MaterialTheme.colorScheme.onSurface)
                                }
                            }
                            AppTooltip(text = "Review Cleanup Queue") {
                                BadgedBox(
                                    badge = {
                                        Badge(
                                            containerColor = MaterialTheme.colorScheme.error,
                                            contentColor = MaterialTheme.colorScheme.onError
                                        ) {
                                            Text(
                                                text = FileUtils.formatCount(stagedQueueCount),
                                                style = MaterialTheme.typography.labelSmall.tabular(),
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primaryContainer)
                                            .clickable {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onOpenReviewSheet()
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        MaterialSymbol(
                                            name = "delete",
                                            active = true,
                                            size = 18.dp,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                            }
                        }
                    } else if (hasLegacySelection) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onClearSelection()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                MaterialSymbol("close", active = true, size = 18.dp, tint = MaterialTheme.colorScheme.onSurface)
                            }
                            Text(
                                text = FileUtils.formatCount(selectedTreeNodes.size),
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.error)
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onDeleteSelected()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                MaterialSymbol("delete", active = true, size = 18.dp, tint = MaterialTheme.colorScheme.onError)
                            }
                        }
                    }
                }

                // Nameless Navigation Items (Icon-only with Material 3 active indicator pill)
                NAV_ITEMS.forEach { item ->
                    val isSelected = currentDestination == item.destination
                    val animBg by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
                        label = "railPillBg"
                    )
                    val animTint by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
                        label = "railPillTint"
                    )
                    val iconScale by animateFloatAsState(
                        targetValue = if (isSelected) 1.08f else 1.0f,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                        label = "railIconScale"
                    )

                    AppTooltip(text = item.label) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(width = 54.dp, height = 36.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(animBg)
                                .clickable {
                                    performKeypadHaptic(view)
                                    onNavigate(item.destination)
                                }
                        ) {
                            Box(modifier = Modifier.graphicsLayer { scaleX = iconScale; scaleY = iconScale }) {
                                MaterialSymbol(
                                    name = item.icon,
                                    active = isSelected,
                                    size = 24.dp,
                                    tint = animTint
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Section: Settings Icon
            val isSettingsSelected = currentDestination == AppDestinations.SETTINGS
            val settingsBg by animateColorAsState(
                targetValue = if (isSettingsSelected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
                label = "railSettingsBg"
            )
            val settingsTint by animateColorAsState(
                targetValue = if (isSettingsSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
                label = "railSettingsTint"
            )

            AppTooltip(text = "Settings") {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(width = 54.dp, height = 36.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(settingsBg)
                        .clickable {
                            performKeypadHaptic(view)
                            onNavigate(AppDestinations.SETTINGS)
                        }
                ) {
                    MaterialSymbol(
                        name = "settings",
                        active = isSettingsSelected,
                        size = 24.dp,
                        tint = settingsTint
                    )
                }
            }
        }
    }
}

/**
 * Official Material 3 Expressive HorizontalFloatingToolbar navigation bar
 * with subtle dynamic color tinting and light keypad-press haptics.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TreemapNavPill(
    isLandscape: Boolean,
    onNavigate: (String) -> Unit,
    onBack: () -> Unit = {},
    modifier: Modifier = Modifier,
    currentDestination: String = AppDestinations.TREE,
    accentColor: Color? = null,
    stagedQueueCount: Int = 0,
    stagedReclaimableBytes: Long = 0L,
    onOpenReviewSheet: () -> Unit = {},
    onClearStaged: () -> Unit = {},
    selectedTreeNodes: Map<CompactNode, String> = emptyMap(),
    onClearSelection: () -> Unit = {},
    onDeleteSelected: () -> Unit = {},
    predictiveBackProgress: Float = 0f,
    isPredictiveBackActive: Boolean = false,
    predictiveBackTargetDestination: String = AppDestinations.TREE
) {
    val haptic = LocalHapticFeedback.current
    val view = LocalView.current
    val context = LocalContext.current
    val hasStaged = stagedQueueCount > 0
    val hasLegacySelection = selectedTreeNodes.isNotEmpty() && currentDestination == AppDestinations.TREE
    val hasSelection = hasStaged || hasLegacySelection

    val baseSurface = MaterialTheme.colorScheme.surfaceContainerHigh
    val pillContainerColor by animateColorAsState(
        targetValue = if (accentColor != null) {
            lerp(baseSurface, accentColor, 0.14f).copy(alpha = 0.92f)
        } else {
            baseSurface.copy(alpha = 0.92f)
        },
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessLow),
        label = "navPillSurface"
    )
    val pillBorderColor by animateColorAsState(
        targetValue = if (accentColor != null) {
            lerp(MaterialTheme.colorScheme.outlineVariant, accentColor, 0.35f).copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        },
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessLow),
        label = "navPillBorder"
    )
    val baseIndicator = MaterialTheme.colorScheme.secondaryContainer
    val activeIndicatorColor by animateColorAsState(
        targetValue = if (accentColor != null) {
            lerp(baseIndicator, accentColor, 0.28f)
        } else {
            baseIndicator
        },
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessLow),
        label = "navActiveIndicator"
    )

    val isSubScreen = currentDestination == AppDestinations.SETTINGS || currentDestination == AppDestinations.ABOUT
    val selectedIndex = NAV_ITEMS.indexOfFirst { it.destination == currentDestination }
    val slotWidth = 52.dp
    val slotHeight = 42.dp
    val slotGap = 4.dp
    val toolbarPadding = 6.dp
    val indicatorOffset by animateDpAsState(
        targetValue = (slotWidth + slotGap) * selectedIndex.coerceAtLeast(0),
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
        label = "navSlidingIndicator"
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Temporary contextual actions float above the borderless nav row
        AnimatedVisibility(
            visible = hasSelection,
            enter = expandVertically(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)) + fadeIn(spring(stiffness = Spring.StiffnessMedium)),
            exit = shrinkVertically(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)) + fadeOut(spring(stiffness = Spring.StiffnessMedium))
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 4.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (hasStaged) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onClearStaged()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                MaterialSymbol("close", active = true, size = 18.dp, tint = MaterialTheme.colorScheme.onSurface)
                            }
                            Column {
                                Text(
                                    text = "${FileUtils.formatCount(stagedQueueCount)} staged",
                                    style = MaterialTheme.typography.labelLarge.tabular(),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1
                                )
                                Text(
                                    text = "${FileUtils.formatFileSize(stagedReclaimableBytes, context)} reclaimable",
                                    style = MaterialTheme.typography.labelMedium.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .height(34.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onOpenReviewSheet()
                                }
                                .padding(horizontal = 14.dp)
                        ) {
                            MaterialSymbol("delete", active = true, size = 18.dp, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Review",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    } else if (hasLegacySelection) {
                        val totalBytes = remember(selectedTreeNodes) { selectedTreeNodes.keys.sumOf { it.size } }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onClearSelection()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                MaterialSymbol("close", active = true, size = 18.dp, tint = MaterialTheme.colorScheme.onSurface)
                            }
                            Column {
                                Text(
                                    text = "${FileUtils.formatCount(selectedTreeNodes.size)} selected",
                                    style = MaterialTheme.typography.labelLarge.tabular(),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1
                                )
                                Text(
                                    text = FileUtils.formatFileSize(totalBytes, context),
                                    style = MaterialTheme.typography.labelMedium.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .height(34.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.error)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onDeleteSelected()
                                }
                                .padding(horizontal = 14.dp)
                        ) {
                            MaterialSymbol("delete", active = true, size = 18.dp, tint = MaterialTheme.colorScheme.onError)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Delete",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onError
                            )
                        }
                    }
                }
            }
        }

        // Official Material 3 Expressive HorizontalFloatingToolbar with smooth sliding active indicator
        // and animated transition between the 4-tab bar and Settings / About back bar (retop-inspired).
        HorizontalFloatingToolbar(
            expanded = true,
            colors = FloatingToolbarDefaults.standardFloatingToolbarColors(
                toolbarContainerColor = pillContainerColor,
                toolbarContentColor = MaterialTheme.colorScheme.onSurface
            ),
            contentPadding = PaddingValues(toolbarPadding),
            shape = FloatingToolbarDefaults.ContainerShape,
            modifier = Modifier
                .padding(horizontal = 12.dp)
                .height(slotHeight + toolbarPadding * 2)
        ) {
            AnimatedContent(
                targetState = isSubScreen,
                transitionSpec = {
                    (fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                        scaleIn(initialScale = 0.92f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow))) togetherWith
                        (fadeOut(spring(stiffness = Spring.StiffnessMedium)) +
                            scaleOut(targetScale = 0.92f, animationSpec = spring(stiffness = Spring.StiffnessMedium)))
                },
                label = "navToolbarState"
            ) { showBackBar ->
                if (showBackBar) {
                    val subIcon = if (currentDestination == AppDestinations.ABOUT) "info" else "settings"
                    val subLabel = if (currentDestination == AppDestinations.ABOUT) "About" else "Settings"
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(slotGap)
                    ) {
                        IconButton(
                            onClick = {
                                performKeypadHaptic(view)
                                onBack()
                            },
                            modifier = Modifier
                                .size(width = slotWidth, height = slotHeight)
                                .semantics {
                                    contentDescription = "Back"
                                    role = Role.Button
                                }
                        ) {
                            AppTooltip(text = "Back") {
                                MaterialSymbol(
                                    name = "arrow_back",
                                    active = false,
                                    size = 22.dp,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .height(slotHeight)
                                .clip(CircleShape)
                                .background(activeIndicatorColor)
                                .padding(horizontal = 16.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                MaterialSymbol(
                                    name = subIcon,
                                    active = true,
                                    size = 20.dp,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Text(
                                    text = subLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                } else {
                    // Sliding indicator pill behind the 4 navigation slots (retop BottomPillBar pattern)
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (selectedIndex >= 0) {
                            Box(
                                modifier = Modifier
                                    .offset(x = indicatorOffset)
                                    .size(width = slotWidth, height = slotHeight)
                                    .clip(CircleShape)
                                    .background(activeIndicatorColor)
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(slotGap)
                        ) {
                            NAV_ITEMS.forEach { item ->
                                val isSelected = currentDestination == item.destination
                                val animTint by animateColorAsState(
                                    targetValue = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                    animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
                                    label = "navIconTint"
                                )
                                val iconScale by animateFloatAsState(
                                    targetValue = if (isSelected) 1.06f else 1.0f,
                                    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                                    label = "navIconScale"
                                )

                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(width = slotWidth, height = slotHeight)
                                        .clip(CircleShape)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = {
                                                performKeypadHaptic(view)
                                                onNavigate(item.destination)
                                            }
                                        )
                                        .semantics {
                                            contentDescription = item.label
                                            role = Role.Tab
                                            selected = isSelected
                                        }
                                ) {
                                    AppTooltip(text = item.label) {
                                        Box(modifier = Modifier.graphicsLayer { scaleX = iconScale; scaleY = iconScale }) {
                                            MaterialSymbol(
                                                name = item.icon,
                                                active = isSelected,
                                                size = 22.dp,
                                                tint = animTint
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
}
