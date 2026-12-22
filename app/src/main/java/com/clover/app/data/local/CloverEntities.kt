package com.clover.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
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

@Entity(tableName = "milestones")
data class MilestoneEntity(
    @PrimaryKey val id: String,
    val coupleCode: String,
    val title: String,
    val targetDate: String,
    val iconName: String,
    val repeatYearly: Boolean,
    val updatedAt: Long,
    val deleted: Boolean
) {
    fun toDomain() = Milestone(id, coupleCode, title, targetDate, iconName, repeatYearly, updatedAt, deleted)
}

fun Milestone.toEntity() = MilestoneEntity(id, coupleCode, title, targetDate, iconName, repeatYearly, updatedAt, deleted)

@Entity(tableName = "calendar_events")
data class CalendarEventEntity(
    @PrimaryKey val id: String,
    val coupleCode: String,
    val title: String,
    val eventDate: String,
    val eventTime: String?,
    val notes: String,
    val ownerTag: String,
    val reminderMinutesBefore: Int?,
    val updatedAt: Long,
    val deleted: Boolean
) {
    fun toDomain() = CalendarEvent(
        id = id,
        coupleCode = coupleCode,
        title = title,
        eventDate = eventDate,
        eventTime = eventTime,
        notes = notes,
        ownerTag = runCatching { OwnerTag.valueOf(ownerTag) }.getOrDefault(OwnerTag.BOTH),
        reminderMinutesBefore = reminderMinutesBefore,
        updatedAt = updatedAt,
        deleted = deleted
    )
}

fun CalendarEvent.toEntity() = CalendarEventEntity(
    id, coupleCode, title, eventDate, eventTime, notes, ownerTag.name, reminderMinutesBefore, updatedAt, deleted
)

@Entity(tableName = "list_items")
data class ListItemEntity(
    @PrimaryKey val id: String,
    val coupleCode: String,
    val listName: String,
    val title: String,
    val checked: Boolean,
    val addedBy: String,
    val updatedAt: Long,
    val deleted: Boolean
) {
    fun toDomain() = ListItem(
        id = id,
        coupleCode = coupleCode,
        listName = listName,
        title = title,
        checked = checked,
        addedBy = runCatching { PartnerRole.valueOf(addedBy) }.getOrDefault(PartnerRole.PARTNER_A),
        updatedAt = updatedAt,
        deleted = deleted
    )
}

fun ListItem.toEntity() = ListItemEntity(id, coupleCode, listName, title, checked, addedBy.name, updatedAt, deleted)

@Entity(tableName = "date_ideas")
data class DateIdeaEntity(
    @PrimaryKey val id: String,
    val coupleCode: String,
    val title: String,
    val category: String,
    val address: String,
    val city: String,
    val rating: Double?,
    val reviewCount: Int?,
    val priceLevel: String,
    val mapsUrl: String,
    val imageUrl: String = "",
    val notes: String,
    val partnerAVote: String,
    val partnerBVote: String,
    val completed: Boolean,
    val updatedAt: Long,
    val deleted: Boolean
) {
    fun toDomain() = DateIdea(
        id = id,
        coupleCode = coupleCode,
        title = title,
        category = runCatching { DateCategory.valueOf(category) }.getOrDefault(DateCategory.DATE_NIGHT),
        address = address,
        city = city,
        rating = rating,
        reviewCount = reviewCount,
        priceLevel = priceLevel,
        mapsUrl = mapsUrl,
        imageUrl = imageUrl,
        notes = notes,
        partnerAVote = runCatching { SwipeVote.valueOf(partnerAVote) }.getOrDefault(SwipeVote.NONE),
        partnerBVote = runCatching { SwipeVote.valueOf(partnerBVote) }.getOrDefault(SwipeVote.NONE),
        completed = completed,
        updatedAt = updatedAt,
        deleted = deleted
    )
}

fun DateIdea.toEntity() = DateIdeaEntity(
    id, coupleCode, title, category.name, address, city, rating, reviewCount,
    priceLevel, mapsUrl, imageUrl, notes, partnerAVote.name, partnerBVote.name, completed, updatedAt, deleted
)

@Entity(tableName = "activity_notifications")
data class ActivityNotificationEntity(
    @PrimaryKey val id: String,
    val coupleCode: String,
    val title: String,
    val message: String,
    val kind: String,
    val senderRole: String,
    val createdAt: Long,
    val read: Boolean,
    val updatedAt: Long,
    val deleted: Boolean
) {
    fun toDomain() = ActivityNotification(
        id = id,
        coupleCode = coupleCode,
        title = title,
        message = message,
        kind = runCatching { NotificationKind.valueOf(kind) }.getOrDefault(NotificationKind.INFO),
        senderRole = runCatching { PartnerRole.valueOf(senderRole) }.getOrDefault(PartnerRole.PARTNER_A),
        createdAt = createdAt,
        read = read,
        updatedAt = updatedAt,
        deleted = deleted
    )
}

fun ActivityNotification.toEntity() = ActivityNotificationEntity(
    id, coupleCode, title, message, kind.name, senderRole.name, createdAt, read, updatedAt, deleted
)
