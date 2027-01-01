package com.mobulum.evchargers.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.model.Template
import androidx.lifecycle.lifecycleScope
import com.mobulum.evchargers.R
import com.mobulum.evchargers.data.LiveStatusClient
import com.mobulum.evchargers.data.StationRepository
import com.mobulum.evchargers.data.UserPreferencesRepository
import com.mobulum.evchargers.model.ConnectorType
import com.mobulum.evchargers.model.GeoMath
import com.mobulum.evchargers.model.GeoPoint
import com.mobulum.evchargers.model.StationWithDistance
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class SearchChargersScreen(
    carContext: CarContext,
    private val stationRepository: StationRepository,
    private val liveStatusClient: LiveStatusClient?,
    private val anchor: GeoPoint?,
    private val preferences: UserPreferencesRepository?,
) : Screen(carContext) {

    private var results: List<StationWithDistance> = emptyList()
    private var isSearching: Boolean = false
    private var lastQuery: String = ""
    private var searchJob: Job? = null

    private fun runSearch(query: String, debounceMs: Long = SEARCH_DEBOUNCE_MS) {
        searchJob?.cancel()
        lastQuery = query
        if (query.trim().length < 2) {
            results = emptyList()
            isSearching = false
            invalidate()
            return
        }
        isSearching = true
        invalidate()
        searchJob = lifecycleScope.launch {
            if (debounceMs > 0L) {
                delay(debounceMs)
            }
            results = stationRepository.search(
                query = query,
                connectorMask = ConnectorType.ALL_MASK,
                minPowerKw = 0.0,
                limit = NearbyChargersScreen.MAX_CAR_ITEMS,
                anchorLat = anchor?.lat,
                anchorLng = anchor?.lng,
            )
            isSearching = false
            invalidate()
        }
    }

    override fun onGetTemplate(): Template {
        val listBuilder = ItemList.Builder()
        if (results.isEmpty() && !isSearching) {
            listBuilder.setNoItemsMessage(
                if (lastQuery.length < 2) {
                    carContext.getString(R.string.car_search_hint)
                } else {
                    carContext.getString(R.string.car_no_chargers_found)
                },
            )
        } else {
            for (entry in results.take(NearbyChargersScreen.MAX_CAR_ITEMS)) {
                val s = entry.station
                val summary = ConnectorType.formatSummary(s.connectorMask, s.maxPowerKw)
                val subtitle = if (anchor != null && entry.distanceMeters > 0) {
                    "${GeoMath.formatDistance(entry.distanceMeters)} · $summary"
                } else {
                    summary
                }
                listBuilder.addItem(
                    Row.Builder()
                        .setTitle(s.displayName)
                        .addText(subtitle)
                        .setOnClickListener {
                            screenManager.push(
                                ChargerDetailScreen(
                                    carContext = carContext,
                                    station = s,
                                    liveStatusClient = liveStatusClient,
                                    preferences = preferences,
                                ),
                            )
                        }
                        .build(),
                )
            }
        }

        return SearchTemplate.Builder(
            object : SearchTemplate.SearchCallback {
                override fun onSearchTextChanged(searchText: String) {
                    runSearch(searchText, debounceMs = SEARCH_DEBOUNCE_MS)
                }

                override fun onSearchSubmitted(searchText: String) {
                    runSearch(searchText, debounceMs = 0L)
                }
            },
        )
            .setHeaderAction(Action.BACK)
            .setSearchHint(carContext.getString(R.string.car_search_hint))
            .setShowKeyboardByDefault(false)
            .setLoading(isSearching)
            .setItemList(listBuilder.build())
            .build()
    }

    companion object {
        private const val SEARCH_DEBOUNCE_MS = 250L
    }
}
