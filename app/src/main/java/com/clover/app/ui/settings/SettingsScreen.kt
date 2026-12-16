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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.clover.app.data.local.CloverSettings
import com.clover.app.domain.PartnerRole
import com.clover.app.domain.SyncMerger
import com.clover.app.domain.ThemeMode
import com.clover.app.ui.UpdateUiState

@Composable
fun SettingsScreen(
    settings: CloverSettings,
    isSyncing: Boolean,
    updateState: UpdateUiState,
    onCheckForUpdates: () -> Unit,
    onInstallUpdate: () -> Unit,
    onSaveSettings: (
        coupleCode: String,
        activeRole: PartnerRole,
        partnerAName: String,
        partnerBName: String,
        themeMode: ThemeMode,
        supabaseUrl: String,
        supabaseAnonKey: String,
        googlePlacesApiKey: String
    ) -> Unit,
    onSyncNow: () -> Unit,
    onSwitchPerspective: () -> Unit
) {
    var coupleCode by remember(settings.coupleCode) { mutableStateOf(settings.coupleCode) }
    var activeRole by remember(settings.activeRole) { mutableStateOf(settings.activeRole) }
    var partnerAName by remember(settings.partnerAName) { mutableStateOf(settings.partnerAName) }
    var partnerBName by remember(settings.partnerBName) { mutableStateOf(settings.partnerBName) }
    var themeMode by remember(settings.themeMode) { mutableStateOf(settings.themeMode) }
    var supabaseUrl by remember(settings.supabaseUrl) { mutableStateOf(settings.supabaseUrl) }
    var supabaseAnonKey by remember(settings.supabaseAnonKey) { mutableStateOf(settings.supabaseAnonKey) }
    var googlePlacesKey by remember(settings.googlePlacesApiKey) { mutableStateOf(settings.googlePlacesApiKey) }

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

        // Couple Space & Partner Identity
        item {
            SectionCard(title = "Couple Invite Code & Names") {
                OutlinedTextField(
                    value = coupleCode,
                    onValueChange = { coupleCode = it.uppercase().take(12) },
                    label = { Text("Couple Invite Code (enter same code on both phones)") },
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
                        label = { Text("Partner A") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = partnerBName,
                        onValueChange = { partnerBName = it },
                        label = { Text("Partner B") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text("This phone is:", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = activeRole == PartnerRole.PARTNER_A,
                        onClick = { activeRole = PartnerRole.PARTNER_A },
                        label = { Text(partnerAName.ifBlank { "Partner A" }) }
                    )
                    FilterChip(
                        selected = activeRole == PartnerRole.PARTNER_B,
                        onClick = { activeRole = PartnerRole.PARTNER_B },
                        label = { Text(partnerBName.ifBlank { "Partner B" }) }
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

        // Supabase Two-Phone Sync
        item {
            SectionCard(title = "Two-Phone Sync (Supabase Free Tier)") {
                Text(
                    "Optional: paste your free Supabase Project URL & Anon Key so both phones stay synced. Works 100% locally without it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = supabaseUrl,
                    onValueChange = { supabaseUrl = it },
                    label = { Text("Supabase Project URL") },
                    placeholder = { Text("https://xxxx.supabase.co") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = supabaseAnonKey,
                    onValueChange = { supabaseAnonKey = it },
                    label = { Text("Supabase Anon Key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = onSyncNow,
                    enabled = !isSyncing,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.Sync, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (isSyncing) "Syncing..." else "Sync Now")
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
                        themeMode, supabaseUrl, supabaseAnonKey, googlePlacesKey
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
