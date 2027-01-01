package com.mobulum.evchargers

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.mobulum.evchargers.model.ChargerStation
import com.mobulum.evchargers.ui.MapScreen
import com.mobulum.evchargers.ui.PacksScreen
import com.mobulum.evchargers.ui.ProfileScreen
import com.mobulum.evchargers.ui.theme.EvChargersTheme
import kotlinx.coroutines.launch
import org.maplibre.android.MapLibre

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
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

private val LOCATION_PERMISSIONS = arrayOf(
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION,
)

private fun hasAnyLocationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

private fun shouldShowLocationRationale(activity: Activity?): Boolean =
    activity != null && (
        ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) || ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        )

@Composable
private fun EvChargersRoot(container: AppContainer) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val navController = rememberNavController()

    val hasAskedLocationBefore by container.preferences.locationPermissionRequestedFlow
        .collectAsStateWithLifecycle(initialValue = null)

    var hasLocationPermission by remember {
        mutableStateOf(hasAnyLocationPermission(context))
    }
    var showRationaleDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var pendingUserInitiatedRequest by remember { mutableStateOf(false) }
    var didAttemptStartupPrompt by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        val granted = hasAnyLocationPermission(context)
        hasLocationPermission = granted
        if (granted) {
            showRationaleDialog = false
            showSettingsDialog = false
        }
        onPauseOrDispose {}
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val granted = results.values.any { it } || hasAnyLocationPermission(context)
        hasLocationPermission = granted
        val wasUserInitiated = pendingUserInitiatedRequest
        pendingUserInitiatedRequest = false
        if (!granted && wasUserInitiated && !shouldShowLocationRationale(activity)) {
            showSettingsDialog = true
        }
    }

    val launchPermissionPrompt: (Boolean) -> Unit = { userInitiated ->
        pendingUserInitiatedRequest = userInitiated
        scope.launch { container.preferences.markLocationPermissionRequested() }
        permissionLauncher.launch(LOCATION_PERMISSIONS)
    }

    val requestLocationPermission: () -> Unit = {
        val granted = hasAnyLocationPermission(context)
        hasLocationPermission = granted
        if (!granted) {
            when {
                shouldShowLocationRationale(activity) -> {
                    showRationaleDialog = true
                }
                hasAskedLocationBefore == true -> {
                    showSettingsDialog = true
                }
                else -> {
                    launchPermissionPrompt(true)
                }
            }
        }
    }

    LaunchedEffect(hasAskedLocationBefore) {
        val asked = hasAskedLocationBefore ?: return@LaunchedEffect
        if (didAttemptStartupPrompt) return@LaunchedEffect
        didAttemptStartupPrompt = true
        val granted = hasAnyLocationPermission(context)
        hasLocationPermission = granted
        if (!granted && !asked) {
            launchPermissionPrompt(false)
        }
    }

    if (showRationaleDialog) {
        AlertDialog(
            onDismissRequest = { showRationaleDialog = false },
            title = { Text(stringResource(R.string.location_permission_title)) },
            text = { Text(stringResource(R.string.car_permission_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRationaleDialog = false
                        launchPermissionPrompt(true)
                    },
                ) {
                    Text(stringResource(R.string.car_grant_permission))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRationaleDialog = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }

    if (showSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            title = { Text(stringResource(R.string.location_permission_denied_title)) },
            text = { Text(stringResource(R.string.location_permission_denied_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSettingsDialog = false
                        val settingsIntent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        )
                        try {
                            context.startActivity(settingsIntent)
                        } catch (_: ActivityNotFoundException) {
                            Unit
                        }
                    },
                ) {
                    Text(stringResource(R.string.action_open_settings))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSettingsDialog = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }

    val openNavigation: (ChargerStation) -> Unit = { station ->
        val label = Uri.encode(station.displayName)
        val uri = Uri.parse("geo:${station.lat},${station.lng}?q=${station.lat},${station.lng}($label)")
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            val webUri = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${station.lat},${station.lng}")
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, webUri))
            } catch (_: ActivityNotFoundException) {
                Unit
            }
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
        ) {
            composable(RootTab.MAP.route) {
                MapScreen(
                    container = container,
                    hasLocationPermission = hasLocationPermission,
                    onRequestLocationPermission = requestLocationPermission,
                    contentPadding = innerPadding,
                    onOpenPacks = { navController.navigate(RootTab.PACKS.route) },
                    onNavigateToStation = openNavigation,
                )
            }
            composable(RootTab.PACKS.route) {
                PacksScreen(
                    container = container,
                    contentPadding = innerPadding,
                )
            }
            composable(RootTab.PROFILE.route) {
                ProfileScreen(
                    container = container,
                    contentPadding = innerPadding,
                    onNavigateToStation = openNavigation,
                )
            }
        }
    }
}
