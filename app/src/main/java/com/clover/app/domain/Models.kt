package com.clover.app.domain

import kotlinx.serialization.Serializable

enum class PartnerRole {
    PARTNER_A,
    PARTNER_B;

    fun other(): PartnerRole = if (this == PARTNER_A) PARTNER_B else PARTNER_A
}

enum class OwnerTag {
    PARTNER_A,
    PARTNER_B,
    BOTH
}

enum class SwipeVote {
    NONE,
    YES,
    NO
}

enum class DateCategory(val label: String) {
    RESTAURANT("Restaurants"),
    ACTIVITY("Activities"),
    OUT_OF_TOWN("Out of Town"),
    DATE_NIGHT("Date Night")
}

enum class NotificationKind {
    NUDGE,
    MATCH,
    CALENDAR,
    MILESTONE,
    INFO
}

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

@Serializable
data class Milestone(
    val id: String,
    val coupleCode: String,
    val title: String,
    val targetDate: String, // ISO yyyy-MM-dd
    val iconName: String = "heart",
    val repeatYearly: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false
)

@Serializable
data class CalendarEvent(
    val id: String,
    val coupleCode: String,
    val title: String,
    val eventDate: String, // ISO yyyy-MM-dd
    val eventTime: String? = null, // HH:mm
    val notes: String = "",
    val ownerTag: OwnerTag = OwnerTag.BOTH,
    val reminderMinutesBefore: Int? = null,
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false
)

@Serializable
data class ListItem(
    val id: String,
    val coupleCode: String,
    val listName: String,
    val title: String,
    val checked: Boolean = false,
    val addedBy: PartnerRole = PartnerRole.PARTNER_A,
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false
)

@Serializable
data class DateIdea(
    val id: String,
    val coupleCode: String,
    val title: String,
    val category: DateCategory = DateCategory.DATE_NIGHT,
    val address: String = "",
    val city: String = "",
    val rating: Double? = null,
    val reviewCount: Int? = null,
    val priceLevel: String = "",
    val mapsUrl: String = "",
    val imageUrl: String = "",
    val notes: String = "",
    val partnerAVote: SwipeVote = SwipeVote.NONE,
    val partnerBVote: SwipeVote = SwipeVote.NONE,
    val completed: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false
) {
    fun voteFor(role: PartnerRole): SwipeVote =
        if (role == PartnerRole.PARTNER_A) partnerAVote else partnerBVote

    fun isMutualMatch(): Boolean =
        partnerAVote == SwipeVote.YES && partnerBVote == SwipeVote.YES
}

@Serializable
data class ActivityNotification(
    val id: String,
    val coupleCode: String,
    val title: String,
    val message: String,
    val kind: NotificationKind = NotificationKind.INFO,
    val senderRole: PartnerRole = PartnerRole.PARTNER_A,
    val createdAt: Long = System.currentTimeMillis(),
    val read: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false
)
