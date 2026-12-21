package com.sillage.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import org.json.JSONException
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val preferences = getSharedPreferences("settings", Context.MODE_PRIVATE)
        setContent {
            var darkMode by remember { mutableStateOf(preferences.getBoolean("dark_mode", false)) }
            val lightColors = remember { lightColorScheme() }
            val darkColors = remember { darkColorScheme() }
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !darkMode
                    isAppearanceLightNavigationBars = !darkMode
                }
            }
            MaterialTheme(colorScheme = if (darkMode) darkColors else lightColors) {
                SillageApp(
                    darkMode = darkMode,
                    onDarkModeChange = { enabled ->
                        preferences.edit().putBoolean("dark_mode", enabled).apply()
                        darkMode = enabled
                    }
                )
            }
        }
    }
}

private enum class AppScreen(val label: String) {
    Instruments("Instruments"),
    Map("Map"),
    Weather("Weather"),
    Settings("Settings"),
    MoB("MoB")
}

@androidx.compose.runtime.Composable
private fun SillageApp(darkMode: Boolean, onDarkModeChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val activity = context as Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val dataSource = remember { InstrumentDataSource(context) }
    val mobStore = remember { MobPositionStore(context) }
    val loadedMobPosition = remember(mobStore) {
        try {
            Result.success(mobStore.load())
        } catch (error: IOException) {
            Result.failure<MobPosition?>(error)
        }
    }
    var mobPosition by remember { mutableStateOf(loadedMobPosition.getOrNull()) }
    var mobStorageError by remember {
        mutableStateOf(
            loadedMobPosition.exceptionOrNull()?.let {
                "Unable to read the saved MoB position: ${it.message}"
            }
        )
    }
    var pendingMobCapture by rememberSaveable { mutableStateOf<Long?>(null) }
    var pendingPreviousFixTime by rememberSaveable { mutableStateOf<Long?>(null) }
    var reading by remember { mutableStateOf(InstrumentReading()) }
    var selectedScreen by rememberSaveable { mutableStateOf(AppScreen.Instruments) }
    var hasLocationPermission by remember {
        mutableStateOf(hasLocationPermission(activity))
    }
    var hasPreciseLocationPermission by remember {
        mutableStateOf(hasPreciseLocationPermission(activity))
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasLocationPermission = hasLocationPermission(activity)
        hasPreciseLocationPermission = hasPreciseLocationPermission(activity)
    }

    fun saveMobPosition(acquiredAfterActivation: Boolean) {
        val position = MobPosition(
            latitude = checkNotNull(reading.latitude),
            longitude = checkNotNull(reading.longitude),
            accuracyMeters = reading.positionAccuracyMeters?.takeIf { it.isFinite() && it >= 0f },
            fixTimeMillis = checkNotNull(reading.positionFixUnixMillis),
            acquiredAfterActivation = acquiredAfterActivation
        )
        pendingMobCapture = null
        pendingPreviousFixTime = null
        mobPosition = position
        try {
            mobStore.save(position)
            mobStorageError = null
        } catch (error: IOException) {
            mobStorageError =
                "Unable to save this MoB position; a restart may restore an older point: ${error.message}"
        }
    }

    fun requestMobCapture() {
        val now = SystemClock.elapsedRealtime()
        if (hasPreciseLocationPermission && canCaptureMobPosition(reading, now)) {
            saveMobPosition(acquiredAfterActivation = false)
        } else {
            pendingPreviousFixTime = mobPosition?.fixTimeMillis
            pendingMobCapture = now
        }
    }

    LaunchedEffect(
        selectedScreen, pendingMobCapture, pendingPreviousFixTime,
        mobPosition, reading, hasPreciseLocationPermission
    ) {
        val requestedAt = pendingMobCapture
        if (selectedScreen == AppScreen.MoB) {
            val now = SystemClock.elapsedRealtime()
            when {
                requestedAt == null && mobPosition == null && loadedMobPosition.isSuccess -> {
                    pendingPreviousFixTime = null
                    pendingMobCapture = now
                }
                requestedAt != null && pendingPreviousFixTime != mobPosition?.fixTimeMillis -> {
                    pendingMobCapture = null
                    pendingPreviousFixTime = null
                }
                requestedAt != null && requestedAt > now -> pendingMobCapture = now
                requestedAt != null && hasPreciseLocationPermission &&
                    canCaptureMobPosition(reading, now, requestedAt) -> {
                    saveMobPosition(acquiredAfterActivation = true)
                }
            }
        }
    }

    DisposableEffect(
        dataSource, lifecycleOwner, selectedScreen, hasLocationPermission, hasPreciseLocationPermission
    ) {
        fun startInstruments() {
            if (selectedScreen == AppScreen.Instruments ||
                selectedScreen == AppScreen.Weather || selectedScreen == AppScreen.MoB ||
                selectedScreen == AppScreen.Map
            ) {
                dataSource.start(locationIntervalMillis = if (selectedScreen == AppScreen.MoB) {
                    1_000L
                } else {
                    5_000L
                }) { reading = it }
            }
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    hasLocationPermission = hasLocationPermission(activity)
                    hasPreciseLocationPermission = hasPreciseLocationPermission(activity)
                    startInstruments()
                }
                Lifecycle.Event.ON_STOP -> dataSource.stop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            startInstruments()
        }

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            dataSource.stop()
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                AppScreen.values().forEach { screen ->
                    NavigationBarItem(
                        selected = selectedScreen == screen,
                        onClick = {
                            if (screen == AppScreen.MoB && selectedScreen != screen &&
                                mobPosition == null && pendingMobCapture == null &&
                                loadedMobPosition.isSuccess
                            ) {
                                requestMobCapture()
                                if (!hasPreciseLocationPermission) {
                                    permissionLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                    )
                                }
                            }
                            selectedScreen = screen
                        },
                        icon = {
                            if (screen == AppScreen.MoB) {
                                Text(
                                    screen.label,
                                    color = Color.White,
                                    modifier = Modifier
                                        .background(Color(0xFFB71C1C), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            } else {
                                NavigationIcon(screen)
                            }
                        },
                        colors = if (screen == AppScreen.MoB) {
                            NavigationBarItemDefaults.colors(indicatorColor = Color.Transparent)
                        } else {
                            NavigationBarItemDefaults.colors()
                        }
                    )
                }
            }
        }
    ) { contentPadding ->
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding),
            color = MaterialTheme.colorScheme.background
        ) {
            when (selectedScreen) {
                AppScreen.Instruments -> InstrumentsScreen(
                    reading = reading,
                    hasLocationPermission = hasLocationPermission,
                    onRequestLocationPermission = {
                        permissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                )
                AppScreen.Map -> MapScreen(
                    reading = reading,
                    mobPosition = mobPosition,
                    mobStorageError = mobStorageError,
                    hasLocationPermission = hasLocationPermission,
                    onRequestLocationPermission = {
                        permissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                )
                AppScreen.Weather -> WeatherScreen(
                    reading = reading,
                    hasLocationPermission = hasLocationPermission,
                    onRequestLocationPermission = {
                        permissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                )
                AppScreen.Settings -> SettingsScreen(darkMode, onDarkModeChange)
                AppScreen.MoB -> MobScreen(
                    reading = reading,
                    position = mobPosition,
                    waitingForPosition = pendingMobCapture != null,
                    storageError = mobStorageError,
                    canRecord = loadedMobPosition.isSuccess,
                    hasPreciseLocationPermission = hasPreciseLocationPermission,
                    onRequestLocationPermission = {
                        permissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    },
                    onNewMob = {
                        requestMobCapture()
                        if (!hasPreciseLocationPermission) {
                            permissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        }
                    }
                )
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun SettingsScreen(darkMode: Boolean, onDarkModeChange: (Boolean) -> Unit) {
    var showLegalInformation by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = showLegalInformation) { showLegalInformation = false }
    if (showLegalInformation) {
        LegalScreen(onBack = { showLegalInformation = false })
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Dark mode",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium
            )
            Switch(
                checked = darkMode,
                onCheckedChange = onDarkModeChange,
                modifier = Modifier.semantics { contentDescription = "Dark mode" }
            )
        }
        TextButton(onClick = { showLegalInformation = true }) {
            Text("Legal information")
        }
        Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
    }
}

@androidx.compose.runtime.Composable
private fun InstrumentsScreen(
    reading: InstrumentReading,
    hasLocationPermission: Boolean,
    onRequestLocationPermission: () -> Unit
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
    ) {
        if (maxHeight > maxWidth) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SpeedPanel(
                    reading, hasLocationPermission, onRequestLocationPermission,
                    Modifier.weight(1f).fillMaxWidth()
                )
                HeadingPanel(
                    reading, hasLocationPermission, portrait = true,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SpeedPanel(
                    reading, hasLocationPermission, onRequestLocationPermission,
                    Modifier.weight(1f).fillMaxHeight()
                )
                HeadingPanel(
                    reading, hasLocationPermission, portrait = false,
                    modifier = Modifier.weight(1f).fillMaxHeight()
                )
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun NavigationIcon(screen: AppScreen) {
    val color = LocalContentColor.current
    Canvas(
        Modifier.size(24.dp).semantics { contentDescription = screen.label }
    ) {
        scale(size.minDimension / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            when (screen) {
                AppScreen.Instruments -> {
                    drawArc(color, 150f, 240f, false, Offset(3f, 3f), Size(18f, 18f), style = stroke)
                    drawLine(color, Offset(12f, 14f), Offset(16.5f, 8.5f), 1.8f, cap = StrokeCap.Round)
                    drawCircle(color, 1.2f, Offset(12f, 14f))
                    drawLine(color, Offset(6.5f, 13f), Offset(7.6f, 12.8f), 1.5f, cap = StrokeCap.Round)
                    drawLine(color, Offset(12f, 6.5f), Offset(12f, 7.6f), 1.5f, cap = StrokeCap.Round)
                    drawLine(color, Offset(17.5f, 13f), Offset(16.4f, 12.8f), 1.5f, cap = StrokeCap.Round)
                }
                AppScreen.Map -> {
                    val map = Path().apply {
                        moveTo(3.5f, 5.5f)
                        lineTo(9f, 3.5f)
                        lineTo(15f, 5.5f)
                        lineTo(20.5f, 3.5f)
                        lineTo(20.5f, 18.5f)
                        lineTo(15f, 20.5f)
                        lineTo(9f, 18.5f)
                        lineTo(3.5f, 20.5f)
                        close()
                        moveTo(9f, 3.5f)
                        lineTo(9f, 18.5f)
                        moveTo(15f, 5.5f)
                        lineTo(15f, 20.5f)
                    }
                    drawPath(map, color, style = stroke)
                }
                AppScreen.Weather -> {
                    drawArc(color, 180f, 180f, false, Offset(12f, 4.5f), Size(7f, 7f), style = stroke)
                    drawLine(color, Offset(15.5f, 2f), Offset(15.5f, 3f), 1.8f, cap = StrokeCap.Round)
                    drawLine(color, Offset(20f, 3.5f), Offset(19.2f, 4.3f), 1.8f, cap = StrokeCap.Round)
                    drawLine(color, Offset(22f, 8f), Offset(21f, 8f), 1.8f, cap = StrokeCap.Round)
                    val cloud = Path().apply {
                        moveTo(7f, 20f)
                        cubicTo(4.5f, 20f, 3f, 18.3f, 3f, 16f)
                        cubicTo(3f, 13.8f, 4.7f, 12.1f, 6.9f, 12f)
                        cubicTo(7.4f, 9.7f, 9.3f, 8.5f, 11.5f, 8.5f)
                        cubicTo(14.1f, 8.5f, 16f, 10.3f, 16.3f, 12.6f)
                        cubicTo(18.9f, 12.2f, 21f, 13.9f, 21f, 16.2f)
                        cubicTo(21f, 18.4f, 19.3f, 20f, 17f, 20f)
                        close()
                    }
                    drawPath(cloud, color, style = stroke)
                }
                AppScreen.Settings -> {
                    val gear = Path().apply {
                        for (point in 0 until 32) {
                            val angle = Math.toRadians(point * 11.25 - 90.0)
                            val radius = if (point % 4 == 1 || point % 4 == 2) 9.5f else 7.5f
                            val x = 12f + radius * cos(angle).toFloat()
                            val y = 12f + radius * sin(angle).toFloat()
                            if (point == 0) moveTo(x, y) else lineTo(x, y)
                        }
                        close()
                    }
                    drawPath(gear, color, style = stroke)
                    drawCircle(color, 3f, Offset(12f, 12f), style = stroke)
                }
                AppScreen.MoB -> Unit
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun SpeedPanel(
    reading: InstrumentReading,
    hasLocationPermission: Boolean,
    onRequestLocationPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.SpaceEvenly,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            InstrumentValue(
                label = "Speed",
                value = reading.speedKnots?.let {
                    String.format(Locale.getDefault(), "%.1f kn", it)
                } ?: "Waiting for GPS",
                waitingForGps = reading.speedKnots == null
            )
            InstrumentValue(
                label = "Max speed",
                value = reading.runMetrics.maximumSpeedKnots?.let {
                    String.format(Locale.getDefault(), "%.1f kn", it)
                } ?: "--"
            )
            InstrumentValue(
                label = "Distance",
                value = String.format(
                    Locale.getDefault(),
                    "%.2f nm",
                    reading.runMetrics.distanceNauticalMiles
                )
            )
            if (!hasLocationPermission) {
                Button(onClick = onRequestLocationPermission) {
                    Text("Allow location")
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun HeadingPanel(
    reading: InstrumentReading,
    hasLocationPermission: Boolean,
    portrait: Boolean,
    modifier: Modifier = Modifier
) {
    OutlinedCard(modifier = modifier) {
        if (portrait) {
            Column(
                modifier = Modifier.fillMaxSize().padding(12.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CompassHeading(
                    reading.headingDegrees,
                    modifier = Modifier.weight(1f, fill = false).fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                PositionDisplay(reading, hasLocationPermission, Modifier.fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier.fillMaxSize().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CompassHeading(
                    reading.headingDegrees,
                    modifier = Modifier.weight(1f).fillMaxHeight()
                )
                PositionDisplay(reading, hasLocationPermission, Modifier.weight(1f))
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun CompassHeading(headingDegrees: Int?, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Heading", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        BoxWithConstraints(
            modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            CompassDial(
                headingDegrees = headingDegrees,
                modifier = Modifier.size(minOf(maxWidth, maxHeight, 200.dp))
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = headingDegrees?.let { "$it°" } ?: "Unavailable",
            style = MaterialTheme.typography.headlineSmall
        )
    }
}

@androidx.compose.runtime.Composable
private fun PositionDisplay(
    reading: InstrumentReading,
    hasLocationPermission: Boolean,
    modifier: Modifier = Modifier
) {
    val fixMillis = reading.positionFixElapsedRealtimeMillis
    var isFresh by remember(fixMillis) {
        mutableStateOf(gpsFixRemainingMillis(fixMillis, SystemClock.elapsedRealtime()) > 0L)
    }
    LaunchedEffect(fixMillis) {
        val remaining = gpsFixRemainingMillis(fixMillis, SystemClock.elapsedRealtime())
        isFresh = remaining > 0L
        if (remaining > 0L) {
            delay(remaining)
            isFresh = false
        }
    }

    val latitude = reading.latitude
    val longitude = reading.longitude
    Column(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        when {
            !hasLocationPermission -> Text("Location permission required")
            !isFresh || latitude == null || longitude == null -> Text("Waiting for GPS")
            !latitude.isFinite() || latitude !in -90.0..90.0 ||
                !longitude.isFinite() || longitude !in -180.0..180.0 ->
                Text("GPS position unavailable")
            else -> {
                Text(
                    text = "Lat  ${formatCoordinate(latitude, isLatitude = true, Locale.getDefault())}",
                    style = MaterialTheme.typography.bodyLarge,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "Lon  ${formatCoordinate(longitude, isLatitude = false, Locale.getDefault())}",
                    style = MaterialTheme.typography.bodyLarge,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun CompassDial(headingDegrees: Int?, modifier: Modifier = Modifier) {
    val dialColor = MaterialTheme.colorScheme.onSurfaceVariant
    val needleColor = MaterialTheme.colorScheme.primary
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = (size.minDimension / 2f - 2.dp.toPx()).coerceAtLeast(0f)
            drawCircle(color = dialColor, radius = radius, style = Stroke(width = 2.dp.toPx()))
            for (degrees in 0 until 360 step 30) {
                if (degrees % 90 != 0) {
                    val direction = compassNeedleVector(degrees)
                    drawLine(
                        color = dialColor,
                        start = center + direction * (radius * 0.88f),
                        end = center + direction * (radius * 0.96f),
                        strokeWidth = 1.dp.toPx()
                    )
                }
            }
            if (headingDegrees != null) {
                val direction = compassNeedleVector(headingDegrees)
                val side = Offset(-direction.y, direction.x)
                val tip = center + direction * (radius * 0.65f)
                val base = center - direction * (radius * 0.08f)
                drawLine(
                    color = dialColor,
                    start = center - direction * (radius * 0.5f),
                    end = center,
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round
                )
                val needle = Path().apply {
                    moveTo(tip.x, tip.y)
                    lineTo(base.x + side.x * radius * 0.12f, base.y + side.y * radius * 0.12f)
                    lineTo(base.x - side.x * radius * 0.12f, base.y - side.y * radius * 0.12f)
                    close()
                }
                drawPath(path = needle, color = needleColor)
                drawCircle(color = needleColor, radius = 3.dp.toPx())
            }
        }
        val labelStyle = MaterialTheme.typography.labelSmall
        Text("N", Modifier.align(Alignment.TopCenter).padding(top = 6.dp), style = labelStyle)
        Text("E", Modifier.align(Alignment.CenterEnd).padding(end = 6.dp), style = labelStyle)
        Text("S", Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp), style = labelStyle)
        Text("W", Modifier.align(Alignment.CenterStart).padding(start = 6.dp), style = labelStyle)
    }
}

internal fun compassNeedleVector(headingDegrees: Int): Offset {
    val radians = Math.toRadians(headingDegrees.toDouble())
    return Offset(sin(radians).toFloat(), -cos(radians).toFloat())
}

@androidx.compose.runtime.Composable
private fun WeatherScreen(
    reading: InstrumentReading,
    hasLocationPermission: Boolean,
    onRequestLocationPermission: () -> Unit
) {
    val latitude = if (hasLocationPermission) {
        reading.latitude?.let(::roundWeatherCoordinate)
    } else {
        null
    }
    val longitude = if (hasLocationPermission) {
        reading.longitude?.let(::roundWeatherCoordinate)
    } else {
        null
    }
    var refreshCount by remember { mutableStateOf(0) }
    var forecast by remember { mutableStateOf<List<DailyWeather>?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(latitude, longitude, refreshCount) {
        if (latitude == null || longitude == null) {
            forecast = null
            errorMessage = null
            isLoading = false
            return@LaunchedEffect
        }

        forecast = null
        errorMessage = null
        isLoading = true
        try {
            forecast = OpenMeteoService.fetchForecast(latitude, longitude)
        } catch (error: IOException) {
            errorMessage = error.message ?: "Unable to load weather forecast."
        } catch (error: JSONException) {
            errorMessage = "The weather service returned an invalid response."
        } finally {
            isLoading = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Open-Meteo - Blue: low / Green: favorable / Red: high. " +
                    "Not a safety assessment. Arrows point downwind; times are local.",
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                style = MaterialTheme.typography.bodySmall
            )
            if (hasLocationPermission && latitude != null && longitude != null) {
                Button(
                    onClick = { refreshCount++ },
                    enabled = !isLoading
                ) {
                    Text("Refresh")
                }
            }
        }
        when {
            !hasLocationPermission -> Button(onClick = onRequestLocationPermission) {
                Text("Allow location")
            }
            latitude == null || longitude == null -> Text("Waiting for GPS location...")
            isLoading -> CircularProgressIndicator()
            errorMessage != null -> Text(errorMessage!!)
            forecast != null -> {
                Spacer(Modifier.height(4.dp))
                ForecastGrid(forecast!!, modifier = Modifier.weight(1f))
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun ForecastGrid(forecast: List<DailyWeather>, modifier: Modifier = Modifier) {
    val locale = Locale.getDefault()
    val dailyCells = forecast.map { day ->
        DailyForecastCells(
            conditions = ForecastCell(day.weatherCode?.let(::weatherDescription) ?: "--"),
            minimum = ForecastCell(
                formatWeatherNumber(day.minimumTemperatureCelsius, locale),
                temperatureRating(day.minimumTemperatureCelsius)
            ),
            maximum = ForecastCell(
                formatWeatherNumber(day.maximumTemperatureCelsius, locale),
                temperatureRating(day.maximumTemperatureCelsius)
            ),
            precipitation = ForecastCell(
                formatWeatherNumber(day.precipitationMillimeters, locale),
                precipitationRating(day.precipitationMillimeters)
            ),
            wind = ForecastCell(
                formatWeatherNumber(day.maximumWindSpeedKph?.let(::kilometersPerHourToKnots), locale),
                windRating(day.maximumWindSpeedKph)
            )
        )
    }
    val rows = listOf(
        "Conditions" to dailyCells.map { it.conditions },
        "Temp min (°C)" to dailyCells.map { it.minimum },
        "Temp max (°C)" to dailyCells.map { it.maximum },
        "Precip. (mm)" to dailyCells.map { it.precipitation },
        "Wind max (kn)" to dailyCells.map { it.wind }
    )
    if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT) {
        PortraitForecastGrid(forecast, dailyCells, locale, modifier)
    } else {
        LandscapeForecastGrid(forecast, rows, locale, modifier)
    }
}

@androidx.compose.runtime.Composable
private fun LandscapeForecastGrid(
    forecast: List<DailyWeather>,
    rows: List<Pair<String, List<ForecastCell>>>,
    locale: Locale,
    modifier: Modifier = Modifier
) {
    val horizontalScroll = rememberScrollState()
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val fontScale = maxOf(1f, density.fontScale)
        val cellHeight = with(density) {
            (constraints.maxHeight / (rows.size + 2)).toDp()
        }.coerceIn(28.dp * fontScale, 40.dp * fontScale)
        val windCellHeight = maxOf(cellHeight, 36.dp * fontScale)
        val dayWidth = ((maxWidth - 121.dp) / forecast.size.coerceAtLeast(1))
            .coerceIn(96.dp * fontScale, 112.dp * fontScale)

        Column(modifier = Modifier.fillMaxSize()) {
            Row {
                GridCell("Day", cellHeight, isLabel = true)
                Row(modifier = Modifier.horizontalScroll(horizontalScroll)) {
                    forecast.forEach { day ->
                        GridCell(
                            formatForecastDate(day.date, locale),
                            cellHeight,
                            modifier = Modifier.width(dayWidth)
                        )
                    }
                }
            }
            Row(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Column {
                    rows.forEach { (label, _) -> GridCell(label, cellHeight, isLabel = true) }
                    GridCell(
                        "Wind dir. (6h)\n00 06 12 18",
                        windCellHeight,
                        isLabel = true,
                        maxLines = 2
                    )
                }
                Column(modifier = Modifier.horizontalScroll(horizontalScroll)) {
                    rows.forEach { (_, cells) ->
                        Row {
                            cells.forEach { cell ->
                                GridCell(
                                    cell.value, cellHeight, rating = cell.rating,
                                    modifier = Modifier.width(dayWidth)
                                )
                            }
                        }
                    }
                    Row {
                        forecast.forEach { day ->
                            WindDirectionsCell(
                                day.windDirectionsDegrees,
                                windCellHeight,
                                modifier = Modifier.width(dayWidth)
                            )
                        }
                    }
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun PortraitForecastGrid(
    forecast: List<DailyWeather>,
    dailyCells: List<DailyForecastCells>,
    locale: Locale,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val fontScale = maxOf(1f, LocalDensity.current.fontScale)
        val headerHeight = 48.dp * fontScale
        val cellHeight = ((maxHeight - headerHeight) / (forecast.size.coerceAtLeast(1) * 2))
            .coerceIn(28.dp * fontScale, 40.dp * fontScale)
        val tableWidth = maxOf(maxWidth, 360.dp * fontScale)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .horizontalScroll(rememberScrollState())
                .width(tableWidth)
        ) {
            Row {
                GridCell("Day", headerHeight, modifier = Modifier.weight(1.4f))
                GridCell("Sky", headerHeight, modifier = Modifier.weight(0.6f))
                GridCell("Min / Max\n(°C)", headerHeight, modifier = Modifier.weight(2f), maxLines = 2)
                GridCell("Precip.\n(mm)", headerHeight, modifier = Modifier.weight(0.9f), maxLines = 2)
                GridCell("Wind\nmax\n(kn)", headerHeight, modifier = Modifier.weight(0.9f), maxLines = 3)
            }
            forecast.forEachIndexed { index, day ->
                val cells = dailyCells[index]
                Row {
                    GridCell(
                        formatPortraitForecastDate(day.date, locale),
                        cellHeight * 2,
                        modifier = Modifier.weight(1.4f)
                    )
                    Column(modifier = Modifier.weight(4.4f)) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            GridCell(
                                weatherSymbol(day.weatherCode),
                                cellHeight,
                                modifier = Modifier.weight(0.6f),
                                description = day.weatherCode?.let(::weatherDescription)
                                    ?: "Weather unavailable"
                            )
                            GridCell(
                                cells.minimum.value, cellHeight, cells.minimum.rating,
                                modifier = Modifier.weight(1f)
                            )
                            GridCell(
                                cells.maximum.value, cellHeight, cells.maximum.rating,
                                modifier = Modifier.weight(1f)
                            )
                            GridCell(
                                cells.precipitation.value, cellHeight, cells.precipitation.rating,
                                modifier = Modifier.weight(0.9f)
                            )
                            GridCell(
                                cells.wind.value, cellHeight, cells.wind.rating,
                                modifier = Modifier.weight(0.9f)
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth()) {
                            windPeriods.forEachIndexed { slot, period ->
                                WindPeriodCell(
                                    period,
                                    day.windDirectionsDegrees[slot],
                                    cellHeight,
                                    Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class ForecastCell(val value: String, val rating: ForecastRating? = null)

private data class DailyForecastCells(
    val conditions: ForecastCell,
    val minimum: ForecastCell,
    val maximum: ForecastCell,
    val precipitation: ForecastCell,
    val wind: ForecastCell
)

private val windPeriods = listOf("00–06", "06–12", "12–18", "18–24")

@androidx.compose.runtime.Composable
private fun WindDirectionsCell(directions: List<Double?>, height: Dp, modifier: Modifier) {
    Row(
        modifier = modifier.height(height).padding(1.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        verticalAlignment = Alignment.CenterVertically
    ) {
        windPeriods.forEachIndexed { index, period ->
            WindDirectionArrow(directions[index], period, Modifier.weight(1f))
        }
    }
}

@androidx.compose.runtime.Composable
private fun WindPeriodCell(period: String, direction: Double?, height: Dp, modifier: Modifier) {
    Row(
        modifier = modifier.height(height).padding(1.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Text(period, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.width(4.dp))
        WindDirectionArrow(direction, period)
    }
}

internal fun windDestinationDegrees(fromDegrees: Double): Int =
    ((fromDegrees + 180.0).roundToInt() % 360 + 360) % 360

@androidx.compose.runtime.Composable
private fun WindDirectionArrow(fromDegrees: Double?, period: String, modifier: Modifier = Modifier) {
    val destination = fromDegrees?.let(::windDestinationDegrees)
    val description = if (destination == null) {
        "$period, wind direction unavailable"
    } else {
        "$period, wind toward $destination degrees"
    }
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = modifier.semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        if (destination == null) {
            Text("--", color = color, style = MaterialTheme.typography.bodySmall)
        } else {
            Canvas(Modifier.size(20.dp)) {
                val direction = compassNeedleVector(destination)
                val side = Offset(-direction.y, direction.x)
                val radius = size.minDimension * 0.38f
                val tip = center + direction * radius
                val tail = center - direction * radius
                val base = tip - direction * (radius * 0.65f)
                drawLine(color, tail, tip, strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                drawLine(
                    color, tip, base + side * (radius * 0.4f),
                    strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round
                )
                drawLine(
                    color, tip, base - side * (radius * 0.4f),
                    strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round
                )
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun GridCell(
    text: String,
    height: Dp,
    rating: ForecastRating? = null,
    isLabel: Boolean = false,
    modifier: Modifier = Modifier.width(if (isLabel) 120.dp else 112.dp),
    maxLines: Int = 1,
    description: String? = null
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val background = when (rating) {
        ForecastRating.Low, ForecastRating.Favorable, ForecastRating.High ->
            forecastRatingBackground(rating, isDark)
        null -> MaterialTheme.colorScheme.surfaceVariant
    }
    val foreground = if (rating == null) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        forecastRatingForeground(isDark)
    }
    Box(
        modifier = modifier
            .height(height)
            .padding(1.dp)
            .background(background)
            .padding(horizontal = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = foreground,
            modifier = if (description == null) Modifier else Modifier.clearAndSetSemantics {
                contentDescription = description
            },
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodySmall,
            lineHeight = 14.sp,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis
        )
    }
}

internal fun formatForecastDate(date: LocalDate, locale: Locale): String =
    date.format(DateTimeFormatter.ofPattern("EEE d MMM", locale))

internal fun formatPortraitForecastDate(date: LocalDate, locale: Locale): String =
    date.format(DateTimeFormatter.ofPattern("EEE d/MM", locale))

internal fun weatherSymbol(code: Int?): String = when (code) {
    0, 1 -> "☀"
    2 -> "⛅"
    3 -> "☁"
    45, 48 -> "🌫"
    51, 53, 55, 80, 81, 82 -> "🌦"
    56, 57, 66, 67 -> "🌧❄"
    61, 63, 65 -> "🌧"
    71, 73, 75, 77, 85, 86 -> "🌨"
    95, 96, 99 -> "⛈"
    null -> "--"
    else -> "?"
}

internal fun formatWeatherNumber(value: Double?, locale: Locale): String =
    value?.let { String.format(locale, "%.1f", it) } ?: "--"

internal fun kilometersPerHourToKnots(kph: Double): Double = kph / 1.852

private fun roundWeatherCoordinate(coordinate: Double): Double =
    (coordinate * 100).roundToInt() / 100.0

@androidx.compose.runtime.Composable
private fun InstrumentValue(label: String, value: String, waitingForGps: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        Text(
            text = value,
            textAlign = TextAlign.End,
            style = if (waitingForGps) {
                MaterialTheme.typography.bodyLarge
            } else {
                MaterialTheme.typography.displaySmall
            }
        )
    }
}

private fun hasLocationPermission(activity: Activity): Boolean =
    hasPreciseLocationPermission(activity) ||
        ContextCompat.checkSelfPermission(
            activity,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

private fun hasPreciseLocationPermission(activity: Activity): Boolean =
    ContextCompat.checkSelfPermission(
        activity,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
