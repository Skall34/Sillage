package com.sillage.app

import android.os.SystemClock
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

private const val ONLINE_STYLE = "https://tiles.openfreemap.org/styles/liberty"
private const val SEAMARK_TILES = "https://tiles.openseamap.org/seamark/{z}/{x}/{y}.png"

@Composable
internal fun MapScreen(
    reading: InstrumentReading,
    mobPosition: MobPosition?,
    mobStorageError: String?,
    hasLocationPermission: Boolean,
    onRequestLocationPermission: () -> Unit
) {
    var fresh by remember { mutableStateOf(false) }
    LaunchedEffect(reading.positionFixElapsedRealtimeMillis, hasLocationPermission) {
        val remaining = if (hasLocationPermission) {
            gpsFixRemainingMillis(reading.positionFixElapsedRealtimeMillis, SystemClock.elapsedRealtime())
        } else 0L
        fresh = remaining > 0
        if (fresh) {
            delay(remaining)
            fresh = false
        }
    }
    val latitude = reading.latitude
    val longitude = reading.longitude
    val currentPosition = if (fresh && latitude != null && longitude != null &&
        latitude.isFinite() && latitude in -90.0..90.0 &&
        longitude.isFinite() && longitude in -180.0..180.0
    ) LatLng(latitude, longitude) else null

    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var mapError by remember { mutableStateOf<String?>(null) }
    var initiallyCentered by remember { mutableStateOf(false) }
    val currentPositionState by rememberUpdatedState(currentPosition)
    val mobPositionState by rememberUpdatedState(mobPosition)

    LaunchedEffect(map, currentPosition) {
        if (map != null && currentPosition != null && !initiallyCentered) {
            map?.moveCamera(CameraUpdateFactory.newLatLngZoom(currentPosition, 12.0))
            initiallyCentered = true
        }
        map?.style?.let { updateMapPoints(it, currentPosition, mobPosition) }
    }
    LaunchedEffect(map, mobPosition) {
        map?.style?.let { updateMapPoints(it, currentPosition, mobPosition) }
    }
    LaunchedEffect(map) {
        val activeMap = map ?: return@LaunchedEffect
        mapError = null
        activeMap.setStyle(Style.Builder().fromUri(ONLINE_STYLE)) { style ->
            val tiles = TileSet("2.2.0", SEAMARK_TILES)
            tiles.setMinZoom(8f)
            tiles.setMaxZoom(18f)
            style.addSource(RasterSource("seamarks", tiles, 256))
            style.addLayer(RasterLayer("seamarks", "seamarks"))
            addMapPoints(style)
            updateMapPoints(style, currentPositionState, mobPositionState)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Text(
            "Online: OpenFreeMap + OpenSeaMap.",
            modifier = Modifier.padding(horizontal = 8.dp),
            style = MaterialTheme.typography.labelSmall
        )
        Text(
            if (currentPosition == null) "GPS unavailable or stale · Red: MoB" else "Blue: GPS · Red: MoB",
            modifier = Modifier.padding(horizontal = 8.dp),
            style = MaterialTheme.typography.labelSmall
        )
        if (!hasLocationPermission) {
            TextButton(onClick = onRequestLocationPermission) { Text("Enable GPS") }
        }
        if (mapError != null || mobStorageError != null) {
            Text(
                listOfNotNull(mapError, mobStorageError).joinToString("\n"),
                modifier = Modifier.padding(horizontal = 8.dp),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelSmall
            )
        }
        NativeMap(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            onMapReady = { map = it },
            onMapFailure = { mapError = "Map failed to load: $it" }
        )
        Text(
            buildAnnotatedString {
                withLink(LinkAnnotation.Url("https://www.openstreetmap.org/copyright")) {
                    append("© OpenStreetMap")
                }
                append(" · ")
                withLink(LinkAnnotation.Url("https://openmaptiles.org/")) { append("© OpenMapTiles") }
                append(" · ")
                withLink(LinkAnnotation.Url("https://openseamap.org/index.php?id=faq&L=1")) {
                    append("© OpenSeaMap")
                }
            },
            modifier = Modifier.padding(horizontal = 8.dp),
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
private fun NativeMap(
    modifier: Modifier,
    onMapReady: (MapLibreMap) -> Unit,
    onMapFailure: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latestOnReady by rememberUpdatedState(onMapReady)
    val latestOnFailure by rememberUpdatedState(onMapFailure)
    val view = remember(context) {
        MapLibre.getInstance(context)
        MapView(context).apply {
            onCreate(null)
            addOnDidFailLoadingMapListener { latestOnFailure(it) }
            getMapAsync {
                it.setPrefetchesTiles(false)
                latestOnReady(it)
            }
        }
    }
    DisposableEffect(view, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStart()
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onResume()
        onDispose {
            lifecycle.removeObserver(observer)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStop()
            view.onDestroy()
        }
    }
    AndroidView(factory = { view }, modifier = modifier)
}

private fun addMapPoints(style: Style) {
    for ((id, color) in listOf("gps" to android.graphics.Color.BLUE, "mob" to android.graphics.Color.RED)) {
        style.addSource(GeoJsonSource(id, FeatureCollection.fromFeatures(emptyArray<Feature>())))
        style.addLayer(
            CircleLayer(id, id).withProperties(
                circleColor(color), circleRadius(8f), circleStrokeColor(android.graphics.Color.WHITE),
                circleStrokeWidth(2f)
            )
        )
    }
}

private fun updateMapPoints(style: Style, current: LatLng?, mob: MobPosition?) {
    fun update(id: String, latitude: Double?, longitude: Double?) {
        val features = if (latitude != null && longitude != null) {
            arrayOf(Feature.fromGeometry(Point.fromLngLat(longitude, latitude)))
        } else emptyArray()
        style.getSourceAs<GeoJsonSource>(id)?.setGeoJson(FeatureCollection.fromFeatures(features))
    }
    update("gps", current?.latitude, current?.longitude)
    update("mob", mob?.latitude, mob?.longitude)
}
