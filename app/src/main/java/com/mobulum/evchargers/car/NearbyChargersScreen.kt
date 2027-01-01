package com.mobulum.evchargers.car

import android.text.SpannableString
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarLocation
import androidx.car.app.model.Distance
import androidx.car.app.model.DistanceSpan
import androidx.car.app.model.ItemList
import androidx.car.app.model.Metadata
import androidx.car.app.model.Place
import androidx.car.app.model.PlaceListMapTemplate
import androidx.car.app.model.PlaceMarker
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.mobulum.evchargers.AppContainer
import com.mobulum.evchargers.R
import com.mobulum.evchargers.data.LiveStatusClient
import com.mobulum.evchargers.data.StationRepository
import com.mobulum.evchargers.model.CarFilterPreset
import com.mobulum.evchargers.model.ConnectorType
import com.mobulum.evchargers.model.GeoPoint
import com.mobulum.evchargers.model.LiveAvailability
import com.mobulum.evchargers.model.LivePointStatus
import com.mobulum.evchargers.model.StationWithDistance
import com.mobulum.evchargers.model.VehicleProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class NearbyChargersScreen(
    carContext: CarContext,
    private val stationRepository: StationRepository,
    private val liveStatusClient: LiveStatusClient?,
    private val locationProvider: suspend () -> GeoPoint?,
    private val loadProfile: suspend () -> VehicleProfile,
    private val loadFavorites: suspend () -> Set<String>,
    private val containerForNav: AppContainer? = null,
) : Screen(carContext), DefaultLifecycleObserver {

    constructor(carContext: CarContext, container: AppContainer) : this(
        carContext = carContext,
        stationRepository = container.stationRepository,
        liveStatusClient = container.liveStatusClient,
        locationProvider = {
            withContext(Dispatchers.IO) { container.locationProvider.getLastKnownLocation() }
        },
        loadProfile = { container.preferences.vehicleProfileFlow.first() },
        loadFavorites = { container.preferences.favoritesFlow.first() },
        containerForNav = container,
    )

    internal var currentPreset: CarFilterPreset = CarFilterPreset.PROFILE
        private set

    private var isLoading: Boolean = true
    private var hasAnyPack: Boolean = true
    private var anchor: GeoPoint? = null
    private var items: List<StationWithDistance> = emptyList()
    private var liveMap: Map<Long, LivePointStatus> = emptyMap()
    private var refreshJob: Job? = null

    init {
        lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        refresh()
    }

    internal fun cyclePreset() {
        currentPreset = currentPreset.next()
        refresh()
    }

    fun refresh() {
        refreshJob?.cancel()
        isLoading = true
        invalidate()
        refreshJob = lifecycleScope.launch {
            containerForNav?.packManager?.ensureLoaded()
            hasAnyPack = stationRepository.hasAnyInstalledPack()
            val pos = locationProvider()
                ?: containerForNav?.locationProvider?.getCurrentLocation(3_500L)
                ?: GeoPoint(52.2297, 21.0122) // Safe fallback (Warsaw) for DHU without GPS fix
            anchor = pos

            if (!hasAnyPack) {
                items = emptyList()
                liveMap = emptyMap()
                isLoading = false
                invalidate()
                return@launch
            }

            val profile = loadProfile()
            val loaded = when (currentPreset) {
                CarFilterPreset.PROFILE -> stationRepository.findNearby(
                    lat = pos.lat,
                    lng = pos.lng,
                    connectorMask = profile.effectiveConnectorMask,
                    minPowerKw = profile.minPowerKw,
                    limit = MAX_CAR_ITEMS,
                )
                CarFilterPreset.FAST_50 -> stationRepository.findNearby(
                    lat = pos.lat,
                    lng = pos.lng,
                    connectorMask = ConnectorType.ALL_MASK,
                    minPowerKw = 50.0,
                    limit = MAX_CAR_ITEMS,
                )
                CarFilterPreset.ULTRA_150 -> stationRepository.findNearby(
                    lat = pos.lat,
                    lng = pos.lng,
                    connectorMask = ConnectorType.ALL_MASK,
                    minPowerKw = 150.0,
                    limit = MAX_CAR_ITEMS,
                )
                CarFilterPreset.FAVORITES -> stationRepository.getFavorites(
                    favoriteKeys = loadFavorites(),
                    anchorLat = pos.lat,
                    anchorLng = pos.lng,
                ).take(MAX_CAR_ITEMS)
                CarFilterPreset.ALL -> stationRepository.findNearby(
                    lat = pos.lat,
                    lng = pos.lng,
                    connectorMask = ConnectorType.ALL_MASK,
                    minPowerKw = 0.0,
                    limit = MAX_CAR_ITEMS,
                )
            }.take(MAX_CAR_ITEMS)

            items = loaded
            liveMap = emptyMap()
            isLoading = false
            invalidate()

            // Asynchronously enrich PL stations with live availability/price
            val client = liveStatusClient ?: return@launch
            val plPointIds = loaded
                .filter { it.station.source == "pl" }
                .flatMap { it.station.points.map { pt -> pt.id } }
                .distinct()
                .take(LiveStatusClient.MAX_BATCH)
            if (plPointIds.isNotEmpty()) {
                val fetched = client.fetchStatuses("pl", plPointIds)
                if (fetched.isNotEmpty()) {
                    liveMap = fetched
                    invalidate()
                }
            }
        }
    }

    override fun onGetTemplate(): Template {
        val builder = PlaceListMapTemplate.Builder()
            .setTitle("${carContext.getString(R.string.app_name)} · ${presetLabel(currentPreset)}")
            .setHeaderAction(Action.APP_ICON)
            .setCurrentLocationEnabled(true)
            .setActionStrip(buildActionStrip())

        anchor?.let { pos ->
            builder.setAnchor(
                Place.Builder(CarLocation.create(pos.lat, pos.lng)).build(),
            )
        }

        if (isLoading) {
            return builder.setLoading(true).build()
        }

        val listBuilder = ItemList.Builder()
        if (!hasAnyPack) {
            listBuilder.setNoItemsMessage(carContext.getString(R.string.car_no_packs_message))
        } else if (items.isEmpty()) {
            listBuilder.setNoItemsMessage(carContext.getString(R.string.car_no_chargers_found))
        } else {
            for (entry in items.take(MAX_CAR_ITEMS)) {
                val s = entry.station
                val summary = ConnectorType.formatSummary(s.connectorMask, s.maxPowerKw)
                val avail = LiveAvailability.summarize(s, liveMap)
                val liveText = if (avail != null) {
                    val base = carContext.getString(R.string.car_live_free, avail.available, avail.total)
                    if (!avail.samplePrice.isNullOrBlank()) "$base · ${avail.samplePrice}" else base
                } else {
                    null
                }

                val distSpan = DistanceSpan.create(
                    Distance.create(
                        (entry.distanceMeters / 1000.0).coerceAtLeast(0.05),
                        Distance.UNIT_KILOMETERS,
                    ),
                )
                val line2 = SpannableString("  $summary").apply {
                    setSpan(distSpan, 0, 1, 0)
                }

                val markerColor = when {
                    avail != null && avail.available > 0 -> CarColor.GREEN
                    avail != null && avail.occupied > 0 && avail.available == 0 -> CarColor.YELLOW
                    s.maxPowerKw >= 150.0 -> CarColor.BLUE
                    else -> CarColor.DEFAULT
                }

                val rowBuilder = Row.Builder()
                    .setTitle(s.displayName)
                    .addText(line2)
                    .setBrowsable(true)
                    .setMetadata(
                        Metadata.Builder()
                            .setPlace(
                                Place.Builder(CarLocation.create(s.lat, s.lng))
                                    .setMarker(PlaceMarker.Builder().setColor(markerColor).build())
                                    .build(),
                            )
                            .build(),
                    )
                    .setOnClickListener {
                        screenManager.push(
                            ChargerDetailScreen(
                                carContext = carContext,
                                station = s,
                                initialLive = liveMap,
                                liveStatusClient = liveStatusClient,
                                preferences = containerForNav?.preferences,
                            ),
                        )
                    }

                if (liveText != null) {
                    rowBuilder.addText(liveText)
                } else if (!s.city.isNullOrBlank()) {
                    rowBuilder.addText(s.city)
                }

                listBuilder.addItem(rowBuilder.build())
            }
        }

        return builder.setItemList(listBuilder.build()).build()
    }

    private fun buildActionStrip(): ActionStrip {
        return ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setTitle(presetShortLabel(currentPreset))
                    .setOnClickListener { cyclePreset() }
                    .build(),
            )
            .addAction(
                Action.Builder()
                    .setTitle(carContext.getString(R.string.action_search))
                    .setOnClickListener {
                        screenManager.push(
                            SearchChargersScreen(
                                carContext = carContext,
                                stationRepository = stationRepository,
                                liveStatusClient = liveStatusClient,
                                anchor = anchor,
                                preferences = containerForNav?.preferences,
                            ),
                        )
                    }
                    .build(),
            )
            .build()
    }

    private fun presetLabel(preset: CarFilterPreset): String = when (preset) {
        CarFilterPreset.PROFILE -> carContext.getString(R.string.car_preset_profile)
        CarFilterPreset.FAST_50 -> "≥50 kW"
        CarFilterPreset.ULTRA_150 -> "≥150 kW"
        CarFilterPreset.FAVORITES -> carContext.getString(R.string.car_preset_favorites)
        CarFilterPreset.ALL -> carContext.getString(R.string.car_preset_all)
    }

    private fun presetShortLabel(preset: CarFilterPreset): String = when (preset) {
        CarFilterPreset.PROFILE -> carContext.getString(R.string.car_preset_profile)
        CarFilterPreset.FAST_50 -> "50+"
        CarFilterPreset.ULTRA_150 -> "150+"
        CarFilterPreset.FAVORITES -> carContext.getString(R.string.car_preset_favorites)
        CarFilterPreset.ALL -> carContext.getString(R.string.car_preset_all)
    }

    companion object {
        const val MAX_CAR_ITEMS: Int = 6
    }
}
