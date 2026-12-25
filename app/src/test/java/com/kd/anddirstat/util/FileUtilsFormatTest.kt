package com.kd.anddirstat.util

import com.kd.anddirstat.scanner.ScanEtaEstimator
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

class FileUtilsFormatTest {

    private lateinit var originalLocale: Locale

    @Before
    fun rememberLocale() {
        originalLocale = Locale.getDefault()
    }

    @After
    fun restoreLocale() {
        Locale.setDefault(originalLocale)
    }

    @Test
    fun formatCount_usesDefaultLocaleGroupingSeparator() {
        Locale.setDefault(Locale.US)
        assertEquals("12,345", FileUtils.formatCount(12345))

        Locale.setDefault(Locale.GERMANY)
        assertEquals("12.345", FileUtils.formatCount(12345))
    }

    @Test
    fun formatPercent_formatsFractionWithDefaultLocaleAndDecimals() {
        Locale.setDefault(Locale.US)
        assertEquals("50.0%", FileUtils.formatPercent(0.5))
        assertEquals("12.34%", FileUtils.formatPercent(0.1234, decimals = 2))
        assertEquals("100.0%", FileUtils.formatPercent(1.0))

        Locale.setDefault(Locale.GERMANY)
        // CLDR may insert a locale-specific (non-breaking) space before '%', so assert the parts.
        val germanHalf = FileUtils.formatPercent(0.5)
        assertTrue("Expected German decimal comma in: $germanHalf", germanHalf.contains("50,0"))
        assertTrue("Expected percent sign in: $germanHalf", germanHalf.endsWith("%"))
        val germanFraction = FileUtils.formatPercent(0.1234, decimals = 2)
        assertTrue("Expected two decimals with comma in: $germanFraction", germanFraction.contains("12,34"))
        assertTrue("Expected percent sign in: $germanFraction", germanFraction.endsWith("%"))
    }

    @Test
    fun formatPercent_clampsOutOfRangeFractions() {
        Locale.setDefault(Locale.US)
        assertEquals(FileUtils.formatPercent(0.0), FileUtils.formatPercent(-0.5))
        assertEquals("0.0%", FileUtils.formatPercent(-0.5))
        assertEquals(FileUtils.formatPercent(1.0), FileUtils.formatPercent(1.5))
        assertEquals("100.0%", FileUtils.formatPercent(1.5))
    }

    @Test
    fun formatDate_returnsNonEmptyLocaleFormattedStrings() {
        Locale.setDefault(Locale.US)
        val epochMs = 0L

        val dateOnly = FileUtils.formatDate(epochMs, includeTime = false)
        val dateWithTime = FileUtils.formatDate(epochMs, includeTime = true)

        assertTrue("Date-only formatting must not be empty", dateOnly.isNotEmpty())
        assertTrue("Date+time formatting must not be empty", dateWithTime.isNotEmpty())
        assertNotEquals("includeTime must change the output", dateOnly, dateWithTime)
    }

    @Test
    fun formatFileSize_withoutContext_handlesBytesAndLocaleDecimals() {
        assertEquals("0 B", FileUtils.formatFileSize(0L, null))
        assertEquals("0 B", FileUtils.formatFileSize(-1L, null))
        assertEquals("512 B", FileUtils.formatFileSize(512L, null))

        Locale.setDefault(Locale.US)
        val usSize = FileUtils.formatFileSize(1_500_000L, null)
        assertEquals("1.50 MB", usSize)

        Locale.setDefault(Locale.GERMANY)
        val germanSize = FileUtils.formatFileSize(1_500_000L, null)
        assertEquals("1,50 MB", germanSize)
        assertNotEquals(usSize, germanSize)
    }

    @Test
    fun scanEtaEstimator_formattedSpeedUsesDefaultLocaleDecimalSeparator() {
        assertEquals("1.0 MB/s", formattedSpeedUnder(Locale.US))
        assertEquals("1,0 MB/s", formattedSpeedUnder(Locale.GERMANY))
    }

    private fun formattedSpeedUnder(locale: Locale): String {
        Locale.setDefault(locale)
        val oneMb = 1024L * 1024L
        val estimator = ScanEtaEstimator(warmupMs = 0L)
        estimator.start(nowMs = 0L)
        // Steady 1 MB/s sample: 1 MiB over 1000 ms.
        estimator.update(
            currentBytes = oneMb,
            totalTargetBytes = 100L * oneMb,
            nowMs = 1000L
        )
        return estimator.getFormattedSpeed()
    }
}
