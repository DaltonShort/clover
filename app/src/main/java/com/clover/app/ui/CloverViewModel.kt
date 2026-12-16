package com.clover.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.clover.app.BuildConfig
import com.clover.app.CloverApplication
import com.clover.app.data.CloverRepository
import com.clover.app.data.local.CloverSettings
import com.clover.app.data.sync.DiscoveredPeer
import com.clover.app.data.sync.LanSyncDiscovery
import com.clover.app.data.sync.LanSyncServer
import com.clover.app.data.update.AppUpdater
import com.clover.app.data.update.ReleaseInfo
import com.clover.app.domain.ActivityNotification
import com.clover.app.domain.CalendarEvent
import com.clover.app.domain.DateCategory
import com.clover.app.domain.DateIdea
import com.clover.app.domain.ListItem
import com.clover.app.domain.Milestone
import com.clover.app.domain.OwnerTag
import com.clover.app.domain.PartnerRole
import com.clover.app.domain.ThemeMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

data class UpdateUiState(
    val currentVersion: String = BuildConfig.VERSION_NAME,
    val isChecking: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Int = 0,
    val availableRelease: ReleaseInfo? = null,
    val statusText: String? = null
)

data class LanSyncUiState(
    val localAddress: String? = null,
    val discoveredPeers: List<DiscoveredPeer> = emptyList(),
    val lastSyncMessage: String? = null
)

class CloverViewModel(application: Application) : AndroidViewModel(application) {
    val repo: CloverRepository = (application as CloverApplication).repository
    private val appUpdater = AppUpdater()
    private val lanSyncDiscovery = LanSyncDiscovery(application)
    private val lanSyncServer = LanSyncServer { incoming ->
        repo.mergeIncomingSyncPayload(incoming).also { result ->
            result.onSuccess {
                val label = incoming.senderName.ifBlank { settings.value.otherPartnerName }
                _lanSyncState.value = _lanSyncState.value.copy(
                    lastSyncMessage = "Synced with $label over Home Wi-Fi"
                )
            }
        }
    }

    val settings: StateFlow<CloverSettings> = repo.settings
    val milestones: StateFlow<List<Milestone>> =
        repo.milestones.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val calendarEvents: StateFlow<List<CalendarEvent>> =
        repo.calendarEvents.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val listItems: StateFlow<List<ListItem>> =
        repo.listItems.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val dateIdeas: StateFlow<List<DateIdea>> =
        repo.dateIdeas.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val notifications: StateFlow<List<ActivityNotification>> =
        repo.notifications.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _matchedCelebration = MutableStateFlow<DateIdea?>(null)
    val matchedCelebration: StateFlow<DateIdea?> = _matchedCelebration.asStateFlow()

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _updateState = MutableStateFlow(UpdateUiState())
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    private val _lanSyncState = MutableStateFlow(LanSyncUiState())
    val lanSyncState: StateFlow<LanSyncUiState> = _lanSyncState.asStateFlow()

    private var activeDiscoveryCode: String = ""

    init {
        viewModelScope.launch {
            repo.purgeLegacyMockData()
            repo.rescheduleAllReminders()
            startLanSync(settings.value.coupleCode)
            checkForUpdates(silent = true)
        }
        // Track discovered partner phones on Home Wi-Fi and auto-sync when one appears
        viewModelScope.launch {
            lanSyncDiscovery.peers.collect { peers ->
                val hadPeers = _lanSyncState.value.discoveredPeers.isNotEmpty()
                _lanSyncState.value = _lanSyncState.value.copy(discoveredPeers = peers)
                if (!hadPeers && peers.isNotEmpty()) {
                    syncOverWifi(silent = true)
                }
            }
        }
        // Keep both phones in sync every 20s while both apps are open on Home Wi-Fi
        viewModelScope.launch {
            while (true) {
                delay(20_000)
                if (_lanSyncState.value.discoveredPeers.isNotEmpty()) {
                    syncOverWifi(silent = true)
                }
            }
        }
    }

    private fun startLanSync(coupleCode: String) {
        val port = runCatching { lanSyncServer.start(viewModelScope) }.getOrDefault(0)
        val localIp = LanSyncDiscovery.getLocalIpv4Address()
        _lanSyncState.value = _lanSyncState.value.copy(
            localAddress = if (localIp != null && port > 0) "$localIp:$port" else null
        )
        if (port > 0) {
            activeDiscoveryCode = coupleCode
            lanSyncDiscovery.start(port, coupleCode)
        }
    }

    override fun onCleared() {
        lanSyncDiscovery.stop()
        lanSyncServer.stop()
        super.onCleared()
    }

    fun showStatus(message: String) {
        _statusBanner.value = message
    }

    fun clearStatus() {
        _statusBanner.value = null
    }

    fun dismissMatchCelebration() {
        _matchedCelebration.value = null
    }

