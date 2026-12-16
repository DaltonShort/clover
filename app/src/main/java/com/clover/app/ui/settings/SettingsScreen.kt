package com.clover.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.clover.app.data.local.CloverSettings
import com.clover.app.domain.PartnerRole
import com.clover.app.domain.SyncMerger
import com.clover.app.domain.ThemeMode
import com.clover.app.ui.LanSyncUiState
import com.clover.app.ui.UpdateUiState

@Composable
fun SettingsScreen(
    settings: CloverSettings,
    isSyncing: Boolean,
    lanSyncState: LanSyncUiState,
    updateState: UpdateUiState,
    onCheckForUpdates: () -> Unit,
    onInstallUpdate: () -> Unit,
    onSaveSettings: (
        coupleCode: String,
        activeRole: PartnerRole,
        partnerAName: String,
        partnerBName: String,
        themeMode: ThemeMode,
        googlePlacesApiKey: String
    ) -> Unit,
    onSyncNow: () -> Unit,
    onManualWifiSync: (String) -> Unit,
    onSwitchPerspective: () -> Unit
) {
    var coupleCode by remember(settings.coupleCode) { mutableStateOf(settings.coupleCode) }
    var activeRole by remember(settings.activeRole) { mutableStateOf(settings.activeRole) }
    var partnerAName by remember(settings.partnerAName) { mutableStateOf(settings.partnerAName) }
    var partnerBName by remember(settings.partnerBName) { mutableStateOf(settings.partnerBName) }
    var themeMode by remember(settings.themeMode) { mutableStateOf(settings.themeMode) }
    var googlePlacesKey by remember(settings.googlePlacesApiKey) { mutableStateOf(settings.googlePlacesApiKey) }
    var manualAddress by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Settings & Pairing", style = MaterialTheme.typography.headlineMedium)
        }

        // In-App Updates (GitHub Releases)
        item {
            SectionCard(title = "App Updates") {
                Text(
                    "Installed version: v${updateState.currentVersion}",
                    style = MaterialTheme.typography.bodyMedium
                )
                updateState.statusText?.let { status ->
                    Text(
                        status,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (updateState.isDownloading) {
                    LinearProgressIndicator(
                        progress = { updateState.downloadProgress / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                val release = updateState.availableRelease
                if (release != null) {
                    if (release.releaseNotes.isNotBlank()) {
                        Text(
                            release.releaseNotes.take(240),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = onInstallUpdate,
                        enabled = !updateState.isDownloading,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (updateState.isDownloading) "Downloading ${updateState.downloadProgress}%..."
                            else "Download & Install ${release.tagName}"
                        )
                    }
                }
                OutlinedButton(
                    onClick = onCheckForUpdates,
                    enabled = !updateState.isChecking && !updateState.isDownloading,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.SystemUpdate, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (updateState.isChecking) "Checking..." else "Check for Updates")
                }
            }
        }

        // Home Wi-Fi Peer-to-Peer Sync (Zero accounts or servers)
        item {
            SectionCard(title = "Home Wi-Fi Sync (Private · No Accounts)") {
                val peerCount = lanSyncState.discoveredPeers.size
                Text(
                    if (peerCount > 0) {
                        "Partner phone found on Home Wi-Fi — syncing automatically while both apps are open."
                    } else {
                        "Everything stays on your phones. Open Clover on both phones on the same Wi-Fi with the same Couple Code to sync automatically."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                lanSyncState.localAddress?.let { addr ->
                    Text(
                        "This phone's Wi-Fi address: $addr",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                lanSyncState.lastSyncMessage?.let { msg ->
                    Text(
                        msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                Button(
                    onClick = onSyncNow,
                    enabled = !isSyncing,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.Wifi, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (isSyncing) "Syncing over Wi-Fi..." else "Sync Now over Wi-Fi")
                }
                OutlinedTextField(
                    value = manualAddress,
                    onValueChange = { manualAddress = it },
                    label = { Text("Manual partner address (optional fallback)") },
                    placeholder = { Text("192.168.1.42:54321") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (manualAddress.isNotBlank()) {
                    OutlinedButton(
                        onClick = { onManualWifiSync(manualAddress) },
                        enabled = !isSyncing,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.Sync, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Sync with $manualAddress")
                    }
                }
            }
        }

        // Couple Invite Code & Names
        item {
            SectionCard(title = "Couple Code & Names") {
                OutlinedTextField(
                    value = coupleCode,
                    onValueChange = { coupleCode = it.uppercase().take(12) },
                    label = { Text("Couple Code (same code on both phones)") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = { coupleCode = SyncMerger.generateCoupleCode() }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Generate new code")
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = partnerAName,
                        onValueChange = { partnerAName = it },
                        label = { Text("Name 1") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = partnerBName,
                        onValueChange = { partnerBName = it },
                        label = { Text("Name 2") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text("This phone belongs to:", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = activeRole == PartnerRole.PARTNER_A,
                        onClick = { activeRole = PartnerRole.PARTNER_A },
                        label = { Text(partnerAName.ifBlank { "Name 1" }) }
                    )
                    FilterChip(
                        selected = activeRole == PartnerRole.PARTNER_B,
                        onClick = { activeRole = PartnerRole.PARTNER_B },
                        label = { Text(partnerBName.ifBlank { "Name 2" }) }
                    )
                }
                OutlinedButton(
                    onClick = onSwitchPerspective,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.SwapHoriz, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Quick Switch Perspective (Single-Phone Test)")
                }
            }
        }

        // Theme Mode
        item {
            SectionCard(title = "Appearance") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = themeMode == mode,
                            onClick = { themeMode = mode },
                            label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }
            }
        }

        // Optional Google Places API Key
        item {
            SectionCard(title = "Date Match Reviews (Optional Google Places Key)") {
                Text(
                    "Free OpenStreetMap discovery works automatically with no key! Add a Google Places API key if you also want Google Maps star ratings & review counts.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = googlePlacesKey,
                    onValueChange = { googlePlacesKey = it },
                    label = { Text("Google Places API Key (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        item {
            Button(
                onClick = {
                    onSaveSettings(
                        coupleCode, activeRole, partnerAName, partnerBName,
                        themeMode, googlePlacesKey
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text("Save Settings")
            }
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}
