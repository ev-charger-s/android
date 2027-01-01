package com.mobulum.evchargers.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.mobulum.evchargers.model.ConnectorType
import com.mobulum.evchargers.model.VehicleProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.evPrefsDataStore by preferencesDataStore(name = "ev_chargers_prefs")

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val CONNECTOR_MASK = intPreferencesKey("connector_mask")
        val MIN_POWER_KW = doublePreferencesKey("min_power_kw")
        val DC_ONLY = booleanPreferencesKey("dc_only")
        val FAVORITES = stringSetPreferencesKey("favorites")
        val LOCATION_PERMISSION_REQUESTED = booleanPreferencesKey("location_permission_requested")
    }

    val vehicleProfileFlow: Flow<VehicleProfile> = context.evPrefsDataStore.data.map { prefs ->
        VehicleProfile(
            connectorMask = prefs[Keys.CONNECTOR_MASK] ?: ConnectorType.CCS2.bit,
            minPowerKw = prefs[Keys.MIN_POWER_KW] ?: 50.0,
            dcOnly = prefs[Keys.DC_ONLY] ?: false,
        )
    }

    val favoritesFlow: Flow<Set<String>> = context.evPrefsDataStore.data.map { prefs ->
        prefs[Keys.FAVORITES] ?: emptySet()
    }

    val locationPermissionRequestedFlow: Flow<Boolean> = context.evPrefsDataStore.data.map { prefs ->
        prefs[Keys.LOCATION_PERMISSION_REQUESTED] ?: false
    }

    suspend fun markLocationPermissionRequested() {
        context.evPrefsDataStore.edit { prefs ->
            prefs[Keys.LOCATION_PERMISSION_REQUESTED] = true
        }
    }

    suspend fun updateVehicleProfile(profile: VehicleProfile) {
        context.evPrefsDataStore.edit { prefs ->
            prefs[Keys.CONNECTOR_MASK] = if (profile.connectorMask == 0) {
                ConnectorType.ALL_MASK
            } else {
                profile.connectorMask
            }
            prefs[Keys.MIN_POWER_KW] = profile.minPowerKw
            prefs[Keys.DC_ONLY] = profile.dcOnly
        }
    }

    suspend fun toggleFavorite(favoriteKey: String): Boolean {
        var isNowFavorite = false
        context.evPrefsDataStore.edit { prefs ->
            val current = prefs[Keys.FAVORITES]?.toMutableSet() ?: mutableSetOf()
            if (current.contains(favoriteKey)) {
                current.remove(favoriteKey)
                isNowFavorite = false
            } else {
                current.add(favoriteKey)
                isNowFavorite = true
            }
            prefs[Keys.FAVORITES] = current
        }
        return isNowFavorite
    }
}