    fun sendNudge(customMessage: String? = null) = viewModelScope.launch {
        repo.sendNudge(customMessage)
        showStatus(if (customMessage.isNullOrBlank()) "Sent 'Thinking about you ❤️'" else "Sent note to ${settings.value.otherPartnerName} ❤️")
    }

    fun markNotificationRead(notif: ActivityNotification) = viewModelScope.launch {
        repo.markNotificationRead(notif)
    }

    fun clearNotifications() = viewModelScope.launch {
        repo.clearReadNotifications()
        showStatus("Notifications cleared")
    }

    fun saveMilestone(title: String, targetDate: String, repeatYearly: Boolean, iconName: String = "heart", existingId: String? = null) =
        viewModelScope.launch {
            repo.saveMilestone(
                Milestone(
                    id = existingId ?: UUID.randomUUID().toString(),
                    coupleCode = settings.value.coupleCode,
                    title = title.trim(),
                    targetDate = targetDate.trim(),
                    iconName = iconName,
                    repeatYearly = repeatYearly
                )
            )
            showStatus("Saved milestone: $title")
        }

    fun deleteMilestone(m: Milestone) = viewModelScope.launch {
        repo.deleteMilestone(m)
    }

    fun saveEvent(
        title: String,
        eventDate: String,
        eventTime: String?,
        notes: String,
        ownerTag: OwnerTag,
        reminderMinutesBefore: Int?,
        existingId: String? = null
    ) = viewModelScope.launch {
        repo.saveEvent(
            CalendarEvent(
                id = existingId ?: UUID.randomUUID().toString(),
                coupleCode = settings.value.coupleCode,
                title = title.trim(),
                eventDate = eventDate,
                eventTime = eventTime?.trim()?.takeIf { it.isNotBlank() },
                notes = notes.trim(),
                ownerTag = ownerTag,
                reminderMinutesBefore = reminderMinutesBefore
            )
        )
        showStatus("Saved event: $title")
    }

    fun deleteEvent(event: CalendarEvent) = viewModelScope.launch {
        repo.deleteEvent(event)
        showStatus("Deleted event")
    }

    fun importIcs(content: String) = viewModelScope.launch {
        val result = runCatching { repo.importCalendarIcs(content) }
        result.onSuccess { count ->
            showStatus(if (count > 0) "Imported $count calendar event(s)" else "No events found in .ics file")
        }.onFailure {
            showStatus("Could not parse .ics file")
        }
    }

    suspend fun exportIcs(): String = repo.exportCalendarIcs()

    fun addListItem(listName: String, title: String) = viewModelScope.launch {
        if (title.isBlank()) return@launch
        repo.addListItem(listName, title)
    }

    fun toggleListItem(item: ListItem) = viewModelScope.launch {
        repo.toggleListItem(item)
    }

    fun clearCompleted(listName: String) = viewModelScope.launch {
        repo.clearCompletedListItems(listName)
    }

    fun swipeIdea(idea: DateIdea, liked: Boolean) = viewModelScope.launch {
        val matched = repo.swipeIdea(idea, liked)
        if (matched) {
            _matchedCelebration.value = idea
        }
    }

    fun addCustomDateIdea(title: String, category: DateCategory, city: String, notes: String) = viewModelScope.launch {
        if (title.isBlank()) return@launch
        repo.saveDateIdea(
            DateIdea(
                id = UUID.randomUUID().toString(),
                coupleCode = settings.value.coupleCode,
                title = title.trim(),
                category = category,
                city = city.trim(),
                notes = notes.trim()
            )
        )
        showStatus("Added '$title' to Date Match deck")
    }

    fun toggleDateCompleted(idea: DateIdea) = viewModelScope.launch {
        repo.toggleDateCompleted(idea)
    }

    fun discoverPlaces(cityQuery: String?, lat: Double?, lon: Double?, category: DateCategory) = viewModelScope.launch {
        _isDiscovering.value = true
        val count = runCatching { repo.discoverNearbyPlaces(cityQuery, lat, lon, category) }.getOrDefault(-1)
        _isDiscovering.value = false
        when {
            count > 0 -> showStatus("Added $count new ${category.label.lowercase()} to your swipe deck!")
            count == 0 -> showStatus("No new places found — try a nearby city or another category")
            else -> showStatus("Couldn't reach places service — check internet connection")
        }
    }

    fun syncNow() = syncOverWifi(silent = false)

