package com.mobulum.evchargers.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.util.Log
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mobulum.evchargers.AppContainer
import com.mobulum.evchargers.BuildConfig
import com.mobulum.evchargers.R
import com.mobulum.evchargers.model.AvailabilityStatus
import com.mobulum.evchargers.model.BoundingBox
import com.mobulum.evchargers.model.ChargerStation
import com.mobulum.evchargers.model.ConnectorType
import com.mobulum.evchargers.model.LiveAvailability
import com.mobulum.evchargers.model.LivePointStatus
import com.mobulum.evchargers.model.VehicleProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource

private const val SOURCE_STATIONS = "ev-stations-source"
private const val LAYER_CLUSTERS = "ev-clusters"
private const val LAYER_CLUSTER_COUNT = "ev-cluster-count"
private const val LAYER_POINTS = "ev-points"
private const val SEARCH_DEBOUNCE_MS = 250L

private val MAP_POWER_FILTERS = listOf(22.0, 50.0, 150.0)
private val MAP_CONNECTOR_FILTERS = listOf(
    ConnectorType.CCS2,
    ConnectorType.TYPE2,
    ConnectorType.CHADEMO,
)

private fun checkLocationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    container: AppContainer,
    hasLocationPermission: Boolean,
    onRequestLocationPermission: () -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onOpenPacks: () -> Unit,
    onNavigateToStation: (ChargerStation) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val installedPacks by container.packManager.installedPacks.collectAsStateWithLifecycle()
    val profile by container.preferences.vehicleProfileFlow.collectAsStateWithLifecycle(
        initialValue = VehicleProfile(),
    )
    val favorites by container.preferences.favoritesFlow.collectAsStateWithLifecycle(
        initialValue = emptySet(),
    )

    var localHasPermission by remember { mutableStateOf(hasLocationPermission || checkLocationPermission(context)) }
    LaunchedEffect(hasLocationPermission) {
        localHasPermission = hasLocationPermission || checkLocationPermission(context)
    }
    LifecycleResumeEffect(Unit) {
        localHasPermission = checkLocationPermission(context)
        onPauseOrDispose {}
    }

    var activeConnectorMask by remember(profile.connectorMask) { mutableIntStateOf(profile.connectorMask) }
    var activeMinPower by remember(profile.minPowerKw) { mutableDoubleStateOf(profile.minPowerKw) }
    var searchQuery by remember { mutableStateOf("") }
    var visibleStations by remember { mutableStateOf<List<ChargerStation>>(emptyList()) }
    var selectedStation by remember { mutableStateOf<ChargerStation?>(null) }
    var selectedLive by remember { mutableStateOf<Map<Long, LivePointStatus>>(emptyMap()) }
    var loadingLive by remember { mutableStateOf(false) }

    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleReady by remember { mutableStateOf(false) }

    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
        }
    }
    val lifecycleState = remember {
        object {
            var isStarted = false
            var isResumed = false
            var isDestroyed = false
        }
    }
    val reloadHolder = remember {
        object {
            var job: Job? = null
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            if (lifecycleState.isDestroyed) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_START -> {
                    mapView.onStart()
                    lifecycleState.isStarted = true
                }
                Lifecycle.Event.ON_RESUME -> {
                    mapView.onResume()
                    lifecycleState.isResumed = true
                }
                Lifecycle.Event.ON_PAUSE -> {
                    if (lifecycleState.isResumed) {
                        mapView.onPause()
                        lifecycleState.isResumed = false
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    if (lifecycleState.isStarted) {
                        mapView.onStop()
                        lifecycleState.isStarted = false
                    }
                }
                Lifecycle.Event.ON_DESTROY -> {
                    if (lifecycleState.isResumed) {
                        mapView.onPause()
                        lifecycleState.isResumed = false
                    }
                    if (lifecycleState.isStarted) {
                        mapView.onStop()
                        lifecycleState.isStarted = false
                    }
                    if (!lifecycleState.isDestroyed) {
                        lifecycleState.isDestroyed = true
                        mapView.onDestroy()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            reloadHolder.job?.cancel()
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (!lifecycleState.isDestroyed) {
                if (lifecycleState.isResumed) {
                    mapView.onPause()
                    lifecycleState.isResumed = false
                }
                if (lifecycleState.isStarted) {
                    mapView.onStop()
                    lifecycleState.isStarted = false
                }
                lifecycleState.isDestroyed = true
                mapView.onDestroy()
            }
        }
    }

    fun reloadStationsForCamera(map: MapLibreMap, debounceMs: Long = 0L) {
        reloadHolder.job?.cancel()
        val querySnapshot = searchQuery.trim()
        val maskSnapshot = activeConnectorMask
        val minPowerSnapshot = activeMinPower

        reloadHolder.job = scope.launch {
            if (debounceMs > 0L) {
                delay(debounceMs)
            }
            if (lifecycleState.isDestroyed) return@launch

            val loaded = if (querySnapshot.length >= 2) {
                container.stationRepository.search(
                    query = querySnapshot,
                    connectorMask = maskSnapshot,
                    minPowerKw = minPowerSnapshot,
                    limit = 200,
                ).map { it.station }
            } else {
                val region = map.projection.visibleRegion.latLngBounds
                val box = BoundingBox(
                    minLng = region.longitudeWest,
                    minLat = region.latitudeSouth,
                    maxLng = region.longitudeEast,
                    maxLat = region.latitudeNorth,
                )
                container.stationRepository.findInBounds(
                    box = box,
                    connectorMask = maskSnapshot,
                    minPowerKw = minPowerSnapshot,
                    limit = 500,
                )
            }

            val geoJson = withContext(Dispatchers.Default) { buildGeoJson(loaded) }
            if (lifecycleState.isDestroyed) return@launch

            visibleStations = loaded
            val currentStyle = map.style
            val loadedFlag = currentStyle?.isFullyLoaded == true
            if (BuildConfig.DEBUG) {
                Log.d(
                    "EvMap",
                    "Loaded ${loaded.size} stations (styleLoaded=$loadedFlag, mask=$maskSnapshot, minKw=$minPowerSnapshot)",
                )
            }
            if (loadedFlag) {
                currentStyle?.getSourceAs<GeoJsonSource>(SOURCE_STATIONS)?.setGeoJson(geoJson)
            }
        }
    }

    LaunchedEffect(activeConnectorMask, activeMinPower, installedPacks, searchQuery) {
        val map = mapRef ?: return@LaunchedEffect
        if (!styleReady) return@LaunchedEffect
        reloadStationsForCamera(
            map = map,
            debounceMs = if (searchQuery.isNotEmpty()) SEARCH_DEBOUNCE_MS else 0L,
        )
    }

    LaunchedEffect(selectedStation) {
        val st = selectedStation
        selectedLive = emptyMap()
        if (st == null || st.source != "pl" || st.points.isEmpty()) {
            loadingLive = false
            return@LaunchedEffect
        }
        loadingLive = true
        selectedLive = container.liveStatusClient.fetchStatuses("pl", st.points.map { it.id })
        loadingLive = false
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                mapView.getMapAsync { map ->
                    if (lifecycleState.isDestroyed) return@getMapAsync
                    mapRef = map
                    map.cameraPosition = CameraPosition.Builder()
                        .target(LatLng(52.2297, 21.0122))
                        .zoom(6.0)
                        .build()

                    scope.launch {
                        val initialPos = withContext(Dispatchers.IO) {
                            container.locationProvider.getLastKnownLocation()
                        }
                        if (initialPos != null && !lifecycleState.isDestroyed) {
                            map.cameraPosition = CameraPosition.Builder()
                                .target(LatLng(initialPos.lat, initialPos.lng))
                                .zoom(11.5)
                                .build()
                        }
                    }

                    map.setStyle(Style.Builder().fromUri(BuildConfig.DEFAULT_MAP_STYLE_URL)) { style ->
                        if (lifecycleState.isDestroyed) return@setStyle
                        val options = GeoJsonOptions()
                            .withCluster(true)
                            .withClusterMaxZoom(12)
                            .withClusterRadius(48)

                        style.addSource(GeoJsonSource(SOURCE_STATIONS, buildGeoJson(emptyList()), options))

                        style.addLayer(
                            CircleLayer(LAYER_CLUSTERS, SOURCE_STATIONS).apply {
                                setFilter(Expression.has("point_count"))
                                setProperties(
                                    PropertyFactory.circleColor(Color.parseColor("#059669")),
                                    PropertyFactory.circleRadius(18f),
                                    PropertyFactory.circleStrokeColor(Color.WHITE),
                                    PropertyFactory.circleStrokeWidth(2f),
                                )
                            },
                        )

                        style.addLayer(
                            SymbolLayer(LAYER_CLUSTER_COUNT, SOURCE_STATIONS).apply {
                                setFilter(Expression.has("point_count"))
                                setProperties(
                                    PropertyFactory.textField(Expression.toString(Expression.get("point_count"))),
                                    PropertyFactory.textFont(arrayOf("Noto Sans Regular")),
                                    PropertyFactory.textSize(12f),
                                    PropertyFactory.textColor(Color.WHITE),
                                )
                            },
                        )

                        style.addLayer(
                            CircleLayer(LAYER_POINTS, SOURCE_STATIONS).apply {
                                setFilter(Expression.not(Expression.has("point_count")))
                                setProperties(
                                    PropertyFactory.circleColor(
                                        Expression.step(
                                            Expression.get("kw"),
                                            Expression.color(Color.parseColor("#06B6D4")),
                                            Expression.stop(50, Expression.color(Color.parseColor("#10B981"))),
                                            Expression.stop(150, Expression.color(Color.parseColor("#2563EB"))),
                                        ),
                                    ),
                                    PropertyFactory.circleRadius(8f),
                                    PropertyFactory.circleStrokeColor(Color.WHITE),
                                    PropertyFactory.circleStrokeWidth(2f),
                                )
                            },
                        )

                        styleReady = true
                        reloadStationsForCamera(map)
                    }

                    map.addOnCameraIdleListener { reloadStationsForCamera(map) }

                    map.addOnMapClickListener { latLng ->
                        val screenPt = map.projection.toScreenLocation(latLng)
                        val features = map.queryRenderedFeatures(screenPt, LAYER_POINTS)
                        val first = features.firstOrNull()
                        if (first != null && first.hasProperty("id") && first.hasProperty("source")) {
                            val id = first.getNumberProperty("id").toLong()
                            val src = first.getStringProperty("source")
                            selectedStation = visibleStations.firstOrNull { it.id == id && it.source == src }
                            true
                        } else {
                            false
                        }
                    }
                }
                mapView
            },
        )

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(12.dp),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            tonalElevation = 4.dp,
            shadowElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.search_placeholder)) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                )

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = activeMinPower == 0.0 && activeConnectorMask == ConnectorType.ALL_MASK,
                        onClick = {
                            activeMinPower = 0.0
                            activeConnectorMask = ConnectorType.ALL_MASK
                        },
                        label = { Text(stringResource(R.string.car_preset_all)) },
                    )
                    MAP_POWER_FILTERS.forEach { kw ->
                        FilterChip(
                            selected = activeMinPower == kw,
                            onClick = { activeMinPower = if (activeMinPower == kw) 0.0 else kw },
                            label = { Text("≥${kw.toInt()} kW") },
                        )
                    }
                    MAP_CONNECTOR_FILTERS.forEach { conn ->
                        val isSelected =
                            (activeConnectorMask and conn.bit) != 0 && activeConnectorMask != ConnectorType.ALL_MASK
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                activeConnectorMask = if (activeConnectorMask == conn.bit) {
                                    ConnectorType.ALL_MASK
                                } else {
                                    conn.bit
                                }
                            },
                            label = { Text(conn.label) },
                        )
                    }
                }

                if (installedPacks.isEmpty()) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.empty_packs_banner),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            Button(onClick = onOpenPacks) {
                                Text(stringResource(R.string.nav_packs))
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = {
                val granted = checkLocationPermission(context)
                localHasPermission = granted
                if (granted) {
                    scope.launch {
                        val loc = container.locationProvider.getCurrentLocation(3_000L)
                        if (loc != null && !lifecycleState.isDestroyed) {
                            mapRef?.animateCamera(
                                CameraUpdateFactory.newLatLngZoom(LatLng(loc.lat, loc.lng), 12.5),
                            )
                        }
                    }
                } else {
                    onRequestLocationPermission()
                }
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(bottom = contentPadding.calculateBottomPadding())
                .consumeWindowInsets(contentPadding)
                .navigationBarsPadding()
                .imePadding()
                .padding(16.dp),
        ) {
            Icon(Icons.Default.MyLocation, contentDescription = stringResource(R.string.action_my_location))
        }
    }

    val station = selectedStation
    if (station != null) {
        val isFav = favorites.contains(station.favoriteKey)
        val avail = LiveAvailability.summarize(station, selectedLive)

        ModalBottomSheet(onDismissRequest = { selectedStation = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(station.displayName, style = MaterialTheme.typography.titleLarge)
                        Text(station.formattedAddress, style = MaterialTheme.typography.bodyMedium)
                    }
                    IconButton(
                        onClick = {
                            scope.launch { container.preferences.toggleFavorite(station.favoriteKey) }
                        },
                    ) {
                        Icon(
                            imageVector = if (isFav) Icons.Default.Star else Icons.Default.StarBorder,
                            contentDescription = stringResource(R.string.action_favorite),
                        )
                    }
                }

                Text(
                    text = ConnectorType.formatSummary(station.connectorMask, station.maxPowerKw) +
                        " · ${station.pointsCount} pts · ${station.source.uppercase()}",
                    style = MaterialTheme.typography.bodyLarge,
                )

                if (loadingLive) {
                    CircularProgressIndicator()
                } else if (avail != null) {
                    Text(
                        text = buildString {
                            append(stringResource(R.string.car_live_free, avail.available, avail.total))
                            if (!avail.samplePrice.isNullOrBlank()) {
                                append(" · ")
                                append(avail.samplePrice)
                            }
                        },
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }

                station.points.take(6).forEach { pt ->
                    val live = selectedLive[pt.id]
                    val statusText = when (live?.status ?: AvailabilityStatus.parse(pt.status)) {
                        AvailabilityStatus.AVAILABLE -> stringResource(R.string.status_available)
                        AvailabilityStatus.OCCUPIED -> stringResource(R.string.status_occupied)
                        AvailabilityStatus.OUT_OF_ORDER -> stringResource(R.string.status_out_of_order)
                        AvailabilityStatus.UNKNOWN -> stringResource(R.string.status_unknown)
                    }
                    val priceText = live?.price ?: pt.price
                    Text(
                        text = listOfNotNull(
                            pt.name?.takeIf { it.isNotBlank() } ?: "#${pt.id}",
                            statusText,
                            priceText,
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = { onNavigateToStation(station) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.Directions, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.action_navigate))
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

private fun buildGeoJson(stations: List<ChargerStation>): String {
    val features = JSONArray()
    for (s in stations) {
        val geometry = JSONObject()
            .put("type", "Point")
            .put("coordinates", JSONArray().put(s.lng).put(s.lat))
        val props = JSONObject()
            .put("id", s.id)
            .put("source", s.source)
            .put("kw", s.maxPowerKw)
        features.put(
            JSONObject()
                .put("type", "Feature")
                .put("geometry", geometry)
                .put("properties", props),
        )
    }
    return JSONObject()
        .put("type", "FeatureCollection")
        .put("features", features)
        .toString()
}
