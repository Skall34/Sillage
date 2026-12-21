package com.sillage.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

data class DailyWeather(
    val date: LocalDate,
    val weatherCode: Int?,
    val minimumTemperatureCelsius: Double?,
    val maximumTemperatureCelsius: Double?,
    val precipitationMillimeters: Double?,
    val maximumWindSpeedKph: Double?,
    val windDirectionsDegrees: List<Double?>
)

object OpenMeteoService {
    private const val ENDPOINT = "https://api.open-meteo.com/v1/forecast"
    private const val DAILY_FIELDS =
        "weather_code%2Ctemperature_2m_min%2Ctemperature_2m_max%2C" +
            "precipitation_sum%2Cwind_speed_10m_max"

    suspend fun fetchForecast(latitude: Double, longitude: Double): List<DailyWeather> =
        withContext(Dispatchers.IO) {
            val url = URL(
                "$ENDPOINT?latitude=$latitude&longitude=$longitude" +
                    "&daily=$DAILY_FIELDS&hourly=wind_direction_10m&timezone=auto&forecast_days=7"
            )
            val connection = url.openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                connection.setRequestProperty("Accept", "application/json")

                val responseCode = connection.responseCode
                if (responseCode !in 200..299) {
                    throw IOException("Weather service returned HTTP $responseCode")
                }

                val response = connection.inputStream.bufferedReader().use { it.readText() }
                parseForecast(response)
            } finally {
                connection.disconnect()
            }
        }
}

internal fun parseForecast(response: String): List<DailyWeather> {
    val root = JSONObject(response)
    val daily = root.getJSONObject("daily")
    val times = daily.getJSONArray("time")
    val dates = try {
        parseForecastDates((0 until times.length()).map { times.getString(it) })
    } catch (error: IllegalArgumentException) {
        throw JSONException("Invalid forecast dates: ${error.message}")
    }
    val codes = daily.getJSONArray("weather_code")
    val minimumTemperatures = daily.getJSONArray("temperature_2m_min")
    val maximumTemperatures = daily.getJSONArray("temperature_2m_max")
    val precipitation = daily.getJSONArray("precipitation_sum")
    val windSpeeds = daily.getJSONArray("wind_speed_10m_max")
    if (listOf(codes, minimumTemperatures, maximumTemperatures, precipitation, windSpeeds)
            .any { it.length() != dates.size }
    ) {
        throw JSONException("Forecast fields have inconsistent lengths")
    }
    val hourly = root.getJSONObject("hourly")
    val hourlyTimes = hourly.getJSONArray("time")
    val hourlyDirections = hourly.getJSONArray("wind_direction_10m")
    if (hourlyTimes.length() != hourlyDirections.length()) {
        throw JSONException("Hourly forecast fields have inconsistent lengths")
    }
    val hourlyWind = (0 until hourlyTimes.length()).map { index ->
        val time = try {
            LocalDateTime.parse(hourlyTimes.getString(index))
        } catch (error: DateTimeException) {
            throw JSONException("Invalid hourly forecast time: ${error.message}")
        }
        if (time.minute != 0 || time.second != 0 || time.nano != 0) {
            throw JSONException("Hourly forecast time is not on the hour")
        }
        val direction = hourlyDirections.nullableInt(index)
        if (direction != null && direction !in 0..360) {
            throw JSONException("Invalid hourly wind direction")
        }
        time to direction
    }
    val windDirections = sixHourWindDirections(dates, hourlyWind)
    return dates.mapIndexed { index, date ->
        DailyWeather(
            date = date,
            weatherCode = codes.nullableInt(index),
            minimumTemperatureCelsius = minimumTemperatures.nullableDouble(index),
            maximumTemperatureCelsius = maximumTemperatures.nullableDouble(index),
            precipitationMillimeters = precipitation.nullableDouble(index),
            maximumWindSpeedKph = windSpeeds.nullableDouble(index),
            windDirectionsDegrees = windDirections.getValue(date)
        )
    }
}

internal fun sixHourWindDirections(
    dates: List<LocalDate>,
    hourlyWind: List<Pair<LocalDateTime, Int?>>
): Map<LocalDate, List<Double?>> {
    val byDate = hourlyWind.groupBy { it.first.toLocalDate() }
    return dates.associateWith { date ->
        val samples = byDate[date].orEmpty()
        (0..3).map { slot ->
            val period = samples.filter { it.first.hour / 6 == slot }
            val complete = (slot * 6 until slot * 6 + 6).all { hour ->
                period.any { it.first.hour == hour }
            }
            if (complete) meanWindDirection(period.map { it.second }) else null
        }
    }
}

internal fun meanWindDirection(directions: List<Int?>): Double? {
    if (directions.isEmpty() || directions.any { it == null }) return null
    val radians = directions.filterNotNull().map { Math.toRadians(it.toDouble()) }
    val x = radians.sumOf(::cos)
    val y = radians.sumOf(::sin)
    if (hypot(x, y) < directions.size * 1e-6) return null
    return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
}

private fun JSONArray.nullableDouble(index: Int): Double? =
    if (isNull(index)) null else getDouble(index)

private fun JSONArray.nullableInt(index: Int): Int? =
    if (isNull(index)) null else getInt(index)

internal fun parseForecastDates(values: List<String>): List<LocalDate> {
    require(values.size == 7) { "Expected seven days" }
    val dates = try {
        values.map { LocalDate.parse(it) }
    } catch (error: DateTimeException) {
        throw IllegalArgumentException("Invalid date", error)
    }
    require(dates.zipWithNext().all { (first, second) -> first.plusDays(1) == second }) {
        "Forecast dates must be consecutive"
    }
    return dates
}

internal fun weatherDescription(code: Int): String = when (code) {
    0 -> "Clear sky"
    1 -> "Mainly clear"
    2 -> "Partly cloudy"
    3 -> "Overcast"
    45, 48 -> "Fog"
    51, 53, 55 -> "Drizzle"
    56, 57 -> "Freezing drizzle"
    61, 63, 65 -> "Rain"
    66, 67 -> "Freezing rain"
    71, 73, 75 -> "Snowfall"
    77 -> "Snow grains"
    80, 81, 82 -> "Rain showers"
    85, 86 -> "Snow showers"
    95 -> "Thunderstorm"
    96, 99 -> "Thunderstorm with hail"
    else -> "Unknown conditions"
}