    fun syncOverWifi(silent: Boolean = false) = viewModelScope.launch {
        val peers = _lanSyncState.value.discoveredPeers
        if (peers.isEmpty()) {
            if (!silent) {
                showStatus("No partner phone found on Wi-Fi yet — open Clover on both phones on the same Wi-Fi")
            }
            return@launch
        }
        _isSyncing.value = true
        val peer = peers.first()
        val result = repo.syncWithLanPeer(peer.host, peer.port)
        _isSyncing.value = false
        result.onSuccess { msg ->
            _lanSyncState.value = _lanSyncState.value.copy(lastSyncMessage = msg)
            if (!silent) showStatus(msg)
        }.onFailure { err ->
            val msg = err.message ?: "Wi-Fi sync failed"
            if (!silent) showStatus(msg)
        }
    }

    fun syncWithManualAddress(rawAddress: String) = viewModelScope.launch {
        val trimmed = rawAddress.trim()
        val colonIdx = trimmed.lastIndexOf(':')
        if (colonIdx <= 0) {
            showStatus("Enter partner's address as IP:port (e.g. 192.168.1.42:54321)")
            return@launch
        }
        val host = trimmed.substring(0, colonIdx).trim()
        val port = trimmed.substring(colonIdx + 1).trim().toIntOrNull()
        if (host.isBlank() || port == null || port !in 1..65535) {
            showStatus("Invalid IP:port address")
            return@launch
        }
        _isSyncing.value = true
        val result = repo.syncWithLanPeer(host, port)
        _isSyncing.value = false
        result.onSuccess { msg ->
            _lanSyncState.value = _lanSyncState.value.copy(lastSyncMessage = msg)
            showStatus(msg)
        }.onFailure { err ->
            showStatus(err.message ?: "Couldn't connect to $trimmed")
        }
    }

    fun switchLocalPerspective() {
        repo.prefs.update { it.copy(activeRole = it.activeRole.other()) }
        showStatus("Switched perspective to ${settings.value.activePartnerName}")
    }

    fun checkForUpdates(silent: Boolean = false) = viewModelScope.launch {
        _updateState.value = _updateState.value.copy(isChecking = true, statusText = if (silent) _updateState.value.statusText else "Checking GitHub Releases...")
        val result = appUpdater.checkForUpdate(BuildConfig.VERSION_NAME)
        result.onSuccess { release ->
            if (release != null) {
                _updateState.value = _updateState.value.copy(
                    isChecking = false,
                    availableRelease = release,
                    statusText = "Update available: ${release.tagName}"
                )
                if (!silent) showStatus("Update ${release.tagName} is ready to install!")
            } else {
                _updateState.value = _updateState.value.copy(
                    isChecking = false,
                    availableRelease = null,
                    statusText = if (silent) null else "You're on the latest version (v${BuildConfig.VERSION_NAME})"
                )
                if (!silent) showStatus("Clover is up to date (v${BuildConfig.VERSION_NAME})")
            }
        }.onFailure { err ->
            _updateState.value = _updateState.value.copy(
                isChecking = false,
                statusText = if (silent) null else "Couldn't check for updates: ${err.message ?: "network error"}"
            )
            if (!silent) showStatus("Couldn't check for updates right now")
        }
    }

    fun downloadAndInstallUpdate() = viewModelScope.launch {
        val release = _updateState.value.availableRelease ?: return@launch
        val appContext = getApplication<Application>()
        if (!AppUpdater.canInstallPackages(appContext)) {
            showStatus("Allow Clover to install updates, then tap Install Update again")
            appContext.startActivity(AppUpdater.buildUnknownSourcesSettingsIntent(appContext))
            return@launch
        }

        _updateState.value = _updateState.value.copy(
            isDownloading = true,
            downloadProgress = 0,
            statusText = "Downloading ${release.tagName}..."
        )
        val result = appUpdater.downloadApk(appContext, release.downloadUrl) { pct ->
            _updateState.value = _updateState.value.copy(downloadProgress = pct)
        }
        result.onSuccess { apkFile ->
            _updateState.value = _updateState.value.copy(
                isDownloading = false,
                downloadProgress = 100,
                statusText = "Opening Android installer..."
            )
            appContext.startActivity(AppUpdater.buildInstallIntent(appContext, apkFile))
        }.onFailure { err ->
            _updateState.value = _updateState.value.copy(
                isDownloading = false,
                statusText = "Download failed: ${err.message ?: "network error"}"
            )
            showStatus("Update download failed")
        }
    }

    fun updateSettings(
        coupleCode: String,
        activeRole: PartnerRole,
        partnerAName: String,
        partnerBName: String,
        themeMode: ThemeMode,
        googlePlacesApiKey: String
    ) {
        repo.prefs.update {
            it.copy(
                coupleCode = coupleCode,
                activeRole = activeRole,
                partnerAName = partnerAName,
                partnerBName = partnerBName,
                themeMode = themeMode,
                googlePlacesApiKey = googlePlacesApiKey
            )
        }
        val normalized = settings.value.coupleCode
        if (normalized != activeDiscoveryCode) {
            startLanSync(normalized)
        }
        showStatus("Settings saved")
    }
}
