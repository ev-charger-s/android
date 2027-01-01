package com.mobulum.evchargers.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import com.mobulum.evchargers.data.PackManifestParser
import com.mobulum.evchargers.model.CountryPackInfo
import com.mobulum.evchargers.model.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PacksScreen(
    container: AppContainer,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val scope = rememberCoroutineScope()
    val layoutDirection = LocalLayoutDirection.current
    val manifest by container.packManager.manifest.collectAsStateWithLifecycle()
    val installed by container.packManager.installedPacks.collectAsStateWithLifecycle()
    val progress by container.packManager.downloadProgress.collectAsStateWithLifecycle()
    val downloadError by container.packManager.lastError.collectAsStateWithLifecycle()

    var isRefreshing by remember { mutableStateOf(false) }
    var refreshError by remember { mutableStateOf<String?>(null) }
    var userLoc by remember { mutableStateOf<GeoPoint?>(null) }

    LaunchedEffect(Unit) {
        userLoc = withContext(Dispatchers.IO) {
            container.locationProvider.getLastKnownLocation()
        }
    }

    fun refresh() {
        scope.launch {
            isRefreshing = true
            refreshError = null
            container.packManager.clearError()
            container.packManager.refreshManifest().onFailure { err ->
                refreshError = err.message ?: "Error"
            }
            isRefreshing = false
        }
    }

    LaunchedEffect(Unit) {
        if (manifest == null) refresh()
    }

    val countries = manifest?.countries.orEmpty()
    val recommended = remember(countries, userLoc) {
        val loc = userLoc
        if (loc != null) {
            PackManifestParser.suggestForLocation(countries, loc.lat, loc.lng).map { it.code }.toSet()
        } else {
            emptySet()
        }
    }

    val displayError = refreshError ?: downloadError

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                start = contentPadding.calculateStartPadding(layoutDirection) + 16.dp,
                top = contentPadding.calculateTopPadding() + 16.dp,
                end = contentPadding.calculateEndPadding(layoutDirection) + 16.dp,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.packs_title), style = MaterialTheme.typography.headlineSmall)
            IconButton(onClick = { refresh() }, enabled = !isRefreshing) {
                Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.action_refresh))
            }
        }

        if (isRefreshing) {
            Row(
                modifier = Modifier.padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator()
                Text(stringResource(R.string.packs_loading))
            }
        }

        displayError?.let { msg ->
            Text(
                text = msg,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(contentPadding),
            contentPadding = PaddingValues(
                top = 8.dp,
                bottom = contentPadding.calculateBottomPadding() + 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(
                items = countries,
                key = { it.code },
                contentType = { "pack" },
            ) { pack ->
                PackRowCard(
                    pack = pack,
                    isRecommended = recommended.contains(pack.code),
                    isInstalled = installed.containsKey(pack.code),
                    hasUpdate = PackManifestParser.hasUpdate(pack, installed[pack.code]),
                    downloadProgress = progress[pack.code],
                    onDownload = {
                        refreshError = null
                        container.packManager.startDownload(pack)
                    },
                    onDelete = {
                        scope.launch { container.packManager.deletePack(pack.code) }
                    },
                )
            }
        }
    }
}

@Composable
private fun StatusBadge(text: String) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun PackRowCard(
    pack: CountryPackInfo,
    isRecommended: Boolean,
    isInstalled: Boolean,
    hasUpdate: Boolean,
    downloadProgress: Float?,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    val sizeMb = String.format("%.2f MB", pack.gzipBytes / 1024.0 / 1024.0)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${pack.name} (${pack.code.uppercase()})",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "${pack.stations} · $sizeMb · ${pack.registry}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isInstalled) {
                        IconButton(onClick = onDelete, enabled = downloadProgress == null) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete))
                        }
                    }
                    if (!isInstalled || hasUpdate) {
                        Button(onClick = onDownload, enabled = downloadProgress == null) {
                            Icon(Icons.Default.CloudDownload, contentDescription = null)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                stringResource(
                                    if (hasUpdate) R.string.action_update else R.string.action_download,
                                ),
                            )
                        }
                    }
                }
            }

            if (isRecommended || pack.hasLiveStatus || pack.isOfficialRegistry) {
                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (isRecommended) {
                        StatusBadge(stringResource(R.string.badge_recommended))
                    }
                    if (pack.hasLiveStatus) {
                        StatusBadge(stringResource(R.string.badge_live))
                    }
                    if (pack.isOfficialRegistry) {
                        StatusBadge(stringResource(R.string.badge_official))
                    }
                }
            }

            if (downloadProgress != null) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { downloadProgress },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
