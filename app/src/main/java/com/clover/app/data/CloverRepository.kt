package com.clover.app.data

import android.content.Context
import androidx.room.withTransaction
import com.clover.app.data.local.CloverDatabase
import com.clover.app.data.local.CloverSettings
import com.clover.app.data.local.PreferencesStore
import com.clover.app.data.local.toEntity
import com.clover.app.data.places.PlaceDiscoveryService
import com.clover.app.data.sync.GitHubRepoSyncClient
import com.clover.app.data.sync.GitHubSyncConflictException
import com.clover.app.data.sync.GitHubSyncSnapshot
import com.clover.app.data.sync.LanSyncClient
import com.clover.app.data.sync.LanSyncPayload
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
    private val supabase: SupabaseRestClient = SupabaseRestClient(),
    private val lanSyncClient: LanSyncClient = LanSyncClient(),
    private val githubSync: GitHubRepoSyncClient = GitHubRepoSyncClient()
) {
    private val syncMutex = Mutex()
    val settings: StateFlow<CloverSettings> = prefs.settings

    val milestones: Flow<List<Milestone>> = db.milestoneDao().observeActive().map { list -> list.map { it.toDomain() } }
    val calendarEvents: Flow<List<CalendarEvent>> = db.calendarEventDao().observeActive().map { list -> list.map { it.toDomain() } }
    val listItems: Flow<List<ListItem>> = db.listItemDao().observeActive().map { list -> list.map { it.toDomain() } }
    val dateIdeas: Flow<List<DateIdea>> = db.dateIdeaDao().observeActive().map { list -> list.map { it.toDomain() } }
    val notifications: Flow<List<ActivityNotification>> = db.activityNotificationDao().observeActive().map { list -> list.map { it.toDomain() } }

    /**
     * Removes any untouched legacy demo records (seed_* with updatedAt <= 1L) from earlier installs
     * without affecting real user-created or edited records.
     */
    suspend fun purgeLegacyMockData() {
        var changed = false

        val seedMilestones = db.milestoneDao().getAll().filter { it.id.startsWith("seed_") && it.updatedAt <= 1L && !it.deleted }
        if (seedMilestones.isNotEmpty()) {
            db.milestoneDao().upsertAll(seedMilestones.map { it.copy(deleted = true) })
            changed = true
        }

        val seedEvents = db.calendarEventDao().getAll().filter { it.id.startsWith("seed_") && it.updatedAt <= 1L && !it.deleted }
        if (seedEvents.isNotEmpty()) {
            seedEvents.forEach { ReminderScheduler.cancel(context, it.id) }
            db.calendarEventDao().upsertAll(seedEvents.map { it.copy(deleted = true) })
            changed = true
        }

        val seedLists = db.listItemDao().getAll().filter { it.id.startsWith("seed_") && it.updatedAt <= 1L && !it.deleted }
        if (seedLists.isNotEmpty()) {
            db.listItemDao().upsertAll(seedLists.map { it.copy(deleted = true) })
            changed = true
        }

        val seedDates = db.dateIdeaDao().getAll().filter { it.id.startsWith("seed_") && it.updatedAt <= 1L && !it.deleted }
        if (seedDates.isNotEmpty()) {
            db.dateIdeaDao().upsertAll(seedDates.map { it.copy(deleted = true) })
            changed = true
        }

        val seedNotifs = db.activityNotificationDao().getAll().filter { it.id.startsWith("seed_") && it.updatedAt <= 1L && !it.deleted }
        if (seedNotifs.isNotEmpty()) {
            db.activityNotificationDao().upsertAll(seedNotifs.map { it.copy(deleted = true) })
            changed = true
        }

        if (changed) {
            MilestoneWidgetProvider.requestRefresh(context)
        }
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
        return importCalendarEvents(imported)
    }

    suspend fun importCalendarEvents(events: List<CalendarEvent>): Int {
        if (events.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val code = settings.value.coupleCode
        val existingIds = db.calendarEventDao().getAll().map { it.id }.toSet()
        val fresh = events
            .filter { it.id !in existingIds }
            .map { it.copy(coupleCode = code, updatedAt = now, deleted = false) }
        if (fresh.isEmpty()) return 0
        db.calendarEventDao().upsertAll(fresh.map { it.toEntity() })
        fresh.forEach { ReminderScheduler.schedule(context, it) }
        pushIfConfigured { url, key -> supabase.upsertCalendarEvents(url, key, fresh) }
        return fresh.size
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

    suspend fun deleteListItem(item: ListItem) {
        val deleted = item.copy(deleted = true, updatedAt = System.currentTimeMillis())
        db.listItemDao().upsert(deleted.toEntity())
        pushIfConfigured { url, key -> supabase.upsertListItems(url, key, listOf(deleted)) }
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
        val existingById = db.dateIdeaDao().getAll().associateBy { it.id }
        val fresh = mutableListOf<DateIdea>()
        val refreshed = mutableListOf<DateIdea>()
        for (item in discovered) {
            val existing = existingById[item.id]?.toDomain()
            if (existing == null) {
                fresh += item
            } else if (item.imageUrl.isNotBlank() && item.imageUrl != existing.imageUrl && !existing.deleted) {
                refreshed += existing.copy(
                    imageUrl = item.imageUrl,
                    address = item.address.ifBlank { existing.address },
                    rating = item.rating ?: existing.rating,
                    reviewCount = item.reviewCount ?: existing.reviewCount,
                    priceLevel = item.priceLevel.ifBlank { existing.priceLevel },
                    notes = item.notes.ifBlank { existing.notes }
                )
            }
        }
        val toUpsert = fresh + refreshed
        if (toUpsert.isEmpty()) return 0
        db.dateIdeaDao().upsertAll(toUpsert.map { it.toEntity() })
        pushIfConfigured { url, key -> supabase.upsertDateIdeas(url, key, toUpsert) }
        return fresh.size
    }

    suspend fun enrichDateIdeaIfMissingImage(idea: DateIdea) {
        if (idea.imageUrl.isNotBlank() || idea.deleted) return
        if (!idea.id.startsWith("osm_") && !idea.id.startsWith("gp_")) return
        val s = settings.value
        val enriched = places.enrichVenueVisual(idea, s.googlePlacesApiKey) ?: return
        if (enriched.imageUrl.isBlank()) return
        db.withTransaction {
            val latest = db.dateIdeaDao().getAll().firstOrNull { it.id == idea.id }?.toDomain() ?: return@withTransaction
            if (latest.imageUrl.isNotBlank() || latest.deleted) return@withTransaction
            val updated = latest.copy(
                imageUrl = enriched.imageUrl,
                address = latest.address.ifBlank { enriched.address },
                rating = latest.rating ?: enriched.rating,
                reviewCount = latest.reviewCount ?: enriched.reviewCount,
                priceLevel = latest.priceLevel.ifBlank { enriched.priceLevel },
                mapsUrl = latest.mapsUrl.ifBlank { enriched.mapsUrl },
                notes = if (enriched.notes.length > latest.notes.length && enriched.notes.contains(latest.notes)) {
                    enriched.notes
                } else {
                    latest.notes.ifBlank { enriched.notes }
                }
            )
            db.dateIdeaDao().upsert(updated.toEntity())
        }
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

    // --- Direct Home Wi-Fi Peer-to-Peer Sync ---
    val localDeviceId: String = UUID.randomUUID().toString()

    suspend fun buildLocalSyncPayload(localServerPort: Int = 0): LanSyncPayload {
        val s = settings.value
        val code = SyncMerger.normalizeCoupleCode(s.coupleCode)
        return LanSyncPayload(
            coupleCode = code,
            senderRole = s.activeRole,
            senderName = s.activePartnerName,
            senderDeviceId = localDeviceId,
            senderPort = localServerPort,
            milestones = db.milestoneDao().getAll().map { it.toDomain().copy(coupleCode = code) }.filter { it.updatedAt > 1L },
            calendarEvents = db.calendarEventDao().getAll().map { it.toDomain().copy(coupleCode = code) }.filter { it.updatedAt > 1L },
            listItems = db.listItemDao().getAll().map { it.toDomain().copy(coupleCode = code) }.filter { it.updatedAt > 1L },
            dateIdeas = db.dateIdeaDao().getAll().map { it.toDomain().copy(coupleCode = code) }.filter { it.updatedAt > 1L },
            notifications = db.activityNotificationDao().getAll()
                .map { it.toDomain().copy(coupleCode = code, read = false, deleted = false) }
                .filter { it.updatedAt > 1L }
        )
    }

    suspend fun mergeIncomingSyncPayload(incoming: LanSyncPayload): Result<LanSyncPayload> = syncMutex.withLock {
        runCatching {
            val s = settings.value
            val localCode = SyncMerger.normalizeCoupleCode(s.coupleCode)
            val remoteCode = SyncMerger.normalizeCoupleCode(incoming.coupleCode)
            if (localCode != remoteCode) {
                throw SecurityException("Couple invite code mismatch")
            }
            if (incoming.senderDeviceId.isNotBlank() && incoming.senderDeviceId == localDeviceId) {
                throw IllegalStateException("Cannot sync with this same phone")
            }

            val newMatchNotifs = mutableListOf<ActivityNotification>()
            val newIncomingNotifs = mutableListOf<ActivityNotification>()
            val changedEvents = mutableListOf<CalendarEvent>()
            val (mergedM, mergedE, mergedL, mergedD, mergedN) = db.withTransaction {
                val localM = db.milestoneDao().getAll().map { it.toDomain().copy(coupleCode = localCode) }
                val m = SyncMerger.mergeByUpdatedAt(localM, incoming.milestones, { it.id }, { it.updatedAt })
                db.milestoneDao().upsertAll(m.map { it.toEntity() })

                val localE = db.calendarEventDao().getAll().map { it.toDomain().copy(coupleCode = localCode) }
                val localEById = localE.associateBy { it.id }
                val e = SyncMerger.mergeByUpdatedAt(localE, incoming.calendarEvents, { it.id }, { it.updatedAt })
                db.calendarEventDao().upsertAll(e.map { it.toEntity() })
                e.filterTo(changedEvents) { localEById[it.id] != it }

                val localL = db.listItemDao().getAll().map { it.toDomain().copy(coupleCode = localCode) }
                val l = SyncMerger.mergeByUpdatedAt(localL, incoming.listItems, { it.id }, { it.updatedAt })
                db.listItemDao().upsertAll(l.map { it.toEntity() })

                val localD = db.dateIdeaDao().getAll().map { it.toDomain().copy(coupleCode = localCode) }
                val previouslyMatchedIds = localD.filter { it.isMutualMatch() }.map { it.id }.toSet()
                val d = SyncMerger.mergeDateIdeas(localD, incoming.dateIdeas)
                db.dateIdeaDao().upsertAll(d.map { it.toEntity() })
                d.filter { it.isMutualMatch() && !it.deleted && it.id !in previouslyMatchedIds }.forEach { newlyMatched ->
                    val matchNotif = ActivityNotification(
                        id = "match-${newlyMatched.id}",
                        coupleCode = localCode,
                        kind = NotificationKind.MATCH,
                        title = "It's a Date Match!",
                        message = "You both swiped yes on ${newlyMatched.title}",
                        senderRole = s.activeRole.other()
                    )
                    db.activityNotificationDao().upsert(matchNotif.toEntity())
                    newMatchNotifs += matchNotif
                }

                val localN = db.activityNotificationDao().getAll().map { it.toDomain().copy(coupleCode = localCode) }
                val localNIds = localN.map { it.id }.toSet()
                incoming.notifications
                    .filter { it.id !in localNIds && !it.deleted && it.senderRole != s.activeRole }
                    .forEach { newIncomingNotifs += it }
                val n = SyncMerger.mergeNotificationsLocalState(localN, incoming.notifications)
                db.activityNotificationDao().upsertAll(n.map { it.toEntity() })

                MergedTables(m, e, l, d, n)
            }

            changedEvents.forEach { ReminderScheduler.schedule(context, it) }
            newMatchNotifs.forEach { matchNotif ->
                NotificationHelper.showNotification(
                    context = context,
                    channelId = NotificationHelper.CHANNEL_NUDGES,
                    notificationId = matchNotif.id.hashCode(),
                    title = matchNotif.title,
                    message = matchNotif.message
                )
            }
            newIncomingNotifs.forEach { notif ->
                NotificationHelper.showNotification(
                    context = context,
                    channelId = NotificationHelper.CHANNEL_NUDGES,
                    notificationId = notif.id.hashCode(),
                    title = notif.title,
                    message = notif.message
                )
            }

            MilestoneWidgetProvider.requestRefresh(context)

            LanSyncPayload(
                coupleCode = localCode,
                senderRole = s.activeRole,
                senderName = s.activePartnerName,
                senderDeviceId = localDeviceId,
                milestones = mergedM.filter { it.updatedAt > 1L },
                calendarEvents = mergedE.filter { it.updatedAt > 1L },
                listItems = mergedL.filter { it.updatedAt > 1L },
                dateIdeas = mergedD.filter { it.updatedAt > 1L },
                notifications = mergedN.filter { it.updatedAt > 1L }.map { it.copy(read = false, deleted = false) }
            )
        }
    }

    private data class MergedTables(
        val milestones: List<Milestone>,
        val events: List<CalendarEvent>,
        val listItems: List<ListItem>,
        val dateIdeas: List<DateIdea>,
        val notifications: List<ActivityNotification>
    )

    data class LanSyncOutcome(
        val partnerName: String,
        val sameRoleWarning: Boolean
    )

    suspend fun syncWithLanPeer(host: String, port: Int, localServerPort: Int = 0): Result<LanSyncOutcome> {
        val localPayload = buildLocalSyncPayload(localServerPort)
        val peerResult = lanSyncClient.syncWithPeer(host, port, localPayload)
        val mergedFromPeer = peerResult.getOrElse { return Result.failure(it) }
        val sameRole = mergedFromPeer.senderRole == settings.value.activeRole
        val localMerge = mergeIncomingSyncPayload(mergedFromPeer)
        return localMerge.map {
            val partnerLabel = mergedFromPeer.senderName.ifBlank { settings.value.otherPartnerName }
            LanSyncOutcome(partnerName = partnerLabel, sameRoleWarning = sameRole)
        }
    }

    // --- Anywhere Private GitHub Repo Sync ---
    data class GitHubSyncOutcome(
        val pushedChanges: Boolean,
        val pulledChanges: Boolean,
        val lastEditorName: String,
        val sameRoleWarning: Boolean = false
    )

    suspend fun syncWithGitHubRepo(): Result<GitHubSyncOutcome> = syncMutex.withLock {
        runCatching {
            val s = settings.value
            if (!s.isGitHubSyncConfigured) {
                throw IllegalStateException("Set your private GitHub repo and token in Settings to enable anywhere sync.")
            }
            val code = SyncMerger.normalizeCoupleCode(s.coupleCode)
            var attempt = 0
            while (true) {
                attempt++
                val remoteFile = githubSync.fetchSnapshot(s.githubSyncRepo, s.githubSyncToken, code)
                val remote = remoteFile.snapshot

                val newMatchNotifs = mutableListOf<ActivityNotification>()
                val newIncomingNotifs = mutableListOf<ActivityNotification>()
                val changedEvents = mutableListOf<CalendarEvent>()
                var pulledAny = false

                val merged = db.withTransaction {
                    val localM = db.milestoneDao().getAll().map { it.toDomain().copy(coupleCode = code) }
                    val m = SyncMerger.mergeByUpdatedAt(localM, remote?.milestones.orEmpty(), { it.id }, { it.updatedAt })
                    if (m.sortedBy { it.id } != localM.sortedBy { it.id }) pulledAny = true
                    db.milestoneDao().upsertAll(m.map { it.toEntity() })

                    val localE = db.calendarEventDao().getAll().map { it.toDomain().copy(coupleCode = code) }
                    val localEById = localE.associateBy { it.id }
                    val e = SyncMerger.mergeByUpdatedAt(localE, remote?.calendarEvents.orEmpty(), { it.id }, { it.updatedAt })
                    if (e.sortedBy { it.id } != localE.sortedBy { it.id }) pulledAny = true
                    db.calendarEventDao().upsertAll(e.map { it.toEntity() })
                    e.filterTo(changedEvents) { localEById[it.id] != it }

                    val localL = db.listItemDao().getAll().map { it.toDomain().copy(coupleCode = code) }
                    val l = SyncMerger.mergeByUpdatedAt(localL, remote?.listItems.orEmpty(), { it.id }, { it.updatedAt })
                    if (l.sortedBy { it.id } != localL.sortedBy { it.id }) pulledAny = true
                    db.listItemDao().upsertAll(l.map { it.toEntity() })

                    val localD = db.dateIdeaDao().getAll().map { it.toDomain().copy(coupleCode = code) }
                    val previouslyMatchedIds = localD.filter { it.isMutualMatch() }.map { it.id }.toSet()
                    val d = SyncMerger.mergeDateIdeas(localD, remote?.dateIdeas.orEmpty())
                    if (d.sortedBy { it.id } != localD.sortedBy { it.id }) pulledAny = true
                    db.dateIdeaDao().upsertAll(d.map { it.toEntity() })
                    d.filter { it.isMutualMatch() && !it.deleted && it.id !in previouslyMatchedIds }.forEach { newlyMatched ->
                        val matchNotif = ActivityNotification(
                            id = "match-${newlyMatched.id}",
                            coupleCode = code,
                            kind = NotificationKind.MATCH,
                            title = "It's a Date Match!",
                            message = "You both swiped yes on ${newlyMatched.title}",
                            senderRole = s.activeRole.other()
                        )
                        db.activityNotificationDao().upsert(matchNotif.toEntity())
                        newMatchNotifs += matchNotif
                    }

                    val localN = db.activityNotificationDao().getAll().map { it.toDomain().copy(coupleCode = code) }
                    val localNIds = localN.map { it.id }.toSet()
                    remote?.notifications.orEmpty()
                        .filter { it.id !in localNIds && !it.deleted && it.senderRole != s.activeRole }
                        .forEach { newIncomingNotifs += it }
                    val n = SyncMerger.mergeNotificationsLocalState(localN, remote?.notifications.orEmpty())
                    if (n.size != localN.size) pulledAny = true
                    db.activityNotificationDao().upsertAll(n.map { it.toEntity() })

                    MergedTables(m, e, l, d, n)
                }

                changedEvents.forEach { evt ->
                    if (evt.deleted) ReminderScheduler.cancel(context, evt.id)
                    else ReminderScheduler.schedule(context, evt)
                }
                newMatchNotifs.forEach { matchNotif ->
                    NotificationHelper.showNotification(
                        context = context,
                        channelId = NotificationHelper.CHANNEL_NUDGES,
                        notificationId = matchNotif.id.hashCode(),
                        title = matchNotif.title,
                        message = matchNotif.message
                    )
                }
                newIncomingNotifs.forEach { notif ->
                    NotificationHelper.showNotification(
                        context = context,
                        channelId = NotificationHelper.CHANNEL_NUDGES,
                        notificationId = notif.id.hashCode(),
                        title = notif.title,
                        message = notif.message
                    )
                }
                if (pulledAny) {
                    MilestoneWidgetProvider.requestRefresh(context)
                }

                val mergedSnapshot = GitHubSyncSnapshot(
                    coupleCode = code,
                    updatedAt = System.currentTimeMillis(),
                    lastEditorRole = s.activeRole,
                    lastEditorName = s.activePartnerName,
                    lastEditorDeviceId = localDeviceId,
                    milestones = merged.milestones.filter { it.updatedAt > 1L },
                    calendarEvents = merged.events.filter { it.updatedAt > 1L },
                    listItems = merged.listItems.filter { it.updatedAt > 1L },
                    dateIdeas = merged.dateIdeas.filter { it.updatedAt > 1L },
                    notifications = merged.notifications.filter { it.updatedAt > 1L }
                        .map { it.copy(read = false, deleted = false) }
                )

                val needsPush = remote == null || !mergedSnapshot.hasSameContentAs(remote)
                if (needsPush) {
                    try {
                        githubSync.pushSnapshot(s.githubSyncRepo, s.githubSyncToken, code, mergedSnapshot, remoteFile.sha)
                    } catch (conflict: GitHubSyncConflictException) {
                        if (attempt < 2) continue else throw conflict
                    }
                }

                val sameRoleWarning = remote != null &&
                    remote.lastEditorDeviceId.isNotBlank() &&
                    remote.lastEditorDeviceId != localDeviceId &&
                    remote.lastEditorRole == s.activeRole

                return@runCatching GitHubSyncOutcome(
                    pushedChanges = needsPush,
                    pulledChanges = pulledAny,
                    lastEditorName = remote?.lastEditorName.orEmpty(),
                    sameRoleWarning = sameRoleWarning
                )
            }
            @Suppress("UNREACHABLE_CODE")
            error("Unreachable")
        }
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
                    kind = NotificationKind.MATCH,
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
