package com.kd.anddirstat.ui

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.kd.anddirstat.ExpressiveMotionTokens
import com.kd.anddirstat.Material3Shapes
import com.kd.anddirstat.Material3Typography
import com.kd.anddirstat.tabular
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ThemeTokensTest {

    @Test
    fun expressiveMotionTokens_areDefined() {
        assertNotNull(ExpressiveMotionTokens.SpatialSpring)
        assertNotNull(ExpressiveMotionTokens.SpatialFloatSpring)
        assertNotNull(ExpressiveMotionTokens.EffectsSpring)
    }

    @Test
    fun material3Shapes_followExpressiveScale() {
        assertNotNull(Material3Shapes.extraSmall)
        assertNotNull(Material3Shapes.small)
        assertNotNull(Material3Shapes.medium)
        assertNotNull(Material3Shapes.large)
        assertNotNull(Material3Shapes.extraLarge)
    }

    @Test
    fun tabular_setsTnumFeatureAndPreservesExistingStyle() {
        assertEquals("tnum", TextStyle().tabular().fontFeatureSettings)

        val base = Material3Typography.bodyMedium
        val tabular = base.tabular()
        assertEquals("tnum", tabular.fontFeatureSettings)
        assertEquals(base.fontSize, tabular.fontSize)
        assertEquals(base.fontWeight, tabular.fontWeight)
        assertEquals(base.lineHeight, tabular.lineHeight)
        assertEquals(base.fontFamily, tabular.fontFamily)
    }
}
