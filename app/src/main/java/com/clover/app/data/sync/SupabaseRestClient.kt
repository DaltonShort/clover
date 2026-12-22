package com.clover.app.data.sync

import com.clover.app.domain.ActivityNotification
import com.clover.app.domain.CalendarEvent
import com.clover.app.domain.DateCategory
import com.clover.app.domain.DateIdea
import com.clover.app.domain.ListItem
import com.clover.app.domain.Milestone
import com.clover.app.domain.NotificationKind
import com.clover.app.domain.OwnerTag
import com.clover.app.domain.PartnerRole
import com.clover.app.domain.SwipeVote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

@Serializable
private data class MilestoneDto(
    val id: String,
    @SerialName("couple_code") val coupleCode: String,
    val title: String,
    @SerialName("target_date") val targetDate: String,
    @SerialName("icon_name") val iconName: String = "heart",
    @SerialName("repeat_yearly") val repeatYearly: Boolean = true,
    @SerialName("updated_at") val updatedAt: Long,
    val deleted: Boolean = false
)

@Serializable
private data class CalendarEventDto(
    val id: String,
    @SerialName("couple_code") val coupleCode: String,
    val title: String,
    @SerialName("event_date") val eventDate: String,
    @SerialName("event_time") val eventTime: String? = null,
    val notes: String = "",
    @SerialName("owner_tag") val ownerTag: String = "BOTH",
    @SerialName("reminder_minutes_before") val reminderMinutesBefore: Int? = null,
    @SerialName("updated_at") val updatedAt: Long,
    val deleted: Boolean = false
)

@Serializable
private data class ListItemDto(
    val id: String,
    @SerialName("couple_code") val coupleCode: String,
    @SerialName("list_name") val listName: String,
    val title: String,
    val checked: Boolean = false,
    @SerialName("added_by") val addedBy: String = "PARTNER_A",
    @SerialName("updated_at") val updatedAt: Long,
    val deleted: Boolean = false
)

@Serializable
private data class DateIdeaDto(
    val id: String,
    @SerialName("couple_code") val coupleCode: String,
    val title: String,
    val category: String = "DATE_NIGHT",
    val address: String = "",
    val city: String = "",
    val rating: Double? = null,
    @SerialName("review_count") val reviewCount: Int? = null,
    @SerialName("price_level") val priceLevel: String = "",
    @SerialName("maps_url") val mapsUrl: String = "",
    val notes: String = "",
    @SerialName("partner_a_vote") val partnerAVote: String = "NONE",
    @SerialName("partner_b_vote") val partnerBVote: String = "NONE",
    val completed: Boolean = false,
    @SerialName("updated_at") val updatedAt: Long,
    val deleted: Boolean = false
)

@Serializable
private data class ActivityNotificationDto(
    val id: String,
    @SerialName("couple_code") val coupleCode: String,
    val title: String,
    val message: String,
    val kind: String = "INFO",
    @SerialName("sender_role") val senderRole: String = "PARTNER_A",
    @SerialName("created_at") val createdAt: Long,
    val read: Boolean = false,
    @SerialName("updated_at") val updatedAt: Long,
    val deleted: Boolean = false
)

class SupabaseRestClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun fetchMilestones(url: String, key: String, coupleCode: String): List<Milestone> =
        getRows<MilestoneDto>(url, key, "milestones", coupleCode).map {
            Milestone(it.id, it.coupleCode, it.title, it.targetDate, it.iconName, it.repeatYearly, it.updatedAt, it.deleted)
        }

    suspend fun upsertMilestones(url: String, key: String, items: List<Milestone>) {
        if (items.isEmpty()) return
        val dtos = items.map {
            MilestoneDto(it.id, it.coupleCode, it.title, it.targetDate, it.iconName, it.repeatYearly, it.updatedAt, it.deleted)
        }
        upsertRows(url, key, "milestones", json.encodeToString(dtos))
    }

    suspend fun fetchCalendarEvents(url: String, key: String, coupleCode: String): List<CalendarEvent> =
        getRows<CalendarEventDto>(url, key, "calendar_events", coupleCode).map {
            CalendarEvent(
                it.id, it.coupleCode, it.title, it.eventDate, it.eventTime, it.notes,
                runCatching { OwnerTag.valueOf(it.ownerTag) }.getOrDefault(OwnerTag.BOTH),
                it.reminderMinutesBefore, it.updatedAt, it.deleted
            )
        }

    suspend fun upsertCalendarEvents(url: String, key: String, items: List<CalendarEvent>) {
        if (items.isEmpty()) return
        val dtos = items.map {
            CalendarEventDto(
                it.id, it.coupleCode, it.title, it.eventDate, it.eventTime, it.notes,
                it.ownerTag.name, it.reminderMinutesBefore, it.updatedAt, it.deleted
            )
        }
        upsertRows(url, key, "calendar_events", json.encodeToString(dtos))
    }

    suspend fun fetchListItems(url: String, key: String, coupleCode: String): List<ListItem> =
        getRows<ListItemDto>(url, key, "list_items", coupleCode).map {
            ListItem(
                it.id, it.coupleCode, it.listName, it.title, it.checked,
                runCatching { PartnerRole.valueOf(it.addedBy) }.getOrDefault(PartnerRole.PARTNER_A),
                it.updatedAt, it.deleted
            )
        }

    suspend fun upsertListItems(url: String, key: String, items: List<ListItem>) {
        if (items.isEmpty()) return
        val dtos = items.map {
            ListItemDto(it.id, it.coupleCode, it.listName, it.title, it.checked, it.addedBy.name, it.updatedAt, it.deleted)
        }
        upsertRows(url, key, "list_items", json.encodeToString(dtos))
    }

    suspend fun fetchDateIdeas(url: String, key: String, coupleCode: String): List<DateIdea> =
        getRows<DateIdeaDto>(url, key, "date_ideas", coupleCode).map {
            DateIdea(
                id = it.id,
                coupleCode = it.coupleCode,
                title = it.title,
                category = runCatching { DateCategory.valueOf(it.category) }.getOrDefault(DateCategory.DATE_NIGHT),
                address = it.address,
                city = it.city,
                rating = it.rating,
                reviewCount = it.reviewCount,
                priceLevel = it.priceLevel,
                mapsUrl = it.mapsUrl,
                notes = it.notes,
                partnerAVote = runCatching { SwipeVote.valueOf(it.partnerAVote) }.getOrDefault(SwipeVote.NONE),
                partnerBVote = runCatching { SwipeVote.valueOf(it.partnerBVote) }.getOrDefault(SwipeVote.NONE),
                completed = it.completed,
                updatedAt = it.updatedAt,
                deleted = it.deleted
            )
        }

    suspend fun upsertDateIdeas(url: String, key: String, items: List<DateIdea>) {
        if (items.isEmpty()) return
        val dtos = items.map {
            DateIdeaDto(
                it.id, it.coupleCode, it.title, it.category.name, it.address, it.city,
                it.rating, it.reviewCount, it.priceLevel, it.mapsUrl, it.notes,
                it.partnerAVote.name, it.partnerBVote.name, it.completed, it.updatedAt, it.deleted
            )
        }
        upsertRows(url, key, "date_ideas", json.encodeToString(dtos))
    }

    suspend fun patchDateIdeaVote(
        url: String,
        key: String,
        ideaId: String,
        role: PartnerRole,
        vote: SwipeVote,
        updatedAt: Long
    ) = withContext(Dispatchers.IO) {
        val column = if (role == PartnerRole.PARTNER_A) "partner_a_vote" else "partner_b_vote"
        val bodyJson = """{"$column":"${vote.name}","updated_at":$updatedAt}"""
        val encodedId = URLEncoder.encode(ideaId, "UTF-8")
        val req = Request.Builder()
            .url("${url.trimEnd('/')}/rest/v1/date_ideas?id=eq.$encodedId")
            .header("apikey", key)
            .header("Authorization", "Bearer $key")
            .patch(bodyJson.toRequestBody(jsonMedia))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Supabase PATCH date_ideas failed (${resp.code})")
        }
    }

    suspend fun fetchNotifications(url: String, key: String, coupleCode: String): List<ActivityNotification> =
        getRows<ActivityNotificationDto>(url, key, "activity_notifications", coupleCode).map {
            ActivityNotification(
                id = it.id,
                coupleCode = it.coupleCode,
                title = it.title,
                message = it.message,
                kind = runCatching { NotificationKind.valueOf(it.kind) }.getOrDefault(NotificationKind.INFO),
                senderRole = runCatching { PartnerRole.valueOf(it.senderRole) }.getOrDefault(PartnerRole.PARTNER_A),
                createdAt = it.createdAt,
                read = it.read,
                updatedAt = it.updatedAt,
                deleted = it.deleted
            )
        }

    suspend fun upsertNotifications(url: String, key: String, items: List<ActivityNotification>) {
        if (items.isEmpty()) return
        val dtos = items.map {
            ActivityNotificationDto(
                it.id, it.coupleCode, it.title, it.message, it.kind.name,
                it.senderRole.name, it.createdAt, false, it.updatedAt, false
            )
        }
        upsertRows(url, key, "activity_notifications", json.encodeToString(dtos))
    }

    private suspend inline fun <reified T> getRows(
        baseUrl: String,
        apiKey: String,
        table: String,
        coupleCode: String
    ): List<T> = withContext(Dispatchers.IO) {
        val code = URLEncoder.encode(coupleCode, "UTF-8")
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/rest/v1/$table?couple_code=eq.$code&select=*")
            .header("apikey", apiKey)
            .header("Authorization", "Bearer $apiKey")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Supabase GET $table failed (${resp.code})")
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) emptyList() else json.decodeFromString(body)
        }
    }

    private suspend fun upsertRows(
        baseUrl: String,
        apiKey: String,
        table: String,
        bodyJson: String
    ) = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/rest/v1/$table")
            .header("apikey", apiKey)
            .header("Authorization", "Bearer $apiKey")
            .header("Prefer", "resolution=merge-duplicates")
            .post(bodyJson.toRequestBody(jsonMedia))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Supabase POST $table failed (${resp.code})")
        }
    }
}
