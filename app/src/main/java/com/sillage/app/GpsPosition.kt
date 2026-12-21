package com.sillage.app

import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

internal const val GPS_FIX_MAX_AGE_MILLIS = 15_000L

internal fun gpsFixRemainingMillis(fixMillis: Long?, nowMillis: Long): Long {
    if (fixMillis == null || fixMillis <= 0L || fixMillis > nowMillis) return 0L
    return (GPS_FIX_MAX_AGE_MILLIS - (nowMillis - fixMillis)).coerceAtLeast(0L)
}

internal fun formatCoordinate(value: Double, isLatitude: Boolean, locale: Locale): String {
    val limit = if (isLatitude) 90.0 else 180.0
    require(value.isFinite() && abs(value) <= limit) { "Invalid coordinate" }

    val thousandthsOfMinutes = (abs(value) * 60_000).roundToLong()
    val degrees = thousandthsOfMinutes / 60_000
    val minutes = (thousandthsOfMinutes % 60_000) / 1_000
    val fraction = thousandthsOfMinutes % 1_000
    val negative = java.lang.Double.doubleToRawLongBits(value) < 0
    val hemisphere = if (isLatitude) {
        if (negative) "S" else "N"
    } else {
        if (negative) "W" else "E"
    }
    val degreeWidth = if (isLatitude) 2 else 3
    val decimalSeparator = DecimalFormatSymbols.getInstance(locale).decimalSeparator
    return String.format(
        locale,
        "%0${degreeWidth}d° %02d%c%03d′ %s",
        degrees,
        minutes,
        decimalSeparator,
        fraction,
        hemisphere
    )
}
