package org.rigbyfoundation.nuggetvpn.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import org.rigbyfoundation.nuggetvpn.data.models.Profile
import org.rigbyfoundation.nuggetvpn.ui.components.ProxyCard
import org.rigbyfoundation.nuggetvpn.ui.theme.NuggetAmber

@Composable
fun ProxiesScreen(
    profiles: List<Profile>,
    profilePings: Map<String, Long?>,
    selectedSourceDomain: String,
    selectedProxyMode: String,
    selectedProfileId: String,
    onSelectProxy: (String) -> Unit,
    onSelectAuto: () -> Unit,
    isSyncing: Boolean = false,
    onSyncFreeList: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val filteredProfiles = if (selectedSourceDomain == "all") profiles
    else profiles.filter { it.sourceDomain == selectedSourceDomain }

    val bestPing = profilePings.values.filterNotNull().minOrNull()
    val isSubscription = selectedSourceDomain != "all" && selectedSourceDomain != "local"

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Proxies",
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = if (selectedSourceDomain == "all") "Showing all proxies"
                    else "Showing proxies from $selectedSourceDomain",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            FilledTonalButton(
                onClick = onSyncFreeList,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.height(36.dp),
                enabled = !isSyncing
            ) {
                if (isSyncing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.CloudDownload,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isSyncing) "Syncing..." else "Sync Free",
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        // Auto selection card (for subscriptions)
        if (isSubscription || filteredProfiles.size > 1) {
            Card(
                onClick = onSelectAuto,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (selectedProxyMode == "auto")
                        NuggetAmber.copy(alpha = 0.1f)
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.FlashOn,
                            contentDescription = null,
                            tint = NuggetAmber,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "Auto (Best ping)",
                                style = MaterialTheme.typography.titleSmall
                            )
                            if (bestPing != null) {
                                Text(
                                    text = "${bestPing}ms",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                    if (selectedProxyMode == "auto") {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Selected",
                            tint = NuggetAmber,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Proxies grid
        if (filteredProfiles.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "No proxies available.\nAdd a profile or load free servers.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = onSyncFreeList,
                        enabled = !isSyncing
                    ) {
                        Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (isSyncing) "Loading..." else "Load Free Servers")
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(filteredProfiles, key = { it.id }) { profile ->
                    ProxyCard(
                        profile = profile,
                        ping = profilePings[profile.id],
                        isSelected = selectedProxyMode == "manual" && profile.id == selectedProfileId,
                        onClick = { onSelectProxy(profile.id) }
                    )
                }
            }
        }
    }
}
