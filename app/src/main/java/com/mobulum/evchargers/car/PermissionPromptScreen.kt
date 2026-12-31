package com.mobulum.evchargers.car

import android.Manifest
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.CarColor
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import com.mobulum.evchargers.AppContainer
import com.mobulum.evchargers.R

class PermissionPromptScreen(
    carContext: CarContext,
    private val container: AppContainer,
) : Screen(carContext) {

    override fun onGetTemplate(): Template {
        val grantAction = Action.Builder()
            .setTitle(carContext.getString(R.string.car_grant_permission))
            .setBackgroundColor(CarColor.GREEN)
            .setOnClickListener {
                carContext.requestPermissions(
                    listOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                    ),
                ) { granted, _ ->
                    if (granted.isNotEmpty() || container.locationProvider.hasLocationPermission()) {
                        screenManager.push(NearbyChargersScreen(carContext, container))
                    } else {
                        invalidate()
                    }
                }
            }
            .build()

        val retryAction = Action.Builder()
            .setTitle(carContext.getString(R.string.action_retry))
            .setOnClickListener {
                if (container.locationProvider.hasLocationPermission()) {
                    screenManager.push(NearbyChargersScreen(carContext, container))
                } else {
                    invalidate()
                }
            }
            .build()

        return MessageTemplate.Builder(carContext.getString(R.string.car_permission_message))
            .setTitle(carContext.getString(R.string.app_name))
            .setHeaderAction(Action.APP_ICON)
            .addAction(grantAction)
            .addAction(retryAction)
            .build()
    }
}
