package com.mobulum.evchargers

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.mobulum.evchargers.AppContainer
import com.mobulum.evchargers.EvChargersApp
import com.mobulum.evchargers.R
import com.mobulum.evchargers.model.ChargerStation
import com.mobulum.evchargers.ui.MapScreen
import com.mobulum.evchargers.ui.PacksScreen
import com.mobulum.evchargers.ui.ProfileScreen
import com.mobulum.evchargers.ui.theme.EvChargersTheme
import org.maplibre.android.MapLibre

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        enableEdgeToEdge()
        val container = (application as EvChargersApp).container
        setContent {
            EvChargersTheme {
                EvChargersRoot(container)
            }
        }
    }
}

private enum class RootTab(val route: String, val labelRes: Int) {
    MAP("map", R.string.nav_map),
    PACKS("packs", R.string.nav_packs),
    PROFILE("profile", R.string.nav_profile),
}

@Composable
private fun EvChargersRoot(container: AppContainer) {
    val context = LocalContext.current
    val navController = rememberNavController()
    var hasLocationPermission by remember {
        mutableStateOf(container.locationProvider.hasLocationPermission())
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        hasLocationPermission = results.values.any { it } ||
            container.locationProvider.hasLocationPermission()
    }

    LaunchedEffect(Unit) {
        if (!hasLocationPermission) {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
            )
        }
    }

    val openNavigation: (ChargerStation) -> Unit = { station ->
        val label = Uri.encode(station.displayName)
        val uri = Uri.parse("geo:${station.lat},${station.lng}?q=${station.lat},${station.lng}($label)")
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            val webUri = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${station.lat},${station.lng}")
            context.startActivity(Intent(Intent.ACTION_VIEW, webUri))
        }
    }

    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route

    Scaffold(
        bottomBar = {
            NavigationBar {
                RootTab.entries.forEach { tab ->
                    val icon = when (tab) {
                        RootTab.MAP -> Icons.Default.Map
                        RootTab.PACKS -> Icons.Default.CloudDownload
                        RootTab.PROFILE -> Icons.Default.DirectionsCar
                    }
                    NavigationBarItem(
                        selected = currentRoute == tab.route,
                        onClick = {
                            navController.navigate(tab.route) {
                                popUpTo(RootTab.MAP.route) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(icon, contentDescription = null) },
                        label = { Text(stringResource(tab.labelRes)) },
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = RootTab.MAP.route,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(RootTab.MAP.route) {
                MapScreen(
                    container = container,
                    hasLocationPermission = hasLocationPermission,
                    onOpenPacks = { navController.navigate(RootTab.PACKS.route) },
                    onNavigateToStation = openNavigation,
                )
            }
            composable(RootTab.PACKS.route) {
                PacksScreen(container = container)
            }
            composable(RootTab.PROFILE.route) {
                ProfileScreen(
                    container = container,
                    onNavigateToStation = openNavigation,
                )
            }
        }
    }
}
