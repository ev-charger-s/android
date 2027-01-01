package com.mobulum.evchargers.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mobulum.evchargers.AppContainer
import com.mobulum.evchargers.R
import com.mobulum.evchargers.model.ChargerStation
import com.mobulum.evchargers.model.ConnectorType
import com.mobulum.evchargers.model.StationWithDistance
import com.mobulum.evchargers.model.VehicleProfile
import kotlinx.coroutines.launch

private val MIN_POWER_OPTIONS = listOf(0.0, 22.0, 50.0, 100.0, 150.0, 250.0)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen(
    container: AppContainer,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onNavigateToStation: (ChargerStation) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val layoutDirection = LocalLayoutDirection.current
    val profile by container.preferences.vehicleProfileFlow.collectAsStateWithLifecycle(
        initialValue = VehicleProfile(),
    )
    val favoriteKeys by container.preferences.favoritesFlow.collectAsStateWithLifecycle(
        initialValue = emptySet(),
    )
    var favoriteStations by remember { mutableStateOf<List<StationWithDistance>>(emptyList()) }

    LaunchedEffect(favoriteKeys) {
        favoriteStations = container.stationRepository.getFavorites(favoriteKeys)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .consumeWindowInsets(contentPadding),
        contentPadding = PaddingValues(
            start = contentPadding.calculateStartPadding(layoutDirection) + 16.dp,
            top = contentPadding.calculateTopPadding() + 16.dp,
            end = contentPadding.calculateEndPadding(layoutDirection) + 16.dp,
            bottom = contentPadding.calculateBottomPadding() + 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header", contentType = "header") {
            Text(stringResource(R.string.profile_title), style = MaterialTheme.typography.headlineSmall)
        }

        item(key = "vehicle_filters", contentType = "vehicle_filters") {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(stringResource(R.string.label_connectors), style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ConnectorType.entries.forEach { conn ->
                            val selected = (profile.connectorMask and conn.bit) != 0
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val nextMask = if (selected) {
                                        profile.connectorMask and conn.bit.inv()
                                    } else {
                                        profile.connectorMask or conn.bit
                                    }
                                    scope.launch {
                                        container.preferences.updateVehicleProfile(
                                            profile.copy(connectorMask = nextMask),
                                        )
                                    }
                                },
                                label = { Text(conn.label) },
                            )
                        }
                    }

                    Text(stringResource(R.string.label_min_power), style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MIN_POWER_OPTIONS.forEach { kw ->
                            FilterChip(
                                selected = profile.minPowerKw == kw,
                                onClick = {
                                    scope.launch {
                                        container.preferences.updateVehicleProfile(
                                            profile.copy(minPowerKw = kw),
                                        )
                                    }
                                },
                                label = {
                                    Text(
                                        if (kw == 0.0) stringResource(R.string.car_preset_all) else "${kw.toInt()} kW",
                                    )
                                },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.label_dc_only))
                        Switch(
                            checked = profile.dcOnly,
                            onCheckedChange = { checked ->
                                scope.launch {
                                    container.preferences.updateVehicleProfile(profile.copy(dcOnly = checked))
                                }
                            },
                        )
                    }
                }
            }
        }

        item(key = "android_auto", contentType = "info_card") {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(stringResource(R.string.android_auto_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.android_auto_desc), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        if (favoriteStations.isNotEmpty()) {
            item(key = "favorites_header", contentType = "section_header") {
                Text(stringResource(R.string.car_preset_favorites), style = MaterialTheme.typography.titleMedium)
            }
            items(
                items = favoriteStations,
                key = { it.station.favoriteKey },
                contentType = { "favorite_station" },
            ) { entry ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.station.displayName, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = ConnectorType.formatSummary(entry.station.connectorMask, entry.station.maxPowerKw) +
                                    " · ${entry.station.formattedAddress}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        IconButton(onClick = { onNavigateToStation(entry.station) }) {
                            Icon(Icons.Default.Directions, contentDescription = stringResource(R.string.action_navigate))
                        }
                    }
                }
            }
        }

        item(key = "attribution", contentType = "info_card") {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(stringResource(R.string.attribution_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = stringResource(R.string.attribution_body),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}
