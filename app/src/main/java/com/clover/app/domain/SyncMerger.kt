package com.clover.app.domain

import kotlin.random.Random

object SyncMerger {

    private val codeAlphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    fun <T> mergeByUpdatedAt(
        local: List<T>,
        remote: List<T>,
        idOf: (T) -> String,
        updatedAtOf: (T) -> Long
    ): List<T> {
        val merged = LinkedHashMap<String, T>()
        for (item in local) {
            merged[idOf(item)] = item
        }
        for (item in remote) {
            val id = idOf(item)
            val existing = merged[id]
            if (existing == null || updatedAtOf(item) >= updatedAtOf(existing)) {
                merged[id] = item
            }
        }
        return merged.values.toList()
    }

    /**
     * Merges [DateIdea] records preserving each partner's non-NONE swipe vote so concurrent swipes
     * on two phones never erase each other.
     */
    fun mergeDateIdeas(local: List<DateIdea>, remote: List<DateIdea>): List<DateIdea> {
        val merged = LinkedHashMap<String, DateIdea>()
        for (item in local) merged[item.id] = item
        for (item in remote) {
            val existing = merged[item.id]
            if (existing == null) {
                merged[item.id] = item
            } else {
                val base = if (item.updatedAt >= existing.updatedAt) item else existing
                val other = if (item.updatedAt >= existing.updatedAt) existing else item
                val voteA = if (base.partnerAVote != SwipeVote.NONE) base.partnerAVote else other.partnerAVote
                val voteB = if (base.partnerBVote != SwipeVote.NONE) base.partnerBVote else other.partnerBVote
                merged[item.id] = base.copy(
                    imageUrl = base.imageUrl.ifBlank { other.imageUrl },
                    partnerAVote = voteA,
                    partnerBVote = voteB,
                    completed = base.completed,
                    updatedAt = maxOf(base.updatedAt, other.updatedAt)
                )
            }
        }
        return merged.values.toList()
    }

    /**
     * Merges activity notifications while keeping each phone's own local [read] and [deleted] flags
     * so one partner opening or clearing a nudge does not suppress it on the other partner's phone.
     */
    fun mergeNotificationsLocalState(
        local: List<ActivityNotification>,
        remote: List<ActivityNotification>
    ): List<ActivityNotification> {
        val merged = LinkedHashMap<String, ActivityNotification>()
        for (item in local) merged[item.id] = item
        for (item in remote) {
            val existing = merged[item.id]
            if (existing == null) {
                merged[item.id] = item
            } else {
                merged[item.id] = existing.copy(
                    title = item.title,
                    message = item.message,
                    kind = item.kind,
                    senderRole = item.senderRole
                )
            }
        }
        return merged.values.toList()
    }

    fun normalizeCoupleCode(raw: String): String {
        return raw.uppercase().filter { it.isLetterOrDigit() }.take(12)
    }

    fun generateCoupleCode(length: Int = 6, random: Random = Random.Default): String {
        return (1..length).map { codeAlphabet[random.nextInt(codeAlphabet.length)] }.joinToString("")
    }
}
