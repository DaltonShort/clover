package com.clover.app.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.clover.app.data.local.CloverSettings
import com.clover.app.data.update.AppUpdater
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
    onOpenChangelog: () -> Unit,
    onSaveSettings: (
        coupleCode: String,
        activeRole: PartnerRole,
        partnerAName: String,
        partnerBName: String,
        themeMode: ThemeMode,
        googlePlacesApiKey: String,
        githubSyncRepo: String,
        githubSyncToken: String
    ) -> Unit,
    onSaveGitHubSync: (repoSlug: String, token: String) -> Unit,
    onSyncNow: () -> Unit,
    onRefreshWifi: () -> Unit,
    onManualWifiSync: (String) -> Unit,
    onClearSavedAddress: () -> Unit,
    onShowMessage: (String) -> Unit,
    onSwitchPerspective: () -> Unit
) {
    val context = LocalContext.current
    var coupleCode by remember(settings.coupleCode) { mutableStateOf(settings.coupleCode) }
    var activeRole by remember(settings.activeRole) { mutableStateOf(settings.activeRole) }
    var partnerAName by remember(settings.partnerAName) { mutableStateOf(settings.partnerAName) }
    var partnerBName by remember(settings.partnerBName) { mutableStateOf(settings.partnerBName) }
    var themeMode by remember(settings.themeMode) { mutableStateOf(settings.themeMode) }
    var googlePlacesKey by remember(settings.googlePlacesApiKey) { mutableStateOf(settings.googlePlacesApiKey) }
    var githubSyncRepo by remember(settings.githubSyncRepo) { mutableStateOf(settings.githubSyncRepo) }
    var githubSyncToken by remember(settings.githubSyncToken) { mutableStateOf(settings.githubSyncToken) }
    var showGitHubToken by remember { mutableStateOf(false) }
    var manualAddress by remember(settings.lastPartnerAddress) { mutableStateOf(settings.lastPartnerAddress) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Settings & Pairing", style = MaterialTheme.typography.headlineMedium)
        }

        // Anywhere Sync via Private GitHub Repo (Works on cellular & different networks)
        item {
            SectionCard(title = "Anywhere Sync (Private GitHub Repo · Free)") {
                val cloudConfigured = settings.isGitHubSyncConfigured
                val cloudSynced = lanSyncState.lastCloudSyncedAtMillis != null

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (cloudConfigured) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(
                                    if (cloudConfigured) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outline
                                )
                        )
                        Text(
                            text = when {
                                cloudSynced -> "Auto-syncing automatically from anywhere"
                                cloudConfigured -> "Configured (${settings.githubSyncRepo}) · ready to sync"
                                else -> "Not set up yet — syncs calendar, lists, dates & nudges on any network"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Text(
                    "1. Create a private GitHub repo (e.g. DaltonShort/clover-sync).\n" +
                        "2. Create a Fine-Grained Personal Access Token for only that repo with Contents: Read and write.\n" +
                        "3. Paste both below on each phone with the same Couple Code.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = githubSyncRepo,
                    onValueChange = { githubSyncRepo = it },
                    label = { Text("Private GitHub Repo (owner/repo)") },
                    placeholder = { Text("DaltonShort/clover-sync") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = githubSyncToken,
                    onValueChange = { githubSyncToken = it },
                    label = { Text("Fine-Grained GitHub Token") },
                    placeholder = { Text("github_pat_...") },
                    singleLine = true,
                    visualTransformation = if (showGitHubToken) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showGitHubToken = !showGitHubToken }) {
                            Icon(
                                if (showGitHubToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (showGitHubToken) "Hide token" else "Show token"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                lanSyncState.lastCloudSyncMessage?.let { msg ->
                    Text(
                        msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }

                Button(
                    onClick = { onSaveGitHubSync(githubSyncRepo, githubSyncToken) },
                    enabled = !isSyncing,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.CloudDone, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (isSyncing) "Syncing..." else "Save & Sync Now")
                }
            }
        }

        // Home Wi-Fi Peer-to-Peer Sync (Zero accounts or servers)
        item {
            SectionCard(title = "Home Wi-Fi Sync (Private · Zero Accounts)") {
                val peerCount = lanSyncState.discoveredPeers.size
                val isConnected = peerCount > 0 || lanSyncState.lastSyncedAtMillis != null

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (lanSyncState.sameRoleWarning) {
                        MaterialTheme.colorScheme.errorContainer
                    } else if (isConnected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        lanSyncState.sameRoleWarning -> MaterialTheme.colorScheme.error
                                        isConnected -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.outline
                                    }
                                )
                        )
                        Text(
                            text = when {
                                lanSyncState.sameRoleWarning ->
                                    "Connected, but both phones picked the same name below!"
                                lanSyncState.connectedPartnerName != null ->
                                    "Connected to ${lanSyncState.connectedPartnerName} · auto-syncing live"
                                peerCount > 0 ->
                                    "Partner phone discovered on Home Wi-Fi"
                                settings.lastPartnerAddress.isNotBlank() ->
                                    "Using saved partner address (${settings.lastPartnerAddress})"
                                else ->
                                    "Waiting for partner phone on the same Home Wi-Fi"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (lanSyncState.sameRoleWarning) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                }

                lanSyncState.localAddress?.let { addr ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "This phone's Wi-Fi address",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                addr,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = {
                            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cb?.setPrimaryClip(ClipData.newPlainText("Clover Wi-Fi Address", addr))
                            onShowMessage("Copied $addr")
                        }) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy Wi-Fi address")
                        }
                    }
                }

                lanSyncState.lastSyncMessage?.let { msg ->
                    Text(
                        msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onSyncNow,
                        enabled = !isSyncing,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.Wifi, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (isSyncing) "Syncing..." else "Sync Now")
                    }
                    OutlinedButton(
                        onClick = onRefreshWifi,
                        enabled = !isSyncing,
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Refresh")
                    }
                }

                OutlinedTextField(
                    value = manualAddress,
                    onValueChange = { manualAddress = it },
                    label = { Text("Partner Wi-Fi address (optional fallback)") },
                    placeholder = { Text("192.168.1.42:47832") },
                    singleLine = true,
                    trailingIcon = {
                        if (manualAddress.isNotBlank()) {
                            IconButton(onClick = {
                                manualAddress = ""
                                if (settings.lastPartnerAddress.isNotBlank()) {
                                    onClearSavedAddress()
                                }
                            }) {
                                Icon(Icons.Rounded.Clear, contentDescription = "Clear address")
                            }
                        }
                    },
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
                        Text("Connect & Sync with $manualAddress")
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
            }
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
                    val highlights = remember(release.releaseNotes) {
                        AppUpdater.formatReleaseHighlights(release.releaseNotes)
                    }
                    if (highlights.isNotEmpty()) {
                        highlights.take(3).forEach { line ->
                            Text(
                                "• $line",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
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
                OutlinedButton(
                    onClick = onOpenChangelog,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.NewReleases, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("What's New / Changelog")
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
                        themeMode, googlePlacesKey, githubSyncRepo, githubSyncToken
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text("Save Settings")
            }
        }

        item {
            OutlinedButton(
                onClick = onSwitchPerspective,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Rounded.SwapHoriz, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Switch Perspective (Single-Phone Preview)")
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
