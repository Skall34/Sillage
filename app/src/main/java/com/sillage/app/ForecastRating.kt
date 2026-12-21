package com.sillage.app

import androidx.compose.ui.graphics.Color

internal enum class ForecastRating {
    Low,
    Favorable,
    High
}

internal fun forecastRatingBackground(rating: ForecastRating, darkMode: Boolean): Color =
    when (rating) {
        ForecastRating.Low -> if (darkMode) Color(0xFF173B5C) else Color(0xFFD8EAFF)
        ForecastRating.Favorable -> if (darkMode) Color(0xFF1B442C) else Color(0xFFD9F2D9)
        ForecastRating.High -> if (darkMode) Color(0xFF582831) else Color(0xFFFFDADA)
    }

internal fun forecastRatingForeground(darkMode: Boolean): Color =
    if (darkMode) Color(0xFFF4F4F4) else Color(0xFF17201B)

internal fun temperatureRating(celsius: Double?): ForecastRating? = when {
    celsius == null -> null
    celsius < 10.0 -> ForecastRating.Low
    celsius <= 25.0 -> ForecastRating.Favorable
    else -> ForecastRating.High
}

internal fun windRating(kph: Double?): ForecastRating? = when {
    kph == null -> null
    kph < 9.0 -> ForecastRating.Low
    kph <= 37.0 -> ForecastRating.Favorable
    else -> ForecastRating.High
}

internal fun precipitationRating(millimeters: Double?): ForecastRating? = when {
    millimeters == null -> null
    millimeters == 0.0 -> ForecastRating.Favorable
    millimeters <= 5.0 -> ForecastRating.Low
    else -> ForecastRating.High
}
