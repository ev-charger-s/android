package com.mobulum.evchargers

import android.content.Context
import com.mobulum.evchargers.data.DeviceLocationProvider
import com.mobulum.evchargers.data.LiveStatusClient
import com.mobulum.evchargers.data.PackManager
import com.mobulum.evchargers.data.StationRepository
import com.mobulum.evchargers.data.UserPreferencesRepository

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    lateinit var stationRepository: StationRepository
        private set

    val packManager: PackManager = PackManager(
        context = appContext,
        manifestUrl = BuildConfig.DEFAULT_MANIFEST_URL,
        onPackChanged = { code ->
            if (::stationRepository.isInitialized) {
                stationRepository.invalidateDatabase(code)
            }
        },
    )

    init {
        stationRepository = StationRepository(packManager)
    }

    val liveStatusClient: LiveStatusClient = LiveStatusClient(
        baseUrl = BuildConfig.DEFAULT_LIVE_STATUS_URL,
    )

    val preferences: UserPreferencesRepository = UserPreferencesRepository(appContext)

    val locationProvider: DeviceLocationProvider = DeviceLocationProvider(appContext)
}
