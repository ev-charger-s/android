package com.mobulum.evchargers

import android.app.Application
import androidx.car.app.CarContext
import androidx.car.app.model.PlaceListMapTemplate
import androidx.car.app.testing.TestCarContext
import com.mobulum.evchargers.car.ChargerDetailScreen
import com.mobulum.evchargers.car.NearbyChargersScreen
import com.mobulum.evchargers.data.StationRepository
import com.mobulum.evchargers.model.CarFilterPreset
import com.mobulum.evchargers.model.ChargerPoint
import com.mobulum.evchargers.model.ChargerStation
import com.mobulum.evchargers.model.GeoPoint
import com.mobulum.evchargers.model.StationWithDistance
import com.mobulum.evchargers.model.VehicleProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class EvChargerCarScreensTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun fakeStation(id: Long): ChargerStation = ChargerStation(
        id = id,
        source = "pl",
        lat = 52.23 + id * 0.001,
        lng = 21.01,
        city = "Warszawa",
        operatorName = "Station $id",
        maxPowerKw = 150.0,
        connectorMask = 1,
        connectorIds = listOf(29),
        chargingModes = listOf(7),
        pointsCount = 1,
        points = listOf(ChargerPoint(id = id * 10, name = "A")),
    )

    @Test
    fun nearbyScreenEnforcesMaxSixItemsAndCyclesPresets() = runTest {
        val fakeRepo = object : StationRepository(null) {
            override fun hasAnyInstalledPack(): Boolean = true
            override suspend fun findNearby(
                lat: Double,
                lng: Double,
                connectorMask: Int,
                minPowerKw: Double,
                limit: Int,
            ): List<StationWithDistance> = (1L..12L).map {
                StationWithDistance(fakeStation(it), it * 250.0)
            }
        }

        val carContext = TestCarContext.createCarContext(
            androidx.test.core.app.ApplicationProvider.getApplicationContext(),
        )
        val screen = NearbyChargersScreen(
            carContext = carContext,
            stationRepository = fakeRepo,
            liveStatusClient = null,
            locationProvider = { GeoPoint(52.23, 21.01) },
            loadProfile = { VehicleProfile() },
            loadFavorites = { emptySet() },
        )

        screen.refresh()
        advanceUntilIdle()

        val template = screen.onGetTemplate() as PlaceListMapTemplate
        assertEquals(6, template.itemList?.items?.size)

        assertEquals(CarFilterPreset.PROFILE, screen.currentPreset)
        screen.cyclePreset()
        assertEquals(CarFilterPreset.FAST_50, screen.currentPreset)
    }

    @Test
    fun detailScreenBuildsValidGeoNavigateIntent() {
        val carContext = TestCarContext.createCarContext(
            androidx.test.core.app.ApplicationProvider.getApplicationContext(),
        )
        val station = fakeStation(42L)
        val screen = ChargerDetailScreen(carContext = carContext, station = station)
        val intent = screen.buildNavigateIntent()
        assertEquals(CarContext.ACTION_NAVIGATE, intent.action)
        assertTrue(intent.dataString!!.startsWith("geo:${station.lat},${station.lng}?q="))
    }

    @Test
    fun manifestEntryPointClassesResolve() {
        val mainActivity = Class.forName("com.mobulum.evchargers.MainActivity")
        val carService = Class.forName("com.mobulum.evchargers.car.EvChargerCarAppService")
        assertEquals("com.mobulum.evchargers.MainActivity", mainActivity.name)
        assertEquals("com.mobulum.evchargers.car.EvChargerCarAppService", carService.name)
    }
}
