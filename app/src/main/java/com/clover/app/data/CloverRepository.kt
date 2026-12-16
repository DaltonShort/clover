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
import java.time.LocalDate
import java.util.UUID

class CloverRepository(
    private val context: Context,
    private val db: CloverDatabase = CloverDatabase.getInstance(context),
    val prefs: PreferencesStore = PreferencesStore(context),
    private val places: PlaceDiscoveryService = PlaceDiscoveryService(),
    private val supabase: SupabaseRestClient = SupabaseRestClient()
) {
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
        val now = System.currentTimeMillis()

        db.milestoneDao().upsertAll(
            listOf(
                Milestone("seed_m1", code, "Wedding Anniversary", today.plusDays(64).minusYears(1).toString(), "rings", true, now),
                Milestone("seed_m2", code, "Dating Anniversary", today.plusDays(140).minusYears(3).toString(), "heart", true, now)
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
                    updatedAt = now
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
                    updatedAt = now
                )
            ).map { it.toEntity() }
        )

        db.listItemDao().upsertAll(
            listOf(
                ListItem("seed_l1", code, "Groceries", "Fresh herbs & basil", false, PartnerRole.PARTNER_A, now),
                ListItem("seed_l2", code, "Groceries", "Sourdough bread", false, PartnerRole.PARTNER_B, now - 1),
                ListItem("seed_l3", code, "Groceries", "Oat milk & coffee beans", false, PartnerRole.PARTNER_A, now - 2),
                ListItem("seed_l4", code, "Home To-Do", "Plan weekend getaway", false, PartnerRole.PARTNER_B, now - 3),
                ListItem("seed_l5", code, "Home To-Do", "Water the houseplants", false, PartnerRole.PARTNER_A, now - 4)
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
                    updatedAt = now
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
                    updatedAt = now - 1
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
                    updatedAt = now - 2
                ),
                DateIdea(
                    id = "seed_d4",
                    coupleCode = code,
                    title = "Homemade Pasta & Vinyl Night",
                    category = DateCategory.DATE_NIGHT,
                    notes = "Cook from scratch with candles & playlist",
                    rating = 5.0,
                    priceLevel = "$",
                    updatedAt = now - 3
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
                createdAt = now,
                read = false,
                updatedAt = now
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
        pushIfConfigured { url, key -> supabase.upsertDateIdeas(url, key, listOf(result.updatedIdea)) }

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
        val updated = notif.copy(read = true, updatedAt = System.currentTimeMillis())
        db.activityNotificationDao().upsert(updated.toEntity())
        pushIfConfigured { url, key -> supabase.upsertNotifications(url, key, listOf(updated)) }
    }

    suspend fun clearReadNotifications() {
        val now = System.currentTimeMillis()
        val toClear = db.activityNotificationDao().getAll()
            .map { it.toDomain() }
            .filter { !it.deleted }
            .map { it.copy(deleted = true, updatedAt = now) }
        if (toClear.isEmpty()) return
        db.activityNotificationDao().upsertAll(toClear.map { it.toEntity() })
        pushIfConfigured { url, key -> supabase.upsertNotifications(url, key, toClear) }
    }

    private suspend fun saveNotification(notif: ActivityNotification) {
        db.activityNotificationDao().upsert(notif.toEntity())
        pushIfConfigured { url, key -> supabase.upsertNotifications(url, key, listOf(notif)) }
    }

    // --- Two-Phone Supabase Sync ---
    suspend fun syncNow(): Result<String> = runCatching {
        val s = settings.value
        if (!s.isSupabaseConfigured) {
            return Result.failure(IllegalStateException("Add Supabase URL & Anon Key in Settings to enable two-phone sync."))
        }
        val url = s.supabaseUrl
        val key = s.supabaseAnonKey
        val code = s.coupleCode

        // 1. Milestones
        val localM = db.milestoneDao().getAll().map { it.toDomain().copy(coupleCode = code) }
        val remoteM = supabase.fetchMilestones(url, key, code)
        val mergedM = SyncMerger.mergeByUpdatedAt(localM, remoteM, { it.id }, { it.updatedAt })
        db.milestoneDao().upsertAll(mergedM.map { it.toEntity() })
        supabase.upsertMilestones(url, key, mergedM)

        // 2. Calendar Events
        val localE = db.calendarEventDao().getAll().map { it.toDomain().copy(coupleCode = code) }
        val remoteE = supabase.fetchCalendarEvents(url, key, code)
        val mergedE = SyncMerger.mergeByUpdatedAt(localE, remoteE, { it.id }, { it.updatedAt })
        db.calendarEventDao().upsertAll(mergedE.map { it.toEntity() })
        mergedE.forEach { ReminderScheduler.schedule(context, it) }
        supabase.upsertCalendarEvents(url, key, mergedE)

        // 3. List Items
        val localL = db.listItemDao().getAll().map { it.toDomain().copy(coupleCode = code) }
        val remoteL = supabase.fetchListItems(url, key, code)
        val mergedL = SyncMerger.mergeByUpdatedAt(localL, remoteL, { it.id }, { it.updatedAt })
        db.listItemDao().upsertAll(mergedL.map { it.toEntity() })
        supabase.upsertListItems(url, key, mergedL)

        // 4. Date Ideas
        val localD = db.dateIdeaDao().getAll().map { it.toDomain().copy(coupleCode = code) }
        val remoteD = supabase.fetchDateIdeas(url, key, code)
        val mergedD = SyncMerger.mergeByUpdatedAt(localD, remoteD, { it.id }, { it.updatedAt })
        db.dateIdeaDao().upsertAll(mergedD.map { it.toEntity() })
        supabase.upsertDateIdeas(url, key, mergedD)

        // 5. Activity Notifications (alert phone on newly arrived partner nudges/matches)
        val localN = db.activityNotificationDao().getAll().map { it.toDomain().copy(coupleCode = code) }
        val localNIds = localN.map { it.id }.toSet()
        val remoteN = supabase.fetchNotifications(url, key, code)
        remoteN.filter { it.id !in localNIds && !it.deleted && !it.read }.forEach { incoming ->
            NotificationHelper.showNotification(
                context = context,
                channelId = NotificationHelper.CHANNEL_NUDGES,
                notificationId = incoming.id.hashCode(),
                title = incoming.title,
                message = incoming.message
            )
        }
        val mergedN = SyncMerger.mergeByUpdatedAt(localN, remoteN, { it.id }, { it.updatedAt })
        db.activityNotificationDao().upsertAll(mergedN.map { it.toEntity() })
        supabase.upsertNotifications(url, key, mergedN)

        MilestoneWidgetProvider.requestRefresh(context)
        "Synced with couple space $code"
    }

    private suspend fun pushIfConfigured(block: suspend (String, String) -> Unit) {
        val s = settings.value
        if (!s.isSupabaseConfigured) return
        runCatching { block(s.supabaseUrl, s.supabaseAnonKey) }
    }
}
