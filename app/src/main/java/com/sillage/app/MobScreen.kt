package com.sillage.app

import android.hardware.GeomagneticField
import android.location.Location
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun MobScreen(
    reading: InstrumentReading,
    position: MobPosition?,
    waitingForPosition: Boolean,
    storageError: String?,
    canRecord: Boolean,
    hasPreciseLocationPermission: Boolean,
    onRequestLocationPermission: () -> Unit,
    onNewMob: () -> Unit
) {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var confirmNewMob by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(500L)
        }
    }
    val currentTime = maxOf(now, SystemClock.elapsedRealtime())

    val latitude = reading.latitude
    val longitude = reading.longitude
    val currentPositionAvailable = hasPreciseLocationPermission &&
        isRecentMobTimestamp(
            reading.positionFixElapsedRealtimeMillis, currentTime, MOB_NAVIGATION_MAX_AGE_MILLIS
        ) &&
        latitude != null && latitude.isFinite() && latitude in -90.0..90.0 &&
        longitude != null && longitude.isFinite() && longitude in -180.0..180.0
    val currentAccuracy = if (currentPositionAvailable) {
        reading.positionAccuracyMeters?.takeIf { it.isFinite() && it >= 0f }
    } else {
        null
    }
    val result = if (position != null && currentPositionAvailable) {
        FloatArray(2).also {
            Location.distanceBetween(latitude, longitude, position.latitude, position.longitude, it)
        }
    } else {
        null
    }
    val headingDegrees = reading.headingDegrees
    val headingAvailable = headingDegrees != null &&
        isRecentMobTimestamp(
            reading.headingElapsedRealtimeMillis, currentTime, MOB_NAVIGATION_MAX_AGE_MILLIS
        )
    val directionUncertain = result != null &&
        mobDirectionIsUncertain(result[0], position?.accuracyMeters, currentAccuracy)
    val relativeBearing = if (result != null && headingAvailable && !directionUncertain &&
        latitude != null && longitude != null
    ) {
        val declination = GeomagneticField(
            latitude.toFloat(), longitude.toFloat(), 0f,
            reading.positionFixUnixMillis ?: System.currentTimeMillis()
        ).declination
        if (declination.isFinite() && result[1].isFinite()) {
            mobRelativeBearing(result[1].toDouble(), headingDegrees.toDouble(), declination.toDouble())
        } else {
            null
        }
    } else {
        null
    }

    if (confirmNewMob) {
        AlertDialog(
            onDismissRequest = { confirmNewMob = false },
            title = { Text("Record a new MoB position?") },
            text = {
                Text("The saved position will be replaced when a new GPS fix is recorded.")
            },
            confirmButton = {
                TextButton(onClick = { confirmNewMob = false; onNewMob() }) {
                    Text("Record new position")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmNewMob = false }) { Text("Cancel") }
            }
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        val landscape = maxWidth > maxHeight
        Column(modifier = Modifier.fillMaxSize()) {
            Text("MoB", style = MaterialTheme.typography.titleLarge)
            Text(
                "Call emergency services. This app does not send an alert and is not a rescue device.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
            if (landscape) {
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    MobDetails(
                        position, waitingForPosition, storageError, canRecord,
                        hasPreciseLocationPermission, currentAccuracy,
                        onRequestLocationPermission, { confirmNewMob = true },
                        Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())
                    )
                    MobGuidance(
                        position, result, relativeBearing, directionUncertain,
                        headingAvailable,
                        Modifier.weight(1f).fillMaxHeight()
                    )
                }
            } else {
                Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    MobDetails(
                        position, waitingForPosition, storageError, canRecord,
                        hasPreciseLocationPermission, currentAccuracy,
                        onRequestLocationPermission, { confirmNewMob = true },
                        Modifier.fillMaxWidth()
                    )
                    MobGuidance(
                        position, result, relativeBearing, directionUncertain,
                        headingAvailable,
                        Modifier.fillMaxWidth().height(220.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MobDetails(
    position: MobPosition?,
    waitingForPosition: Boolean,
    storageError: String?,
    canRecord: Boolean,
    hasPreciseLocationPermission: Boolean,
    currentAccuracy: Float?,
    onRequestLocationPermission: () -> Unit,
    onNewMob: () -> Unit,
    modifier: Modifier = Modifier
) {
    val locale = Locale.getDefault()
    Column(modifier = modifier.padding(end = 8.dp)) {
        if (storageError != null) {
            Text(storageError, color = MaterialTheme.colorScheme.error)
            if (!canRecord) Text("Restart the app to retry reading the saved position.")
        }
        if (waitingForPosition) {
            Text(
                if (position == null) {
                    "Waiting for a GPS fix. A delayed fix may not mark the incident position."
                } else {
                    "Waiting for a new GPS fix; the previous position remains active."
                },
                color = MaterialTheme.colorScheme.error
            )
        }
        if (!hasPreciseLocationPermission) {
            Text("Precise location permission is required.")
            Button(onClick = onRequestLocationPermission) { Text("Allow precise location") }
        }
        if (position != null) {
            val savedAt = Instant.ofEpochMilli(position.fixTimeMillis)
                .atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", locale))
            Text("GPS fix: $savedAt", style = MaterialTheme.typography.titleSmall)
            if (position.acquiredAfterActivation) {
                Text(
                    "Fix acquired after activation; it may not mark the incident position.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Text("Lat  ${formatCoordinate(position.latitude, true, locale)}")
            Text("Lon  ${formatCoordinate(position.longitude, false, locale)}")
            Text(
                "GPS accuracy: saved ${formatAccuracy(position.accuracyMeters, locale)}, " +
                    "current ${formatAccuracy(currentAccuracy, locale)}",
                style = MaterialTheme.typography.bodySmall
            )
            if (position.accuracyMeters == null || currentAccuracy == null) {
                Text(
                    "GPS accuracy is unavailable; guidance may be unreliable.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Text(
                "The saved position does not track the person or account for drift.",
                style = MaterialTheme.typography.bodySmall
            )
            if (canRecord && !waitingForPosition) {
                Button(onClick = onNewMob) { Text("New MoB") }
            }
        }
    }
}

private fun formatAccuracy(accuracy: Float?, locale: Locale): String =
    accuracy?.let { String.format(locale, "±%.0f m", it) } ?: "unknown"

@Composable
private fun MobGuidance(
    position: MobPosition?,
    result: FloatArray?,
    relativeBearing: Int?,
    directionUncertain: Boolean,
    headingAvailable: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (position == null) return@Column
        if (result == null || !result[0].isFinite()) {
            Text("Waiting for a recent GPS position", textAlign = TextAlign.Center)
            return@Column
        }
        val distance = result[0]
        val distanceText = if (distance < 1_000f) {
            String.format(Locale.getDefault(), "~%.0f m", distance)
        } else {
            String.format(Locale.getDefault(), "~%.2f nm", metersToNauticalMiles(distance.toDouble()))
        }
        Text("Distance $distanceText", style = MaterialTheme.typography.headlineSmall)
        when {
            directionUncertain -> Text(
                "Direction uncertain near the saved position (GPS accuracy).",
                textAlign = TextAlign.Center
            )
            !headingAvailable || relativeBearing == null -> Text(
                "Compass unavailable. Check the phone's compass.",
                textAlign = TextAlign.Center
            )
            else -> {
                Text("Hold phone flat; the arrow points relative to its top.", style = MaterialTheme.typography.bodySmall)
                BoxWithConstraints(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    MobArrow(relativeBearing, Modifier.size(minOf(maxWidth, maxHeight, 180.dp)))
                }
            }
        }
    }
}

@Composable
private fun MobArrow(relativeBearing: Int, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.error
    val outline = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(
        modifier = modifier.semantics {
            contentDescription = "Saved MoB position is $relativeBearing degrees clockwise from the phone's top"
        }
    ) {
        val radius = size.minDimension * 0.45f
        val direction = compassNeedleVector(relativeBearing)
        val side = Offset(-direction.y, direction.x)
        val tip = center + direction * radius * 0.8f
        val tail = center - direction * radius * 0.65f
        val base = center + direction * radius * 0.2f
        drawCircle(outline, radius = radius, style = Stroke(width = 2.dp.toPx()))
        drawLine(color, tail, tip, strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
        val arrowhead = Path().apply {
            moveTo(tip.x, tip.y)
            lineTo(base.x + side.x * radius * 0.24f, base.y + side.y * radius * 0.24f)
            lineTo(base.x - side.x * radius * 0.24f, base.y - side.y * radius * 0.24f)
            close()
        }
        drawPath(arrowhead, color)
    }
}
