package com.mobulum.evchargers.car

import android.content.Intent
import android.net.Uri
import androidx.car.app.CarContext
import androidx.car.app.HostException
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.CarColor
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.mobulum.evchargers.R
import com.mobulum.evchargers.data.LiveStatusClient
import com.mobulum.evchargers.data.UserPreferencesRepository
import com.mobulum.evchargers.model.AvailabilityStatus
import com.mobulum.evchargers.model.ChargerStation
import com.mobulum.evchargers.model.ConnectorType
import com.mobulum.evchargers.model.LiveAvailability
import com.mobulum.evchargers.model.LivePointStatus
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class ChargerDetailScreen(
    carContext: CarContext,
    private val station: ChargerStation,
    initialLive: Map<Long, LivePointStatus> = emptyMap(),
    private val liveStatusClient: LiveStatusClient? = null,
    private val preferences: UserPreferencesRepository? = null,
) : Screen(carContext), DefaultLifecycleObserver {

    private var liveMap: Map<Long, LivePointStatus> = initialLive
    private var isFavorite: Boolean = false
    private var loadJob: Job? = null

    init {
        lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            preferences?.let {
                isFavorite = it.favoritesFlow.first().contains(station.favoriteKey)
                invalidate()
            }
            if (station.source == "pl" && liveStatusClient != null && station.points.isNotEmpty()) {
                val fetched = liveStatusClient.fetchStatuses("pl", station.points.map { it.id })
                if (fetched.isNotEmpty()) {
                    liveMap = fetched
                    invalidate()
                }
            }
        }
    }

    internal fun buildNavigateIntent(): Intent {
        val label = Uri.encode(station.displayName)
        val uri = Uri.parse("geo:${station.lat},${station.lng}?q=${station.lat},${station.lng}($label)")
        return Intent(CarContext.ACTION_NAVIGATE, uri)
    }

    override fun onGetTemplate(): Template {
        val paneBuilder = Pane.Builder()

        paneBuilder.addRow(
            Row.Builder()
                .setTitle(station.formattedAddress)
                .addText(ConnectorType.formatSummary(station.connectorMask, station.maxPowerKw))
                .build(),
        )

        val avail = LiveAvailability.summarize(station, liveMap)
        if (avail != null) {
            val statusSummary = carContext.getString(R.string.car_live_free, avail.available, avail.total)
            val detail = listOfNotNull(statusSummary, avail.samplePrice).joinToString(" · ")
            paneBuilder.addRow(
                Row.Builder()
                    .setTitle(carContext.getString(R.string.label_live_status))
                    .addText(detail)
                    .build(),
            )
        } else {
            val connectorsText = ConnectorType.labelsForMask(station.connectorMask).joinToString(", ")
            paneBuilder.addRow(
                Row.Builder()
                    .setTitle(carContext.getString(R.string.label_connectors))
                    .addText("$connectorsText (${station.pointsCount})")
                    .build(),
            )
        }

        val firstPoints = station.points.take(2)
        for (pt in firstPoints) {
            val live = liveMap[pt.id]
            val statusLabel = when (live?.status ?: AvailabilityStatus.parse(pt.status)) {
                AvailabilityStatus.AVAILABLE -> carContext.getString(R.string.status_available)
                AvailabilityStatus.OCCUPIED -> carContext.getString(R.string.status_occupied)
                AvailabilityStatus.OUT_OF_ORDER -> carContext.getString(R.string.status_out_of_order)
                AvailabilityStatus.UNKNOWN -> carContext.getString(R.string.status_unknown)
            }
            val ptPrice = live?.price ?: pt.price
            val rowTitle = pt.name?.takeIf { it.isNotBlank() } ?: "#${pt.id}"
            val rowText = listOfNotNull(statusLabel, ptPrice).joinToString(" · ")
            paneBuilder.addRow(
                Row.Builder()
                    .setTitle(rowTitle)
                    .addText(rowText)
                    .build(),
            )
        }

        paneBuilder.addAction(
            Action.Builder()
                .setTitle(carContext.getString(R.string.action_navigate))
                .setBackgroundColor(CarColor.GREEN)
                .setOnClickListener {
                    try {
                        carContext.startCarApp(buildNavigateIntent())
                    } catch (_: HostException) {
                        Unit
                    }
                }
                .build(),
        )

        if (preferences != null) {
            paneBuilder.addAction(
                Action.Builder()
                    .setTitle(
                        carContext.getString(
                            if (isFavorite) R.string.action_unfavorite else R.string.action_favorite,
                        ),
                    )
                    .setOnClickListener {
                        lifecycleScope.launch {
                            isFavorite = preferences.toggleFavorite(station.favoriteKey)
                            invalidate()
                        }
                    }
                    .build(),
            )
        }

        return PaneTemplate.Builder(paneBuilder.build())
            .setTitle(station.displayName)
            .setHeaderAction(Action.BACK)
            .build()
    }
}
