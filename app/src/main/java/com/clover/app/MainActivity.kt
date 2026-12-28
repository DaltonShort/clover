package com.clover.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.clover.app.domain.OwnerTag
import com.clover.app.ui.CloverViewModel
import com.clover.app.ui.calendar.CalendarScreen
import com.clover.app.ui.dates.DateMatchScreen
import com.clover.app.ui.home.HomeScreen
import com.clover.app.ui.lists.ListsScreen
import com.clover.app.ui.settings.SettingsScreen
import com.clover.app.ui.theme.CloverTheme
import com.clover.app.ui.update.ChangelogDialog
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private val viewModel: CloverViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val settings by viewModel.settings.collectAsState()
            CloverTheme(themeMode = settings.themeMode) {
                CloverAppRoot(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onAppResumed()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CloverAppRoot(viewModel: CloverViewModel) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsState()
    val milestones by viewModel.milestones.collectAsState()
    val events by viewModel.calendarEvents.collectAsState()
    val listItems by viewModel.listItems.collectAsState()
    val dateIdeas by viewModel.dateIdeas.collectAsState()
    val notifications by viewModel.notifications.collectAsState()
    val statusBanner by viewModel.statusBanner.collectAsState()
    val matchedCelebration by viewModel.matchedCelebration.collectAsState()
    val isDiscovering by viewModel.isDiscovering.collectAsState()
    val isSyncing by viewModel.isSyncing.collectAsState()
    val updateState by viewModel.updateState.collectAsState()
    val lanSyncState by viewModel.lanSyncState.collectAsState()

    var currentTab by remember { mutableIntStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    var showChangelog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    // Request Android 13+ notification permission once for reminders & nudges
    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(statusBanner) {
        statusBanner?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearStatus()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    if (showSettings) {
                        Text(
                            text = "Settings",
                            style = MaterialTheme.typography.headlineSmall
                        )
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Clover",
                                style = MaterialTheme.typography.headlineSmall
                            )
                            val isConnected = settings.isGitHubSyncConfigured ||
                                lanSyncState.discoveredPeers.isNotEmpty() ||
                                lanSyncState.lastSyncedAtMillis != null ||
                                lanSyncState.lastCloudSyncedAtMillis != null
                            val pillLabel = when {
                                isSyncing -> "Syncing..."
                                lanSyncState.sameRoleWarning -> "Check role"
                                lanSyncState.hasPendingChanges -> "Pending sync"
                                lanSyncState.lastCloudSyncedAtMillis != null -> "Auto-synced"
                                lanSyncState.connectedPartnerName != null -> "Synced · ${lanSyncState.connectedPartnerName}"
                                settings.isGitHubSyncConfigured -> "Anywhere sync"
                                isConnected -> "Wi-Fi ready"
                                else -> "Home Wi-Fi"
                            }
                            val dotColor = when {
                                lanSyncState.sameRoleWarning -> MaterialTheme.colorScheme.error
                                isConnected -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.outline
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                modifier = Modifier.clickable { showSettings = true }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(dotColor)
                                    )
                                    Text(
                                        text = pillLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                },
                navigationIcon = {
                    if (showSettings) {
                        IconButton(onClick = { showSettings = false }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = {
                    if (!showSettings) {
                        IconButton(onClick = { viewModel.syncNow() }, enabled = !isSyncing) {
                            Icon(Icons.Rounded.Sync, contentDescription = "Sync over Home Wi-Fi")
                        }
                        IconButton(onClick = { showSettings = true }) {
                            BadgedBox(
                                badge = {
                                    if (updateState.availableRelease != null) {
                                        Badge()
                                    }
                                }
                            ) {
                                Icon(Icons.Rounded.Settings, contentDescription = "Settings")
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.primary
                )
            )
        },
        bottomBar = {
            if (!showSettings) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    NavigationBarItem(
                        selected = currentTab == 0,
                        onClick = { currentTab = 0 },
                        icon = { Icon(Icons.Rounded.Home, contentDescription = "Home") },
                        label = { Text("Home") }
                    )
                    NavigationBarItem(
                        selected = currentTab == 1,
                        onClick = { currentTab = 1 },
                        icon = { Icon(Icons.Rounded.CalendarMonth, contentDescription = "Calendar") },
                        label = { Text("Calendar") }
                    )
                    NavigationBarItem(
                        selected = currentTab == 2,
                        onClick = { currentTab = 2 },
                        icon = { Icon(Icons.Rounded.Favorite, contentDescription = "Dates") },
                        label = { Text("Dates") }
                    )
                    NavigationBarItem(
                        selected = currentTab == 3,
                        onClick = { currentTab = 3 },
                        icon = { Icon(Icons.Rounded.Checklist, contentDescription = "Lists") },
                        label = { Text("Lists") }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (showSettings) {
                SettingsScreen(
                    settings = settings,
                    isSyncing = isSyncing,
                    lanSyncState = lanSyncState,
                    updateState = updateState,
                    onCheckForUpdates = { viewModel.checkForUpdates(silent = false) },
                    onInstallUpdate = { viewModel.downloadAndInstallUpdate() },
                    onOpenChangelog = { showChangelog = true },
                    onSaveSettings = { code, role, nameA, nameB, theme, placesKey, ghRepo, ghToken ->
                        viewModel.updateSettings(code, role, nameA, nameB, theme, placesKey, ghRepo, ghToken)
                    },
                    onSaveGitHubSync = { ghRepo, ghToken ->
                        viewModel.saveGitHubSyncSettings(ghRepo, ghToken)
                    },
                    onSyncNow = { viewModel.syncNow() },
                    onRefreshWifi = { viewModel.refreshWifiDiscovery() },
                    onManualWifiSync = { viewModel.syncWithManualAddress(it) },
                    onClearSavedAddress = { viewModel.clearSavedPartnerAddress() },
                    onShowMessage = { viewModel.showStatus(it) },
                    onSwitchPerspective = { viewModel.switchLocalPerspective() }
                )
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (lanSyncState.sameRoleWarning) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Rounded.Warning,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "Both phones are set to the same partner. Pick your own name on each phone.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                                TextButton(onClick = { showSettings = true }) {
                                    Text("Fix")
                                }
                            }
                        }
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        when (currentTab) {
                    0 -> HomeScreen(
                        settings = settings,
                        milestones = milestones,
                        events = events,
                        listItems = listItems,
                        dateIdeas = dateIdeas,
                        notifications = notifications,
                        updateState = updateState,
                        onInstallUpdate = { viewModel.downloadAndInstallUpdate() },
                        onOpenChangelog = { showChangelog = true },
                        onSendNudge = { viewModel.sendNudge(it) },
                        onSaveMilestone = { title, date, repeat -> viewModel.saveMilestone(title, date, repeat) },
                        onDeleteMilestone = { viewModel.deleteMilestone(it) },
                        onMarkNotificationRead = { viewModel.markNotificationRead(it) },
                        onClearNotifications = { viewModel.clearNotifications() },
                        onNavigateTab = { currentTab = it }
                    )
                    1 -> CalendarScreen(
                        settings = settings,
                        events = events,
                        onSaveEvent = { title, date, time, notes, owner, rem, existingId ->
                            viewModel.saveEvent(title, date, time, notes, owner, rem, existingId)
                        },
                        onDeleteEvent = { viewModel.deleteEvent(it) },
                        onImportIcs = { viewModel.importIcs(it) },
                        onImportDeviceCalendar = { viewModel.importDeviceCalendarEvents(it) },
                        onExportIcs = { viewModel.exportIcs() },
                        onShowMessage = { viewModel.showStatus(it) }
                    )
                    2 -> DateMatchScreen(
                        settings = settings,
                        ideas = dateIdeas,
                        isDiscovering = isDiscovering,
                        onSwipe = { idea, liked -> viewModel.swipeIdea(idea, liked) },
                        onAddCustomIdea = { title, cat, city, notes -> viewModel.addCustomDateIdea(title, cat, city, notes) },
                        onDiscoverPlaces = { city, lat, lon, cat -> viewModel.discoverPlaces(city, lat, lon, cat) },
                        onEnrichIdea = { viewModel.enrichDateIdeaVisual(it) },
                        onToggleCompleted = { viewModel.toggleDateCompleted(it) },
                        onScheduleMatch = { idea ->
                            viewModel.saveEvent(
                                title = idea.title,
                                eventDate = LocalDate.now().plusDays(2).toString(),
                                eventTime = "18:30",
                                notes = listOfNotNull(idea.address.takeIf { it.isNotBlank() }, idea.notes.takeIf { it.isNotBlank() }).joinToString(" — "),
                                ownerTag = OwnerTag.BOTH,
                                reminderMinutesBefore = 60
                            )
                            currentTab = 1
                        },
                        onShowMessage = { viewModel.showStatus(it) }
                    )
                    3 -> ListsScreen(
                        settings = settings,
                        items = listItems,
                        onAddItem = { listName, title -> viewModel.addListItem(listName, title) },
                        onToggleItem = { viewModel.toggleListItem(it) },
                        onDeleteItem = { viewModel.deleteListItem(it) },
                        onClearCompleted = { viewModel.clearCompleted(it) }
                    )
                        }
                    }
                }
            }
        }
    }

    if (showChangelog) {
        ChangelogDialog(
            updateState = updateState,
            onInstallUpdate = { viewModel.downloadAndInstallUpdate() },
            onDismiss = { showChangelog = false }
        )
    }

    matchedCelebration?.let { matched ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissMatchCelebration() },
            title = { Text("It's a Match! ❤️") },
            text = {
                Column {
                    Text(
                        text = "You and ${settings.otherPartnerName} both swiped yes on:",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = matched.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    Text(
                        text = "Saved to your Matched Collection.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.dismissMatchCelebration()
                    viewModel.saveEvent(
                        title = matched.title,
                        eventDate = LocalDate.now().plusDays(2).toString(),
                        eventTime = "18:30",
                        notes = matched.address.ifBlank { matched.notes },
                        ownerTag = OwnerTag.BOTH,
                        reminderMinutesBefore = 60
                    )
                }) {
                    Text("Schedule It")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissMatchCelebration() }) {
                    Text("Keep Swiping")
                }
            }
        )
    }
}
