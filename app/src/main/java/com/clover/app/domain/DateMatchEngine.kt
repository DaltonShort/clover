package com.clover.app.domain

import kotlin.random.Random

data class SwipeResult(
    val updatedIdea: DateIdea,
    val becameMatch: Boolean
)

object DateMatchEngine {

    fun applySwipe(
        idea: DateIdea,
        role: PartnerRole,
        liked: Boolean,
        now: Long = System.currentTimeMillis()
    ): SwipeResult {
        val vote = if (liked) SwipeVote.YES else SwipeVote.NO
        val wasMatched = idea.isMutualMatch()
        val updated = when (role) {
            PartnerRole.PARTNER_A -> idea.copy(partnerAVote = vote, updatedAt = now)
            PartnerRole.PARTNER_B -> idea.copy(partnerBVote = vote, updatedAt = now)
        }
        return SwipeResult(
            updatedIdea = updated,
            becameMatch = !wasMatched && updated.isMutualMatch()
        )
    }

    /**
     * Returns cards not yet swiped by [role].
     * Cards the other partner already liked appear first so mutual matches happen faster!
     */
    fun swipeDeckFor(
        ideas: List<DateIdea>,
        role: PartnerRole,
        categoryFilter: DateCategory? = null
    ): List<DateIdea> {
        val other = role.other()
        return ideas
            .filter { !it.deleted && it.voteFor(role) == SwipeVote.NONE }
            .filter { categoryFilter == null || it.category == categoryFilter }
            .sortedWith(
                compareByDescending<DateIdea> { it.voteFor(other) == SwipeVote.YES }
                    .thenByDescending { it.rating ?: 0.0 }
                    .thenByDescending { it.updatedAt }
            )
    }

    fun matchedCollection(
        ideas: List<DateIdea>,
        categoryFilter: DateCategory? = null,
        includeCompleted: Boolean = true
    ): List<DateIdea> {
        return ideas
            .filter { !it.deleted && it.isMutualMatch() }
            .filter { categoryFilter == null || it.category == categoryFilter }
            .filter { includeCompleted || !it.completed }
            .sortedWith(compareBy<DateIdea>({ it.completed }, { -(it.rating ?: 0.0) }, { it.title }))
    }

    fun pickRandomMatch(
        ideas: List<DateIdea>,
        categoryFilter: DateCategory? = null,
        random: Random = Random.Default
    ): DateIdea? {
        val candidates = matchedCollection(ideas, categoryFilter, includeCompleted = false)
        if (candidates.isEmpty()) return null
        return candidates[random.nextInt(candidates.size)]
    }
}
