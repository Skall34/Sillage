package com.sillage.app

import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

class ForecastTest {
    @Test
    fun acceptsSevenConsecutiveDaysAcrossMonthBoundary() {
        val dates = (0..6).map { LocalDate.of(2026, 12, 29).plusDays(it.toLong()).toString() }

        assertEquals(LocalDate.of(2027, 1, 4), parseForecastDates(dates).last())
    }

    @Test
    fun rejectsIncompleteNonconsecutiveOrInvalidDates() {
        val dates = (0..6).map { LocalDate.of(2026, 12, 21).plusDays(it.toLong()).toString() }

        assertThrows(IllegalArgumentException::class.java) { parseForecastDates(dates.dropLast(1)) }
        assertThrows(IllegalArgumentException::class.java) {
            parseForecastDates(dates.dropLast(1) + dates[5])
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseForecastDates(dates.dropLast(1) + "not-a-date")
        }
    }

    @Test
    fun ratesTemperatureAndWindAtThresholds() {
        assertEquals(ForecastRating.Low, temperatureRating(9.9))
        assertEquals(ForecastRating.Favorable, temperatureRating(10.0))
        assertEquals(ForecastRating.Favorable, temperatureRating(25.0))
        assertEquals(ForecastRating.High, temperatureRating(25.1))
        assertEquals(ForecastRating.Low, windRating(8.9))
        assertEquals(ForecastRating.Favorable, windRating(9.0))
        assertEquals(ForecastRating.Favorable, windRating(37.0))
        assertEquals(ForecastRating.High, windRating(37.1))
        assertEquals(null, temperatureRating(null))
        assertEquals(null, windRating(null))
    }

    @Test
    fun ratesPrecipitationAtThresholds() {
        assertEquals(ForecastRating.Favorable, precipitationRating(0.0))
        assertEquals(ForecastRating.Low, precipitationRating(0.1))
        assertEquals(ForecastRating.Low, precipitationRating(5.0))
        assertEquals(ForecastRating.High, precipitationRating(5.1))
        assertEquals(null, precipitationRating(null))
    }

    @Test
    fun formatsGridValuesWithoutUnitsAndDatesWithoutYears() {
        assertEquals("12.5", formatWeatherNumber(12.5, Locale.US))
        assertEquals("--", formatWeatherNumber(null, Locale.US))
        assertEquals("Mon 21 Dec", formatForecastDate(LocalDate.of(2026, 12, 21), Locale.US))
        assertEquals("Mon 21/12", formatPortraitForecastDate(LocalDate.of(2026, 12, 21), Locale.US))
        assertEquals("Fri 1/01", formatPortraitForecastDate(LocalDate.of(2027, 1, 1), Locale.US))
    }

    @Test
    fun portraitWeatherSymbolsCoverWeatherCodesAndMissingData() {
        assertEquals("☀", weatherSymbol(0))
        assertEquals("⛅", weatherSymbol(2))
        assertEquals("🌫", weatherSymbol(48))
        assertEquals("🌧❄", weatherSymbol(67))
        assertEquals("🌨", weatherSymbol(86))
        assertEquals("⛈", weatherSymbol(99))
        assertEquals("--", weatherSymbol(null))
        assertEquals("?", weatherSymbol(-1))
    }

    @Test
    fun convertsWindFromKilometersPerHourToKnots() {
        assertEquals(10.0, kilometersPerHourToKnots(18.52), 0.000001)
        assertEquals(0.0, kilometersPerHourToKnots(0.0), 0.0)
    }

    @Test
    fun averagesWindDirectionsAroundNorthAndRejectsUndefinedMeans() {
        assertEquals(0.0, meanWindDirection(listOf(350, 10))!!, 0.000001)
        assertEquals(90.0, meanWindDirection(listOf(80, 100))!!, 0.000001)
        assertNull(meanWindDirection(listOf(0, 180)))
        assertNull(meanWindDirection(emptyList()))
        assertNull(meanWindDirection(listOf(90, null)))
    }

    @Test
    fun groupsHourlyWindIntoSixHourPeriodsByLocalDay() {
        val firstDay = LocalDate.of(2026, 12, 21)
        val samples = (0..23).map { hour ->
            firstDay.atTime(hour, 0) to when (hour / 6) {
                0 -> 0
                1 -> 90
                2 -> 180
                else -> 270
            }
        } + listOf(firstDay.plusDays(1).atTime(0, 0) to 45)

        val result = sixHourWindDirections(listOf(firstDay, firstDay.plusDays(1)), samples)

        assertEquals(listOf(0.0, 90.0, 180.0, 270.0), result.getValue(firstDay))
        assertEquals(listOf(null, null, null, null), result.getValue(firstDay.plusDays(1)))
    }

    @Test
    fun windArrowsPointTowardTheDestination() {
        assertEquals(180, windDestinationDegrees(0.0))
        assertEquals(270, windDestinationDegrees(90.0))
        assertEquals(0, windDestinationDegrees(180.0))
        assertEquals(90, windDestinationDegrees(270.0))
        assertEquals(180, windDestinationDegrees(359.8))
    }

    @Test
    fun forecastColorsRemainReadableInBothThemes() {
        for (darkMode in listOf(false, true)) {
            val foreground = forecastRatingForeground(darkMode).luminance()
            for (rating in ForecastRating.values()) {
                val background = forecastRatingBackground(rating, darkMode).luminance()
                val contrast = (max(foreground, background) + 0.05f) /
                    (min(foreground, background) + 0.05f)
                assertTrue("Insufficient contrast for $rating (dark=$darkMode)", contrast >= 4.5f)
                if (darkMode) {
                    assertTrue("Dark forecast cell is too bright: $rating", background < 0.1f)
                }
            }
        }
    }
}
