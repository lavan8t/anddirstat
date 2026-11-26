package com.kd.anddirstat.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kd.anddirstat.model.AppDestinations

/** Two pills on the Treemap page: left holds Files and Usage, right holds Search. */
@Composable
fun TreemapBottomBar(
    currentDestination: String,
    showLabels: Boolean,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .height(48.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Pill(
            items = listOf(
                Triple(AppDestinations.EXPLORER, "folder", "Files"),
                Triple(AppDestinations.TYPES, "pie_chart", "Usage")
            ),
            currentDestination = currentDestination,
            showLabels = showLabels,
            onNavigate = onNavigate,
            modifier = Modifier.weight(1f)
        )
        Pill(
            items = listOf(Triple(AppDestinations.DISCOVER, "search", "Search")),
            currentDestination = currentDestination,
            showLabels = showLabels,
            onNavigate = onNavigate,
            modifier = Modifier.wrapContentWidth()
        )
    }
}

@Composable
private fun Pill(
    items: List<Triple<String, String, String>>,
    currentDestination: String,
    showLabels: Boolean,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEach { (route, icon, label) ->
            val isSelected = currentDestination == route
            Column(
                modifier = Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .clickable { onNavigate(route) }
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .semantics {
                        role = Role.Tab
                        selected = isSelected
                        contentDescription = label
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                MaterialSymbol(
                    name = icon,
                    active = isSelected,
                    size = 32.dp,
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (showLabels) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
