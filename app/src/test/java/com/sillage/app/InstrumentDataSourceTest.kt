package com.sillage.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    fun headingSamplesAreLimitedToFivePerSecond() {
        assertTrue(headingSampleIsDue(null, 1_000_000_000L))
        assertFalse(headingSampleIsDue(1_000_000_000L, 1_199_999_999L))
        assertTrue(headingSampleIsDue(1_000_000_000L, 1_200_000_000L))
        assertFalse(headingSampleIsDue(1_000_000_000L, 999_999_999L))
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
    fun maximumSpeedRequiresTwoRecentConsistentFixesAndUsesTheLowerSpeed() {
        val filter = MaximumSpeedFilter()
        val first = maximumSpeedSample(speedKnots = 7.0, fixMillis = 10_000L)
        assertNull(filter.record(first, 10_000L))
        assertEquals(7.0, filter.record(first.copy(speedKnots = 12.0, fixElapsedRealtimeMillis = 15_000L), 15_000L)!!, 0.0)
        assertNull(filter.record(first.copy(speedKnots = 17.1, fixElapsedRealtimeMillis = 20_000L), 20_000L))
        assertEquals(16.0, filter.record(first.copy(speedKnots = 16.0, fixElapsedRealtimeMillis = 25_000L), 25_000L)!!, 0.0)
    }

    @Test
    fun isolatedSpeedSpikeDoesNotChangeMaximumOrDistanceAccumulation() {
        val filter = MaximumSpeedFilter()
        var metrics = RunMetrics()
        for ((time, speed) in listOf(10_000L to 6.0, 15_000L to 6.5, 20_000L to 30.0, 25_000L to 6.0)) {
            val maximum = filter.record(maximumSpeedSample(speedKnots = speed, fixMillis = time), time)
            metrics = metrics.record(maximum, 926.0)
        }
        assertEquals(6.0, metrics.maximumSpeedKnots!!, 0.0)
        assertEquals(2.0, metrics.distanceNauticalMiles, 0.000001)
    }

    @Test
    fun invalidOrImpreciseFixBreaksThePair() {
        val valid = maximumSpeedSample(fixMillis = 11_000L)
        val invalidSamples = listOf(
            valid.copy(speedKnots = null),
            valid.copy(speedKnots = -1.0),
            valid.copy(speedKnots = Double.NaN),
            valid.copy(positionAccuracyMeters = null),
            valid.copy(positionAccuracyMeters = -1.0),
            valid.copy(positionAccuracyMeters = 25.01),
            valid.copy(positionAccuracyMeters = Double.NaN),
            valid.copy(speedAccuracyKnots = null),
            valid.copy(speedAccuracyKnots = -1.0),
            valid.copy(speedAccuracyKnots = 1.01),
            valid.copy(speedAccuracyKnots = Double.POSITIVE_INFINITY),
            valid.copy(latitude = 91.0),
            valid.copy(longitude = Double.NaN),
            valid.copy(fixElapsedRealtimeMillis = 0L),
            valid.copy(fixElapsedRealtimeMillis = 11_001L)
        )
        for (invalid in invalidSamples) {
            val filter = MaximumSpeedFilter()
            assertNull(filter.record(valid.copy(fixElapsedRealtimeMillis = 10_000L), 10_000L))
            assertNull(filter.record(invalid, 11_000L))
            assertNull(filter.record(valid.copy(fixElapsedRealtimeMillis = 12_000L), 12_000L))
            assertEquals(6.0, filter.record(valid.copy(fixElapsedRealtimeMillis = 13_000L), 13_000L)!!, 0.0)
        }
    }

    @Test
    fun speedFilterRejectsOldDuplicateAndOutOfOrderFixes() {
        val valid = maximumSpeedSample(fixMillis = 10_000L)
        val filter = MaximumSpeedFilter()
        assertNull(filter.record(valid, 10_000L))
        assertNull(filter.record(valid, 10_000L))
        assertNull(filter.record(valid.copy(fixElapsedRealtimeMillis = 11_000L), 11_000L))
        assertNull(filter.record(valid, 11_000L))
        assertNull(filter.record(valid.copy(fixElapsedRealtimeMillis = 12_000L), 12_000L))
        assertNull(filter.record(valid.copy(fixElapsedRealtimeMillis = 27_000L), 27_000L))
        assertEquals(6.0, filter.record(valid.copy(fixElapsedRealtimeMillis = 28_000L), 28_000L)!!, 0.0)
        assertNull(filter.record(valid.copy(fixElapsedRealtimeMillis = 13_000L), 28_000L))
        assertNull(filter.record(valid.copy(fixElapsedRealtimeMillis = 29_000L), 29_000L))
    }

    @Test
    fun speedFilterResetBreaksPairButRetainsRunMetrics() {
        val filter = MaximumSpeedFilter()
        val sample = maximumSpeedSample(fixMillis = 10_000L)
        val metrics = RunMetrics(maximumSpeedKnots = 8.0, distanceNauticalMiles = 1.0)
        assertNull(filter.record(sample, 10_000L))
        filter.reset()
        val maximum = filter.record(sample.copy(fixElapsedRealtimeMillis = 11_000L), 11_000L)
        assertNull(maximum)
        val afterReset = metrics.record(maximum, 1852.0)
        assertEquals(8.0, afterReset.maximumSpeedKnots!!, 0.0)
        assertEquals(2.0, afterReset.distanceNauticalMiles, 0.0)
    }

    @Test
    fun speedFilterAcceptsAccuracyLimitsAndOneSecondUpdates() {
        val filter = MaximumSpeedFilter()
        val sample = maximumSpeedSample(fixMillis = 10_000L).copy(
            positionAccuracyMeters = 25.0,
            speedAccuracyKnots = 1.0
        )
        assertNull(filter.record(sample, 10_000L))
        assertEquals(6.0, filter.record(sample.copy(fixElapsedRealtimeMillis = 11_000L), 11_000L)!!, 0.0)
    }

    private fun maximumSpeedSample(speedKnots: Double? = 6.0, fixMillis: Long) =
        MaximumSpeedSample(
            speedKnots = speedKnots,
            positionAccuracyMeters = 10.0,
            speedAccuracyKnots = 0.5,
            latitude = 48.0,
            longitude = -4.0,
            fixElapsedRealtimeMillis = fixMillis
        )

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
