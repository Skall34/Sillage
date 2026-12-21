package com.sillage.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class InstrumentDataSourceTest {
    @Test
    fun convertsSpeedToKnots() {
        assertEquals(1.943844, metersPerSecondToKnots(1f), 0.000001)
    }

    @Test
    fun normalizesNegativeHeading() {
        assertEquals(270, normalizeHeading(Math.toRadians(-90.0)))
    }

    @Test
    fun wrapsFullCircleHeadingToNorth() {
        assertEquals(0, normalizeHeading(Math.toRadians(360.0)))
    }

    @Test
    fun compassNeedlePointsToCardinalHeadings() {
        val north = compassNeedleVector(0)
        val east = compassNeedleVector(90)
        val south = compassNeedleVector(180)
        val west = compassNeedleVector(270)

        assertEquals(0f, north.x, 0.00001f)
        assertEquals(-1f, north.y, 0.00001f)
        assertEquals(1f, east.x, 0.00001f)
        assertEquals(0f, east.y, 0.00001f)
        assertEquals(0f, south.x, 0.00001f)
        assertEquals(1f, south.y, 0.00001f)
        assertEquals(-1f, west.x, 0.00001f)
        assertEquals(0f, west.y, 0.00001f)
    }

    @Test
    fun runMetricsTrackMaximumSpeedAndAccumulateDistance() {
        val initial = RunMetrics()
        val afterFirstReading = initial.record(speedKnots = 4.0, distanceMeters = 0.0)
        val afterSecondReading = afterFirstReading.record(
            speedKnots = 7.5,
            distanceMeters = 1852.0
        )
        val afterSlowerReading = afterSecondReading.record(
            speedKnots = 5.0,
            distanceMeters = 926.0
        )

        assertEquals(7.5, afterSlowerReading.maximumSpeedKnots!!, 0.0)
        assertEquals(1.5, afterSlowerReading.distanceNauticalMiles, 0.000001)
    }

    @Test
    fun runMetricsKeepMaximumWhenSpeedIsUnavailable() {
        val metrics = RunMetrics(maximumSpeedKnots = 6.0).record(
            speedKnots = null,
            distanceMeters = 0.0
        )

        assertEquals(6.0, metrics.maximumSpeedKnots!!, 0.0)
    }

    @Test
    fun formatsCoordinatesWithHemisphereAndLocale() {
        assertEquals("48° 23.456′ N", formatCoordinate(48.0 + 23.456 / 60, true, Locale.US))
        assertEquals("004° 29.123′ W", formatCoordinate(-4.0 - 29.123 / 60, false, Locale.US))
        assertEquals("12° 30,000′ S", formatCoordinate(-12.5, true, Locale.FRANCE))
        assertEquals("180° 00.000′ E", formatCoordinate(180.0, false, Locale.US))
        assertEquals("00° 00.000′ N", formatCoordinate(0.0, true, Locale.US))
        assertEquals("000° 00.000′ W", formatCoordinate(-0.0, false, Locale.US))
    }

    @Test
    fun roundsMinutesIntoTheNextDegree() {
        assertEquals("49° 00.000′ N", formatCoordinate(48.0 + 59.9996 / 60, true, Locale.US))
        assertEquals("180° 00.000′ W", formatCoordinate(-179.999999, false, Locale.US))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidCoordinates() {
        formatCoordinate(90.1, true, Locale.US)
    }

    @Test
    fun gpsFixExpiresAtFifteenSecondsAndRejectsFutureOrMissingFixes() {
        assertEquals(0L, gpsFixRemainingMillis(null, 20_000L))
        assertEquals(0L, gpsFixRemainingMillis(0L, 20_000L))
        assertEquals(0L, gpsFixRemainingMillis(20_001L, 20_000L))
        assertEquals(15_000L, gpsFixRemainingMillis(20_000L, 20_000L))
        assertEquals(1L, gpsFixRemainingMillis(5_001L, 20_000L))
        assertEquals(0L, gpsFixRemainingMillis(5_000L, 20_000L))
        assertEquals(0L, gpsFixRemainingMillis(4_999L, 20_000L))
    }

    @Test
    fun mobCaptureRequiresARecentValidFixAfterAnyPendingRequest() {
        val reading = InstrumentReading(
            latitude = 48.0,
            longitude = -4.0,
            positionFixElapsedRealtimeMillis = 10_000L,
            positionFixUnixMillis = 1_000L
        )
        assertTrue(canCaptureMobPosition(reading, 11_999L, 10_000L))
        assertFalse(canCaptureMobPosition(reading, 12_000L))
        assertFalse(canCaptureMobPosition(reading, 9_999L))
        assertFalse(canCaptureMobPosition(reading, 11_000L, 10_001L))
        assertFalse(canCaptureMobPosition(reading.copy(latitude = Double.NaN), 11_000L))
        assertFalse(canCaptureMobPosition(reading.copy(longitude = 181.0), 11_000L))
        assertFalse(canCaptureMobPosition(reading.copy(positionFixUnixMillis = null), 11_000L))
    }

    @Test
    fun mobBearingUsesTrueNorthAndIsRelativeToPhoneHeading() {
        assertEquals(90, mobRelativeBearing(90.0, 0.0, 0.0))
        assertEquals(0, mobRelativeBearing(95.0, 90.0, 5.0))
        assertEquals(270, mobRelativeBearing(0.0, 90.0, 0.0))
        assertEquals(10, mobRelativeBearing(0.0, 355.0, -5.0))
    }

    @Test
    fun mobGuidanceRejectsStaleReadingsAndUncertainCloseDirections() {
        assertTrue(isRecentMobTimestamp(10_000L, 14_999L, MOB_NAVIGATION_MAX_AGE_MILLIS))
        assertFalse(isRecentMobTimestamp(10_000L, 15_000L, MOB_NAVIGATION_MAX_AGE_MILLIS))
        assertFalse(isRecentMobTimestamp(10_001L, 10_000L, MOB_NAVIGATION_MAX_AGE_MILLIS))
        assertTrue(mobDirectionIsUncertain(20f, 10f, 15f))
        assertTrue(mobDirectionIsUncertain(5f, null, null))
        assertFalse(mobDirectionIsUncertain(26f, 10f, 15f))
    }

    @Test
    fun describesOpenMeteoWeatherCodes() {
        assertEquals("Clear sky", weatherDescription(0))
        assertEquals("Thunderstorm with hail", weatherDescription(99))
        assertEquals("Unknown conditions", weatherDescription(-1))
    }
}
