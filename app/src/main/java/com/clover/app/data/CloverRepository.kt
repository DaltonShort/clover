package com.clover.app.data

import android.content.Context
import com.clover.app.data.local.CloverDatabase
import com.clover.app.data.local.CloverSettings
import com.clover.app.data.local.PreferencesStore
import com.clover.app.data.local.toEntity
import com.clover.app.data.places.PlaceDiscoveryService
import com.clover.app.data.sync.SupabaseRestClient
import com.clover.app.domain.ActivityNotification
import com.clover.app.domain.CalendarEvent
import com.clover.app.domain.DateCategory
import com.clover.app.domain.DateIdea
import com.clover.app.domain.DateMatchEngine
import com.clover.app.domain.IcsParser
import com.clover.app.domain.ListItem
import com.clover.app.domain.Milestone
import com.clover.app.domain.NotificationKind
import com.clover.app.domain.OwnerTag
import com.clover.app.domain.PartnerRole
import com.clover.app.domain.SwipeVote
import com.clover.app.domain.SyncMerger
import com.clover.app.notifications.NotificationHelper
import com.clover.app.notifications.ReminderScheduler
import com.clover.app.widget.MilestoneWidgetProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.util.UUID

class CloverRepository(
    private val context: Context,
    private val db: CloverDatabase = CloverDatabase.getInstance(context),
    val prefs: PreferencesStore = PreferencesStore(context),
    private val places: PlaceDiscoveryService = PlaceDiscoveryService(),
    private val supabase: SupabaseRestClient = SupabaseRestClient()
) {
    private val syncMutex = Mutex()
    val settings: StateFlow<CloverSettings> = prefs.settings

    val milestones: Flow<List<Milestone>> = db.milestoneDao().observeActive().map { list -> list.map { it.toDomain() } }
    val calendarEvents: Flow<List<CalendarEvent>> = db.calendarEventDao().observeActive().map { list -> list.map { it.toDomain() } }
    val listItems: Flow<List<ListItem>> = db.listItemDao().observeActive().map { list -> list.map { it.toDomain() } }
    val dateIdeas: Flow<List<DateIdea>> = db.dateIdeaDao().observeActive().map { list -> list.map { it.toDomain() } }
    val notifications: Flow<List<ActivityNotification>> = db.activityNotificationDao().observeActive().map { list -> list.map { it.toDomain() } }

    suspend fun ensureSeeded() {
        val current = settings.value
        if (current.seeded) return
        val code = current.coupleCode
        val today = LocalDate.now()
        // Use epoch timestamp 1L for starter seed records so any real edit/delete on another phone always wins on sync.
        val seedTimestamp = 1L

        db.milestoneDao().upsertAll(
            listOf(
                Milestone("seed_m1", code, "Wedding Anniversary", today.plusDays(64).minusYears(1).toString(), "rings", true, seedTimestamp),
                Milestone("seed_m2", code, "Dating Anniversary", today.plusDays(140).minusYears(3).toString(), "heart", true, seedTimestamp)
            ).map { it.toEntity() }
        )

        db.calendarEventDao().upsertAll(
            listOf(
                CalendarEvent(
                    id = "seed_e1",
                    coupleCode = code,
                    title = "Friday Date Night",
                    eventDate = today.plusDays(2).toString(),
                    eventTime = "18:30",
                    notes = "Try somewhere cozy",
                    ownerTag = OwnerTag.BOTH,
                    reminderMinutesBefore = 60,
                    updatedAt = seedTimestamp
                ),
                CalendarEvent(
                    id = "seed_e2",
                    coupleCode = code,
                    title = "Sunday Farmer's Market",
                    eventDate = today.plusDays(4).toString(),
                    eventTime = "10:00",
                    notes = "Grab fresh flowers & sourdough",
                    ownerTag = OwnerTag.BOTH,
                    reminderMinutesBefore = 30,
                    updatedAt = seedTimestamp
                )
            ).map { it.toEntity() }
        )

        db.listItemDao().upsertAll(
            listOf(
                ListItem("seed_l1", code, "Groceries", "Fresh herbs & basil", false, PartnerRole.PARTNER_A, seedTimestamp),
                ListItem("seed_l2", code, "Groceries", "Sourdough bread", false, PartnerRole.PARTNER_B, seedTimestamp),
                ListItem("seed_l3", code, "Groceries", "Oat milk & coffee beans", false, PartnerRole.PARTNER_A, seedTimestamp),
                ListItem("seed_l4", code, "Home To-Do", "Plan weekend getaway", false, PartnerRole.PARTNER_B, seedTimestamp),
                ListItem("seed_l5", code, "Home To-Do", "Water the houseplants", false, PartnerRole.PARTNER_A, seedTimestamp)
            ).map { it.toEntity() }
        )

        db.dateIdeaDao().upsertAll(
            listOf(
                DateIdea(
                    id = "seed_d1",
                    coupleCode = code,
                    title = "Sunset Botanical Garden Stroll",
                    category = DateCategory.ACTIVITY,
                    notes = "Bring iced lattes and wander together",
                    rating = 4.8,
                    reviewCount = 310,
                    priceLevel = "$",
                    partnerBVote = SwipeVote.YES, // Ready to trigger an instant match on right-swipe!
                    updatedAt = seedTimestamp
                ),
                DateIdea(
                    id = "seed_d2",
                    coupleCode = code,
                    title = "Wood-Fired Pizza & Gelato Walk",
                    category = DateCategory.RESTAURANT,
                    notes = "Share two pies and walk for dessert",
                    rating = 4.7,
                    reviewCount = 520,
                    priceLevel = "$$",
                    updatedAt = seedTimestamp
                ),
                DateIdea(
                    id = "seed_d3",
                    coupleCode = code,
                    title = "Cozy Mountain Cabin Day Trip",
                    category = DateCategory.OUT_OF_TOWN,
                    notes = "Scenic drive, local coffee shop & overlook",
                    rating = 4.9,
                    reviewCount = 190,
                    priceLevel = "$$",
                    updatedAt = seedTimestamp
                ),
                DateIdea(
                    id = "seed_d4",
                    coupleCode = code,
                    title = "Homemade Pasta & Vinyl Night",
                    category = DateCategory.DATE_NIGHT,
                    notes = "Cook from scratch with candles & playlist",
                    rating = 5.0,
                    priceLevel = "$",
                    updatedAt = seedTimestamp
                )
            ).map { it.toEntity() }
        )

        db.activityNotificationDao().upsert(
            ActivityNotification(
                id = "seed_n1",
                coupleCode = code,
                title = "Welcome to Clover",
                message = "Try swiping on Date Match, sending a 'Thinking about you ❤️' nudge, or adding your real anniversaries!",
                kind = NotificationKind.INFO,
                createdAt = System.currentTimeMillis(),
                read = false,
                updatedAt = seedTimestamp
            ).toEntity()
        )

        prefs.update { it.copy(seeded = true) }
        MilestoneWidgetProvider.requestRefresh(context)
    }

    // --- Milestones ---
    suspend fun saveMilestone(milestone: Milestone) {
        val stamped = milestone.copy(coupleCode = settings.value.coupleCode, updatedAt = System.currentTimeMillis())
        db.milestoneDao().upsert(stamped.toEntity())
        MilestoneWidgetProvider.requestRefresh(context)
        pushIfConfigured { url, key -> supabase.upsertMilestones(url, key, listOf(stamped)) }
    }

    suspend fun deleteMilestone(milestone: Milestone) {
        saveMilestone(milestone.copy(deleted = true))
    }

    // --- Calendar ---
    suspend fun saveEvent(event: CalendarEvent) {
        val stamped = event.copy(coupleCode = settings.value.coupleCode, updatedAt = System.currentTimeMillis())
        db.calendarEventDao().upsert(stamped.toEntity())
        ReminderScheduler.schedule(context, stamped)
        pushIfConfigured { url, key -> supabase.upsertCalendarEvents(url, key, listOf(stamped)) }
    }

    suspend fun deleteEvent(event: CalendarEvent) {
        val deleted = event.copy(deleted = true, updatedAt = System.currentTimeMillis())
        db.calendarEventDao().upsert(deleted.toEntity())
        ReminderScheduler.cancel(context, deleted.id)
        pushIfConfigured { url, key -> supabase.upsertCalendarEvents(url, key, listOf(deleted)) }
    }

    suspend fun exportCalendarIcs(): String {
        val events = db.calendarEventDao().getAll().map { it.toDomain() }
        return IcsParser.exportEvents(events)
    }

    suspend fun importCalendarIcs(icsContent: String): Int {
        val imported = IcsParser.importEvents(icsContent, settings.value.coupleCode)
        if (imported.isEmpty()) return 0
        db.calendarEventDao().upsertAll(imported.map { it.toEntity() })
        pushIfConfigured { url, key -> supabase.upsertCalendarEvents(url, key, imported) }
        return imported.size
    }

    // --- Simple Lists ---
    suspend fun addListItem(listName: String, title: String) {
        val s = settings.value
        val item = ListItem(
            id = UUID.randomUUID().toString(),
            coupleCode = s.coupleCode,
            listName = listName.trim().ifBlank { "Groceries" },
            title = title.trim(),
            checked = false,
            addedBy = s.activeRole,
            updatedAt = System.currentTimeMillis()
        )
        db.listItemDao().upsert(item.toEntity())
        pushIfConfigured { url, key -> supabase.upsertListItems(url, key, listOf(item)) }
    }

    suspend fun toggleListItem(item: ListItem) {
        val updated = item.copy(checked = !item.checked, updatedAt = System.currentTimeMillis())
        db.listItemDao().upsert(updated.toEntity())
        pushIfConfigured { url, key -> supabase.upsertListItems(url, key, listOf(updated)) }
    }

    suspend fun clearCompletedListItems(listName: String) {
        val now = System.currentTimeMillis()
        val toDelete = db.listItemDao().getAll()
            .map { it.toDomain() }
            .filter { !it.deleted && it.listName == listName && it.checked }
            .map { it.copy(deleted = true, updatedAt = now) }
        if (toDelete.isEmpty()) return
        db.listItemDao().upsertAll(toDelete.map { it.toEntity() })
        pushIfConfigured { url, key -> supabase.upsertListItems(url, key, toDelete) }
    }

    // --- Date Match ---
    suspend fun swipeIdea(idea: DateIdea, liked: Boolean): Boolean {
        val s = settings.value
        val result = DateMatchEngine.applySwipe(idea, s.activeRole, liked)
        db.dateIdeaDao().upsert(result.updatedIdea.toEntity())
        val myVote = result.updatedIdea.voteFor(s.activeRole)
        pushIfConfigured { url, key ->
            // Patch only this partner's vote column so we never erase the other partner's concurrent swipe.
            runCatching {
                supabase.patchDateIdeaVote(url, key, result.updatedIdea.id, s.activeRole, myVote, result.updatedIdea.updatedAt)
            }.onFailure {
                supabase.upsertDateIdeas(url, key, listOf(result.updatedIdea))
            }
        }

        if (result.becameMatch) {
            val notif = ActivityNotification(
                id = UUID.randomUUID().toString(),
                coupleCode = s.coupleCode,
                title = "New Date Match!",
                message = "You both swiped yes on ${result.updatedIdea.title}",
                kind = NotificationKind.MATCH,
                senderRole = s.activeRole,
                createdAt = System.currentTimeMillis(),
                read = false
            )
            saveNotification(notif)
        }
        return result.becameMatch
    }

    suspend fun saveDateIdea(idea: DateIdea) {
        val stamped = idea.copy(coupleCode = settings.value.coupleCode, updatedAt = System.currentTimeMillis())
        db.dateIdeaDao().upsert(stamped.toEntity())
        pushIfConfigured { url, key -> supabase.upsertDateIdeas(url, key, listOf(stamped)) }
    }

    suspend fun toggleDateCompleted(idea: DateIdea) {
        saveDateIdea(idea.copy(completed = !idea.completed))
    }

    suspend fun discoverNearbyPlaces(
        cityQuery: String?,
        lat: Double?,
        lon: Double?,
        category: DateCategory
    ): Int {
        val s = settings.value
        val discovered = places.discoverPlaces(
            coupleCode = s.coupleCode,
            cityQuery = cityQuery,
            lat = lat,
            lon = lon,
            category = category,
            googleApiKey = s.googlePlacesApiKey
        )
        if (discovered.isEmpty()) return 0
        val existingIds = db.dateIdeaDao().getAll().map { it.id }.toSet()
        val fresh = discovered.filter { it.id !in existingIds }
        if (fresh.isEmpty()) return 0
        db.dateIdeaDao().upsertAll(fresh.map { it.toEntity() })
        pushIfConfigured { url, key -> supabase.upsertDateIdeas(url, key, fresh) }
        return fresh.size
    }

    // --- Thinking About You Nudge & Notifications ---
    suspend fun sendNudge(customMessage: String? = null) {
        val s = settings.value
        val body = customMessage?.trim().takeIf { !it.isNullOrBlank() } ?: "Thinking about you ❤️"
        val notif = ActivityNotification(
            id = UUID.randomUUID().toString(),
            coupleCode = s.coupleCode,
            title = "From ${s.activePartnerName}",
            message = body,
            kind = NotificationKind.NUDGE,
            senderRole = s.activeRole,
            createdAt = System.currentTimeMillis(),
            read = false
        )
        saveNotification(notif)
        // Also fire a local notification so single-phone testing shows how it looks!
        NotificationHelper.showNotification(
            context = context,
            channelId = NotificationHelper.CHANNEL_NUDGES,
            notificationId = notif.id.hashCode(),
            title = notif.title,
            message = notif.message
        )
    }

    suspend fun markNotificationRead(notif: ActivityNotification) {
        // Keep read status local to this phone so reading a nudge never suppresses it on the partner's phone.
        val updated = notif.copy(read = true, updatedAt = System.currentTimeMillis())
        db.activityNotificationDao().upsert(updated.toEntity())
    }

    suspend fun clearReadNotifications() {
        // Keep dismissal local to this phone so clearing the feed never erases the partner's notifications.
        val now = System.currentTimeMillis()
        val toClear = db.activityNotificationDao().getAll()
            .map { it.toDomain() }
            .filter { !it.deleted }
            .map { it.copy(deleted = true, updatedAt = now) }
        if (toClear.isEmpty()) return
        db.activityNotificationDao().upsertAll(toClear.map { it.toEntity() })
    }

    private suspend fun saveNotification(notif: ActivityNotification) {
        db.activityNotificationDao().upsert(notif.toEntity())
        pushIfConfigured { url, key -> supabase.upsertNotifications(url, key, listOf(notif)) }
    }

    suspend fun rescheduleAllReminders() {
        db.calendarEventDao().getAll()
            .map { it.toDomain() }
            .filter { !it.deleted && it.reminderMinutesBefore != null }
            .forEach { ReminderScheduler.schedule(context, it) }
    }

    // --- Two-Phone Supabase Sync ---
    suspend fun syncNow(): Result<String> = syncMutex.withLock {
        runCatching {
            val s = settings.value
            if (!s.isSupabaseConfigured) {
                return@withLock Result.failure(IllegalStateException("Add Supabase URL & Anon Key in Settings to enable two-phone sync."))
            }
            val url = s.supabaseUrl
            val key = s.supabaseAnonKey
            val code = s.coupleCode

            // Fetch remote snapshots first, then re-read fresh local Room state right before merging
            // so any local edit saved during network I/O is never reverted.
            val remoteM = supabase.fetchMilestones(url, key, code)
            val localM = db.milestoneDao().getAll().map { it.toDomain().copy(coupleCode = code) }
            val mergedM = SyncMerger.mergeByUpdatedAt(localM, remoteM, { it.id }, { it.updatedAt })
            db.milestoneDao().upsertAll(mergedM.map { it.toEntity() })
            supabase.upsertMilestones(url, key, mergedM.filter { it.updatedAt > 1L })

            val remoteE = supabase.fetchCalendarEvents(url, key, code)
            val localE = db.calendarEventDao().getAll().map { it.toDomain().copy(coupleCode = code) }
            val mergedE = SyncMerger.mergeByUpdatedAt(localE, remoteE, { it.id }, { it.updatedAt })
            db.calendarEventDao().upsertAll(mergedE.map { it.toEntity() })
            mergedE.forEach { ReminderScheduler.schedule(context, it) }
            supabase.upsertCalendarEvents(url, key, mergedE.filter { it.updatedAt > 1L })

            val remoteL = supabase.fetchListItems(url, key, code)
            val localL = db.listItemDao().getAll().map { it.toDomain().copy(coupleCode = code) }
            val mergedL = SyncMerger.mergeByUpdatedAt(localL, remoteL, { it.id }, { it.updatedAt })
            db.listItemDao().upsertAll(mergedL.map { it.toEntity() })
            supabase.upsertListItems(url, key, mergedL.filter { it.updatedAt > 1L })

            val remoteD = supabase.fetchDateIdeas(url, key, code)
            val localD = db.dateIdeaDao().getAll().map { it.toDomain().copy(coupleCode = code) }
            val previouslyMatchedIds = localD.filter { it.isMutualMatch() }.map { it.id }.toSet()
            val mergedD = SyncMerger.mergeDateIdeas(localD, remoteD)
            db.dateIdeaDao().upsertAll(mergedD.map { it.toEntity() })
            supabase.upsertDateIdeas(url, key, mergedD.filter { it.updatedAt > 1L })
            mergedD.filter { it.isMutualMatch() && !it.deleted && it.id !in previouslyMatchedIds }.forEach { newlyMatched ->
                val matchNotif = ActivityNotification(
                    id = "match-${newlyMatched.id}",
                    coupleCode = code,
                    kind = NotificationKind.DATE_MATCH,
                    title = "It's a Date Match!",
                    message = "You both swiped yes on ${newlyMatched.title}",
                    senderRole = s.activeRole.other()
                )
                db.activityNotificationDao().upsert(matchNotif.toEntity())
                NotificationHelper.showNotification(
                    context = context,
                    channelId = NotificationHelper.CHANNEL_NUDGES,
                    notificationId = matchNotif.id.hashCode(),
                    title = matchNotif.title,
                    message = matchNotif.message
                )
            }

            val remoteN = supabase.fetchNotifications(url, key, code)
            val localN = db.activityNotificationDao().getAll().map { it.toDomain().copy(coupleCode = code) }
            val localNIds = localN.map { it.id }.toSet()
            remoteN.filter { it.id !in localNIds && !it.deleted && it.senderRole != s.activeRole }.forEach { incoming ->
                NotificationHelper.showNotification(
                    context = context,
                    channelId = NotificationHelper.CHANNEL_NUDGES,
                    notificationId = incoming.id.hashCode(),
                    title = incoming.title,
                    message = incoming.message
                )
            }
            val mergedN = SyncMerger.mergeNotificationsLocalState(localN, remoteN)
            db.activityNotificationDao().upsertAll(mergedN.map { it.toEntity() })
            // Only push newly created non-seed notifications (never push local read/deleted flags).
            val remoteNIds = remoteN.map { it.id }.toSet()
            supabase.upsertNotifications(url, key, localN.filter { it.id !in remoteNIds && it.updatedAt > 1L && !it.deleted })

            MilestoneWidgetProvider.requestRefresh(context)
            "Synced with couple space $code"
        }
    }

    private suspend fun pushIfConfigured(block: suspend (String, String) -> Unit) {
        val s = settings.value
        if (!s.isSupabaseConfigured) return
        runCatching { block(s.supabaseUrl, s.supabaseAnonKey) }
    }
}
