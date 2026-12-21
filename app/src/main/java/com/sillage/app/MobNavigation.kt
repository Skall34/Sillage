package com.sillage.app

import android.content.Context
import android.util.AtomicFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

internal const val MOB_CAPTURE_MAX_AGE_MILLIS = 2_000L
internal const val MOB_NAVIGATION_MAX_AGE_MILLIS = 5_000L

internal data class MobPosition(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float?,
    val fixTimeMillis: Long,
    val acquiredAfterActivation: Boolean
)

internal fun isRecentMobTimestamp(timestamp: Long?, now: Long, maximumAge: Long): Boolean =
    timestamp != null && timestamp > 0L && timestamp <= now && now - timestamp < maximumAge

internal fun canCaptureMobPosition(
    reading: InstrumentReading,
    now: Long,
    notBefore: Long = 0L
): Boolean {
    val timestamp = reading.positionFixElapsedRealtimeMillis
    val latitude = reading.latitude
    val longitude = reading.longitude
    return isRecentMobTimestamp(timestamp, now, MOB_CAPTURE_MAX_AGE_MILLIS) &&
        timestamp != null && timestamp >= notBefore &&
        latitude != null && latitude.isFinite() && latitude in -90.0..90.0 &&
        longitude != null && longitude.isFinite() && longitude in -180.0..180.0 &&
        reading.positionFixUnixMillis != null && reading.positionFixUnixMillis > 0L
}

internal fun mobRelativeBearing(trueBearing: Double, magneticHeading: Double, declination: Double): Int {
    val relative = trueBearing - magneticHeading - declination
    return ((relative.roundToInt() % 360) + 360) % 360
}

internal fun mobDirectionIsUncertain(
    distanceMeters: Float,
    targetAccuracyMeters: Float?,
    currentAccuracyMeters: Float?
): Boolean {
    val uncertainty = (targetAccuracyMeters ?: 0f) + (currentAccuracyMeters ?: 0f)
    return distanceMeters <= max(5f, uncertainty)
}

internal class MobPositionStore(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "mob-position"))

    fun load(): MobPosition? {
        val input = try {
            file.openRead()
        } catch (error: FileNotFoundException) {
            if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return null
            throw error
        }
        return DataInputStream(input).use { data ->
            if (data.readInt() != 1) throw IOException("Unsupported MoB position format")
            val latitude = data.readDouble()
            val longitude = data.readDouble()
            val accuracy = data.readFloat()
            val time = data.readLong()
            val delayed = data.readBoolean()
            if (!latitude.isFinite() || latitude !in -90.0..90.0 ||
                !longitude.isFinite() || longitude !in -180.0..180.0 ||
                !accuracy.isFinite() || (accuracy < 0f && accuracy != -1f) || time <= 0L
            ) {
                throw IOException("Invalid saved MoB position")
            }
            MobPosition(latitude, longitude, accuracy.takeIf { it >= 0f }, time, delayed)
        }
    }

    fun save(position: MobPosition) {
        val output = file.startWrite()
        try {
            val data = DataOutputStream(output)
            data.writeInt(1)
            data.writeDouble(position.latitude)
            data.writeDouble(position.longitude)
            data.writeFloat(position.accuracyMeters ?: -1f)
            data.writeLong(position.fixTimeMillis)
            data.writeBoolean(position.acquiredAfterActivation)
            data.flush()
            file.finishWrite(output)
        } catch (error: IOException) {
            file.failWrite(output)
            throw error
        }
    }
}
