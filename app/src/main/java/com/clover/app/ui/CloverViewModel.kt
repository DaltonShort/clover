package com.clover.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.clover.app.BuildConfig
import com.clover.app.CloverApplication
import com.clover.app.data.CloverRepository
import com.clover.app.data.local.CloverSettings
import com.clover.app.data.sync.CloverSyncWorker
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
import kotlinx.coroutines.Job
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
    val connectedPartnerName: String? = null,
    val lastSyncedAtMillis: Long? = null,
    val lastSyncMessage: String? = null,
    val sameRoleWarning: Boolean = false,
    val lastCloudSyncedAtMillis: Long? = null,
    val lastCloudSyncMessage: String? = null,
    val hasPendingChanges: Boolean = false
)

class CloverViewModel(application: Application) : AndroidViewModel(application) {
    val repo: CloverRepository = (application as CloverApplication).repository
    private val appUpdater = AppUpdater()
    private val lanSyncDiscovery = LanSyncDiscovery(application)
    private val lanSyncServer = LanSyncServer(
        onPeerAddressDiscovered = { ip, port -> rememberPartnerAddress(ip, port) }
    ) { incoming ->
        if (incoming.senderDeviceId.isNotBlank() && incoming.senderDeviceId == repo.localDeviceId) {
            return@LanSyncServer Result.failure(IllegalStateException("Ignored self-sync request"))
        }
        val sameRole = incoming.senderRole == settings.value.activeRole
        repo.mergeIncomingSyncPayload(incoming).also { result ->
            result.onSuccess {
                val label = incoming.senderName.ifBlank { settings.value.otherPartnerName }
                _lanSyncState.value = _lanSyncState.value.copy(
                    connectedPartnerName = label,
                    lastSyncedAtMillis = System.currentTimeMillis(),
                    lastSyncMessage = if (sameRole) {
                        "Connected to $label — both phones are set to the same partner!"
                    } else {
                        "Synced with $label over Home Wi-Fi"
                    },
                    sameRoleWarning = sameRole,
                    hasPendingChanges = false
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
    private var autoSyncJob: Job? = null
    private var syncInFlight: Boolean = false
    private var pendingResync: Boolean = false
    private var lastUpdateCheckAtMillis: Long = 0L

    init {
        viewModelScope.launch {
            repo.purgeLegacyMockData()
            repo.rescheduleAllReminders()
            startLanSync(settings.value.coupleCode)
            checkForUpdates(silent = true)
            if (settings.value.isGitHubSyncConfigured || settings.value.lastPartnerAddress.isNotBlank()) {
                syncAll(silent = true)
            }
        }
        // Track discovered partner phones on Home Wi-Fi and auto-sync immediately when a new/updated peer appears
        viewModelScope.launch {
            var previousEndpoints = emptySet<String>()
            lanSyncDiscovery.peers.collect { peers ->
                val endpoints = peers.map { "${it.host}:${it.port}" }.toSet()
                _lanSyncState.value = _lanSyncState.value.copy(discoveredPeers = peers)
                val hasNewEndpoint = endpoints.any { it !in previousEndpoints }
                previousEndpoints = endpoints
                if (hasNewEndpoint && peers.isNotEmpty()) {
                    syncAll(silent = true)
                }
            }
        }
        // Keep both phones in sync automatically while Clover is open (retries fast when changes are pending)
        viewModelScope.launch {
            while (true) {
                val intervalMs = if (_lanSyncState.value.hasPendingChanges) 4_000L else 15_000L
                delay(intervalMs)
                val s = settings.value
                if (s.isGitHubSyncConfigured || _lanSyncState.value.discoveredPeers.isNotEmpty() || s.lastPartnerAddress.isNotBlank()) {
                    syncAll(silent = true)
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

    fun onAppResumed() {
        val currentIp = LanSyncDiscovery.getLocalIpv4Address()
        val currentPort = lanSyncServer.port
        val expectedAddr = if (currentIp != null && currentPort > 0) "$currentIp:$currentPort" else null
        if (!lanSyncServer.isRunning || expectedAddr != _lanSyncState.value.localAddress) {
            startLanSync(settings.value.coupleCode)
        } else {
            _lanSyncState.value = _lanSyncState.value.copy(localAddress = expectedAddr)
        }
        if (settings.value.isGitHubSyncConfigured ||
            _lanSyncState.value.discoveredPeers.isNotEmpty() ||
            settings.value.lastPartnerAddress.isNotBlank()
        ) {
            syncAll(silent = true)
        }
        val now = System.currentTimeMillis()
        if (!_updateState.value.isChecking && now - lastUpdateCheckAtMillis > UPDATE_CHECK_INTERVAL_MS) {
            checkForUpdates(silent = true)
        }
    }

    fun refreshWifiDiscovery() {
        startLanSync(settings.value.coupleCode)
        showStatus("Refreshed Home Wi-Fi discovery")
        scheduleAutoSync(immediate = true)
    }

    private fun rememberPartnerAddress(host: String, port: Int) {
        if (host.isBlank() || port !in 1..65535) return
        val localAddresses = LanSyncDiscovery.getAllLocalIpv4Addresses()
        if (host in localAddresses || host == "127.0.0.1" || host == "::1") return
        val normalized = "$host:$port"
        if (settings.value.lastPartnerAddress != normalized) {
            repo.prefs.update { it.copy(lastPartnerAddress = normalized) }
        }
    }

    private fun scheduleAutoSync(immediate: Boolean = false) {
        val s = settings.value
        val canSyncNow = s.isGitHubSyncConfigured ||
            _lanSyncState.value.discoveredPeers.isNotEmpty() ||
            s.lastPartnerAddress.isNotBlank()
        _lanSyncState.value = _lanSyncState.value.copy(hasPendingChanges = true)
        if (s.isGitHubSyncConfigured || s.lastPartnerAddress.isNotBlank()) {
            CloverSyncWorker.enqueueImmediatePush(getApplication())
        }
        if (!canSyncNow) return
        autoSyncJob?.cancel()
        autoSyncJob = viewModelScope.launch {
            if (!immediate) delay(250)
            syncAll(silent = true)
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
        scheduleAutoSync(immediate = true)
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
            scheduleAutoSync()
        }

    fun deleteMilestone(m: Milestone) = viewModelScope.launch {
        repo.deleteMilestone(m)
        scheduleAutoSync()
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
        scheduleAutoSync(immediate = true)
    }

    fun deleteEvent(event: CalendarEvent) = viewModelScope.launch {
        repo.deleteEvent(event)
        showStatus("Deleted event")
        scheduleAutoSync(immediate = true)
    }

    fun importIcs(content: String) = viewModelScope.launch {
        val result = runCatching { repo.importCalendarIcs(content) }
        result.onSuccess { count ->
            showStatus(
                if (count > 0) "Imported $count event(s) — syncing to both calendars"
                else "No events found in .ics file"
            )
            if (count > 0) scheduleAutoSync(immediate = true)
        }.onFailure {
            showStatus("Could not parse .ics file")
        }
    }

    fun importDeviceCalendarEvents(events: List<CalendarEvent>) = viewModelScope.launch {
        val result = runCatching { repo.importCalendarEvents(events) }
        result.onSuccess { count ->
            showStatus(
                if (count > 0) "Imported $count Google Calendar event(s) — syncing to both phones"
                else "No upcoming events found in selected calendar(s)"
            )
            if (count > 0) scheduleAutoSync(immediate = true)
        }.onFailure {
            showStatus("Could not import Google Calendar events")
        }
    }

    suspend fun exportIcs(): String = repo.exportCalendarIcs()

    fun addListItem(listName: String, title: String) = viewModelScope.launch {
        if (title.isBlank()) return@launch
        repo.addListItem(listName, title)
        scheduleAutoSync()
    }

    fun toggleListItem(item: ListItem) = viewModelScope.launch {
        repo.toggleListItem(item)
        scheduleAutoSync()
    }

    fun deleteListItem(item: ListItem) = viewModelScope.launch {
        repo.deleteListItem(item)
        scheduleAutoSync()
    }

    fun clearCompleted(listName: String) = viewModelScope.launch {
        repo.clearCompletedListItems(listName)
        scheduleAutoSync()
    }

    fun swipeIdea(idea: DateIdea, liked: Boolean) = viewModelScope.launch {
        val matched = repo.swipeIdea(idea, liked)
        if (matched) {
            _matchedCelebration.value = idea
        }
        scheduleAutoSync()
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
        scheduleAutoSync()
    }

    fun toggleDateCompleted(idea: DateIdea) = viewModelScope.launch {
        repo.toggleDateCompleted(idea)
        scheduleAutoSync()
    }

    private val attemptedEnrichIds = mutableSetOf<String>()

    fun enrichDateIdeaVisual(idea: DateIdea) {
        if (idea.imageUrl.isNotBlank()) return
        if (!idea.id.startsWith("osm_") && !idea.id.startsWith("gp_")) return
        if (!attemptedEnrichIds.add(idea.id)) return
        viewModelScope.launch {
            runCatching { repo.enrichDateIdeaIfMissingImage(idea) }
        }
    }

    fun discoverPlaces(cityQuery: String?, lat: Double?, lon: Double?, category: DateCategory) = viewModelScope.launch {
        _isDiscovering.value = true
        val count = runCatching { repo.discoverNearbyPlaces(cityQuery, lat, lon, category) }.getOrDefault(-1)
        _isDiscovering.value = false
        when {
            count > 0 -> {
                showStatus("Added $count new ${category.label.lowercase()} to your swipe deck!")
                scheduleAutoSync()
            }
            count == 0 -> showStatus("No new places found — try a nearby city or another category")
            else -> showStatus("Couldn't reach places service — check internet connection")
        }
    }

    fun syncNow() = syncAll(silent = false)

    private fun parseHostPort(raw: String): Pair<String, Int>? {
        val trimmed = raw.trim()
        val colonIdx = trimmed.lastIndexOf(':')
        if (colonIdx <= 0) return null
        val host = trimmed.substring(0, colonIdx).trim()
        val port = trimmed.substring(colonIdx + 1).trim().toIntOrNull() ?: return null
        if (host.isBlank() || port !in 1..65535) return null
        return host to port
    }

    fun syncAll(silent: Boolean = false) = viewModelScope.launch {
        if (syncInFlight) {
            pendingResync = true
            return@launch
        }
        syncInFlight = true
        _isSyncing.value = true
        try {
            var currentSilent = silent
            do {
                pendingResync = false
                runSyncCycle(currentSilent)
                currentSilent = true
            } while (pendingResync)
        } finally {
            syncInFlight = false
            _isSyncing.value = false
        }
    }

    private suspend fun runSyncCycle(silent: Boolean) {
        val s = settings.value
        val localAddresses = LanSyncDiscovery.getAllLocalIpv4Addresses()
        val discovered = _lanSyncState.value.discoveredPeers.firstOrNull { peer ->
            peer.host !in localAddresses && peer.host != "127.0.0.1" && peer.host != "::1"
        }
        val fallback = parseHostPort(s.lastPartnerAddress)?.takeUnless { (host, _) ->
            host in localAddresses || host == "127.0.0.1" || host == "::1"
        }
        val lanTarget = when {
            discovered != null -> discovered.host to discovered.port
            fallback != null -> fallback
            else -> null
        }

        if (!s.isGitHubSyncConfigured && lanTarget == null) {
            if (!silent) {
                showStatus("Set up Anywhere Sync in Settings, or open Clover on both phones on Home Wi-Fi")
            }
            return
        }

        var cloudSucceeded = false
        var cloudMsg: String? = null
        var cloudSameRoleWarn = false
        if (s.isGitHubSyncConfigured) {
            val cloudResult = repo.syncWithGitHubRepo()
            cloudResult.onSuccess { outcome ->
                cloudSucceeded = true
                cloudSameRoleWarn = outcome.sameRoleWarning
                val msg = when {
                    outcome.sameRoleWarning -> "Synced, but both phones are set to the same partner! Pick your own name in Settings."
                    outcome.pushedChanges && outcome.pulledChanges -> "Synced both ways via GitHub"
                    outcome.pushedChanges -> "Uploaded changes to GitHub sync"
                    outcome.pulledChanges -> "Updated from partner via GitHub"
                    else -> "Up to date via GitHub sync"
                }
                cloudMsg = msg
                _lanSyncState.value = _lanSyncState.value.copy(
                    lastCloudSyncedAtMillis = System.currentTimeMillis(),
                    lastCloudSyncMessage = msg,
                    sameRoleWarning = outcome.sameRoleWarning || _lanSyncState.value.sameRoleWarning
                )
            }.onFailure { err ->
                val msg = err.message ?: "GitHub sync failed"
                cloudMsg = msg
                _lanSyncState.value = _lanSyncState.value.copy(
                    lastCloudSyncMessage = msg
                )
            }
        }

        var lanSucceeded = false
        var lanMsg: String? = null
        var sameRoleWarn = false
        if (lanTarget != null) {
            val lanResult = repo.syncWithLanPeer(lanTarget.first, lanTarget.second, localServerPort = lanSyncServer.port)
            lanResult.onSuccess { outcome ->
                lanSucceeded = true
                sameRoleWarn = outcome.sameRoleWarning
                rememberPartnerAddress(lanTarget.first, lanTarget.second)
                val msg = if (outcome.sameRoleWarning) {
                    "Synced, but both phones are set to the same partner! Pick your own name in Settings."
                } else {
                    "Synced with ${outcome.partnerName} over Home Wi-Fi"
                }
                lanMsg = msg
                _lanSyncState.value = _lanSyncState.value.copy(
                    connectedPartnerName = outcome.partnerName,
                    lastSyncedAtMillis = System.currentTimeMillis(),
                    lastSyncMessage = msg,
                    sameRoleWarning = outcome.sameRoleWarning
                )
            }.onFailure { err ->
                val msg = err.message ?: "Wi-Fi sync failed"
                lanMsg = msg
                _lanSyncState.value = _lanSyncState.value.copy(
                    connectedPartnerName = null,
                    sameRoleWarning = false,
                    lastSyncMessage = msg
                )
            }
        }

        if ((cloudSucceeded || lanSucceeded) && !pendingResync) {
            _lanSyncState.value = _lanSyncState.value.copy(hasPendingChanges = false)
        }

        if ((sameRoleWarn && lanMsg != null) || (cloudSameRoleWarn && cloudMsg != null)) {
            showStatus((if (cloudSameRoleWarn) cloudMsg else lanMsg)!!)
        } else if (!silent) {
            val banner = when {
                cloudSucceeded -> cloudMsg
                lanSucceeded -> lanMsg
                cloudMsg != null -> cloudMsg
                lanMsg != null -> lanMsg
                else -> null
            }
            if (banner != null) showStatus(banner)
        }
    }

    fun syncOverWifi(silent: Boolean = false) = syncAll(silent)

    fun saveGitHubSyncSettings(repoSlug: String, token: String) {
        repo.prefs.update {
            it.copy(
                githubSyncRepo = repoSlug,
                githubSyncToken = token
            )
        }
        CloverSyncWorker.schedulePeriodic(getApplication())
        if (settings.value.isGitHubSyncConfigured) {
            showStatus("Saved Anywhere Sync — syncing now...")
            syncAll(silent = false)
        } else {
            showStatus("Cleared Anywhere Sync settings")
        }
    }

    fun syncWithManualAddress(rawAddress: String) = viewModelScope.launch {
        val parsed = parseHostPort(rawAddress)
        if (parsed == null) {
            showStatus("Enter partner's address as IP:port (e.g. 192.168.1.42:47832)")
            return@launch
        }
        val (host, port) = parsed
        _isSyncing.value = true
        val result = repo.syncWithLanPeer(host, port, localServerPort = lanSyncServer.port)
        _isSyncing.value = false
        result.onSuccess { outcome ->
            val normalizedAddr = "$host:$port"
            repo.prefs.update { it.copy(lastPartnerAddress = normalizedAddr) }
            val msg = if (outcome.sameRoleWarning) {
                "Synced, but both phones are set to the same partner! Pick your own name in Settings."
            } else {
                "Synced with ${outcome.partnerName} ($normalizedAddr)"
            }
            _lanSyncState.value = _lanSyncState.value.copy(
                connectedPartnerName = outcome.partnerName,
                lastSyncedAtMillis = System.currentTimeMillis(),
                lastSyncMessage = msg,
                sameRoleWarning = outcome.sameRoleWarning
            )
            showStatus(msg)
        }.onFailure { err ->
            val msg = err.message ?: "Couldn't connect to $host:$port"
            _lanSyncState.value = _lanSyncState.value.copy(
                connectedPartnerName = null,
                sameRoleWarning = false,
                lastSyncMessage = msg
            )
            showStatus(msg)
        }
    }

    fun clearSavedPartnerAddress() {
        repo.prefs.update { it.copy(lastPartnerAddress = "") }
        showStatus("Cleared saved partner address")
    }

    fun switchLocalPerspective() {
        repo.prefs.update { it.copy(activeRole = it.activeRole.other()) }
        showStatus("Switched perspective to ${settings.value.activePartnerName}")
    }

    fun checkForUpdates(silent: Boolean = false) = viewModelScope.launch {
        lastUpdateCheckAtMillis = System.currentTimeMillis()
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
        googlePlacesApiKey: String,
        githubSyncRepo: String = settings.value.githubSyncRepo,
        githubSyncToken: String = settings.value.githubSyncToken
    ) {
        repo.prefs.update {
            it.copy(
                coupleCode = coupleCode,
                activeRole = activeRole,
                partnerAName = partnerAName,
                partnerBName = partnerBName,
                themeMode = themeMode,
                googlePlacesApiKey = googlePlacesApiKey,
                githubSyncRepo = githubSyncRepo,
                githubSyncToken = githubSyncToken
            )
        }
        _lanSyncState.value = _lanSyncState.value.copy(sameRoleWarning = false)
        val normalized = settings.value.coupleCode
        if (normalized != activeDiscoveryCode) {
            startLanSync(normalized)
        }
        CloverSyncWorker.schedulePeriodic(getApplication())
        showStatus("Settings saved")
        scheduleAutoSync(immediate = true)
    }

    companion object {
        private const val UPDATE_CHECK_INTERVAL_MS = 30 * 60 * 1000L
    }
}
