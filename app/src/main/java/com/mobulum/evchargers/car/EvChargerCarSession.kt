package com.mobulum.evchargers.car

import android.content.Intent
import androidx.car.app.Screen
import androidx.car.app.Session
import com.mobulum.evchargers.EvChargersApp

class EvChargerCarSession : Session() {

    override fun onCreateScreen(intent: Intent): Screen {
        val container = (carContext.applicationContext as EvChargersApp).container
        return if (container.locationProvider.hasLocationPermission()) {
            NearbyChargersScreen(carContext, container)
        } else {
            PermissionPromptScreen(carContext, container)
        }
    }
}
