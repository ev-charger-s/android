package com.mobulum.evchargers.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mobulum.evchargers.AppContainer
import com.mobulum.evchargers.R
import com.mobulum.evchargers.data.PackManifestParser
import com.mobulum.evchargers.model.CountryPackInfo
import kotlinx.coroutines.launch

@Composable
fun PacksScreen(container: AppContainer) {
    val scope = rememberCoroutineScope()
    val manifest by container.packManager.manifest.collectAsState()
    val installed by container.packManager.installedPacks.collectAsState()
    val progress by container.packManager.downloadProgress.collectAsState()

    var isRefreshing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val userLoc = remember { container.locationProvider.getLastKnownLocation() }

    fun refresh() {
        scope.launch {
            isRefreshing = true
            errorMessage = null
            container.packManager.refreshManifest().onFailure { err ->
                errorMessage = err.message ?: "Error"
            }
            isRefreshing = false
        }
    }

    LaunchedEffect(Unit) {
        if (manifest == null) refresh()
    }

    val countries = manifest?.countries.orEmpty()
    val recommended = remember(countries, userLoc) {
        if (userLoc != null) {
            PackManifestParser.suggestForLocation(countries, userLoc.lat, userLoc.lng).map { it.code }.toSet()
        } else {
            emptySet()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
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

        errorMessage?.let { msg ->
            Text(
                text = msg,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(countries, key = { it.code }) { pack ->
                PackRowCard(
                    pack = pack,
                    isRecommended = recommended.contains(pack.code),
                    isInstalled = installed.containsKey(pack.code),
                    hasUpdate = PackManifestParser.hasUpdate(pack, installed[pack.code]),
                    downloadProgress = progress[pack.code],
                    onDownload = {
                        scope.launch {
                            container.packManager.downloadPack(pack).onFailure { err ->
                                errorMessage = err.message ?: "Download failed"
                            }
                        }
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
                            Spacer(modifier = Modifier.padding(2.dp))
                            Text(
                                stringResource(
                                    if (hasUpdate) R.string.action_update else R.string.action_download,
                                ),
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isRecommended) {
                    AssistChip(
                        onClick = {},
                        label = { Text(stringResource(R.string.badge_recommended)) },
                    )
                }
                if (pack.hasLiveStatus) {
                    AssistChip(
                        onClick = {},
                        label = { Text(stringResource(R.string.badge_live)) },
                    )
                }
                if (pack.isOfficialRegistry) {
                    AssistChip(
                        onClick = {},
                        label = { Text(stringResource(R.string.badge_official)) },
                    )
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
