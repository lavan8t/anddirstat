package com.kd.anddirstat.ui.components

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch

/**
 * A flat, opaque page that occupies the lower 90% of the screen. The treemap is pushed up behind
 * it so a 10% strip stays visible at the top. Back gestures and in-page back buttons slide the
 * page down and let the treemap return. Motion uses the app's Material 3 Expressive motion scheme.
 */
@Composable
fun TreemapPeekSheet(
    onBackPressed: () -> Unit,
    enabled: Boolean = true,
    onBackProgress: (Float) -> Unit = {},
    content: @Composable (triggerBack: () -> Unit) -> Unit
) {
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }
    var isPredictive by remember { mutableStateOf(false) }
    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()

    LaunchedEffect(progress) {
        snapshotFlow { progress.value }.collect { onBackProgress(it) }
    }

    val triggerBack: () -> Unit = {
        scope.launch {
            isPredictive = true
            progress.animateTo(1f, spatialSpec)
            onBackPressed()
        }
    }

    PredictiveBackHandler(enabled = enabled) { backEvents ->
        isPredictive = true
        try {
            backEvents.collect { event -> progress.snapTo(event.progress) }
            progress.animateTo(1f, spatialSpec)
            onBackPressed()
        } catch (_: Exception) {
            progress.animateTo(0f, spatialSpec)
            isPredictive = false
        }
    }

    val density = LocalDensity.current
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val peekHeight = maxHeight * 0.10f
        val pageHeight = maxHeight - peekHeight
        val slideDistancePx = with(density) { pageHeight.toPx() }

        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(peekHeight)
                .clickable { triggerBack() }
        )

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(pageHeight)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .graphicsLayer {
                    translationY = progress.value * slideDistancePx
                }
        ) {
            content(triggerBack)
        }
    }
}
