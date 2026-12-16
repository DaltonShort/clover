package com.clover.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.clover.app.CloverApplication
import com.clover.app.data.CloverRepository
import com.clover.app.data.local.CloverSettings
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

class CloverViewModel(application: Application) : AndroidViewModel(application) {
    val repo: CloverRepository = (application as CloverApplication).repository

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

    init {
        viewModelScope.launch {
            repo.ensureSeeded()
            repo.rescheduleAllReminders()
            if (settings.value.isSupabaseConfigured) {
                repo.syncNow()
            }
        }
        // Lightweight foreground polling every 30s when Supabase sync is configured
        viewModelScope.launch {
            while (true) {
                delay(30_000)
                if (settings.value.isSupabaseConfigured) {
                    repo.syncNow()
                }
            }
        }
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

    fun syncNow() = viewModelScope.launch {
        _isSyncing.value = true
        val result = repo.syncNow()
        _isSyncing.value = false
        showStatus(result.getOrElse { it.message ?: "Sync failed" })
    }

    fun switchLocalPerspective() {
        repo.prefs.update { it.copy(activeRole = it.activeRole.other()) }
        showStatus("Switched perspective to ${settings.value.activePartnerName}")
    }

    fun updateSettings(
        coupleCode: String,
        activeRole: PartnerRole,
        partnerAName: String,
        partnerBName: String,
        themeMode: ThemeMode,
        supabaseUrl: String,
        supabaseAnonKey: String,
        googlePlacesApiKey: String
    ) {
        repo.prefs.update {
            it.copy(
                coupleCode = coupleCode,
                activeRole = activeRole,
                partnerAName = partnerAName,
                partnerBName = partnerBName,
                themeMode = themeMode,
                supabaseUrl = supabaseUrl,
                supabaseAnonKey = supabaseAnonKey,
                googlePlacesApiKey = googlePlacesApiKey
            )
        }
        showStatus("Settings saved")
    }
}
