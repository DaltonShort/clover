package com.clover.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DateMatchEngineTest {

    @Test
    fun `mutual right swipe creates a match and moves idea out of deck`() {
        val idea = DateIdea(
            id = "d1",
            coupleCode = "CLVR26",
            title = "Botanical Garden Picnic",
            category = DateCategory.ACTIVITY
        )

        val afterA = DateMatchEngine.applySwipe(idea, PartnerRole.PARTNER_A, liked = true, now = 100L)
        assertFalse(afterA.becameMatch)
        assertEquals(SwipeVote.YES, afterA.updatedIdea.partnerAVote)
        assertEquals(SwipeVote.NONE, afterA.updatedIdea.partnerBVote)

        val afterB = DateMatchEngine.applySwipe(afterA.updatedIdea, PartnerRole.PARTNER_B, liked = true, now = 200L)
        assertTrue(afterB.becameMatch)
        assertTrue(afterB.updatedIdea.isMutualMatch())
    }

    @Test
    fun `swipe left does not match even if partner swiped right`() {
        val idea = DateIdea(
            id = "d2",
            coupleCode = "CLVR26",
            title = "Late Night Ramen",
            category = DateCategory.RESTAURANT,
            partnerAVote = SwipeVote.YES
        )

        val afterB = DateMatchEngine.applySwipe(idea, PartnerRole.PARTNER_B, liked = false, now = 300L)
        assertFalse(afterB.becameMatch)
        assertFalse(afterB.updatedIdea.isMutualMatch())
        assertEquals(SwipeVote.NO, afterB.updatedIdea.partnerBVote)
    }

    @Test
    fun `swipeDeckFor returns only unswiped non-deleted ideas for current partner`() {
        val ideas = listOf(
            DateIdea("1", "C", "Sushi Spot", DateCategory.RESTAURANT, partnerAVote = SwipeVote.NONE),
            DateIdea("2", "C", "Already Swiped", DateCategory.RESTAURANT, partnerAVote = SwipeVote.YES),
            DateIdea("3", "C", "Deleted", DateCategory.ACTIVITY, deleted = true),
            DateIdea("4", "C", "Partner Liked Waiting On Me", DateCategory.DATE_NIGHT, partnerBVote = SwipeVote.YES)
        )

        val deck = DateMatchEngine.swipeDeckFor(ideas, PartnerRole.PARTNER_A, categoryFilter = null)
        // Ideas partner already liked should surface first for faster matches!
        assertEquals(listOf("4", "1"), deck.map { it.id })
    }

    @Test
    fun `matchedCollection filters by category and pickRandom selects active match`() {
        val ideas = listOf(
            DateIdea("1", "C", "Bistro", DateCategory.RESTAURANT, partnerAVote = SwipeVote.YES, partnerBVote = SwipeVote.YES),
            DateIdea("2", "C", "Hiking", DateCategory.ACTIVITY, partnerAVote = SwipeVote.YES, partnerBVote = SwipeVote.YES),
            DateIdea("3", "C", "Old Match", DateCategory.RESTAURANT, partnerAVote = SwipeVote.YES, partnerBVote = SwipeVote.YES, completed = true)
        )

        val restaurants = DateMatchEngine.matchedCollection(ideas, DateCategory.RESTAURANT, includeCompleted = false)
        assertEquals(1, restaurants.size)
        assertEquals("Bistro", restaurants[0].title)

        val picked = DateMatchEngine.pickRandomMatch(ideas, categoryFilter = null)
        assertNotNull(picked)
        assertFalse(picked!!.completed)
    }
}
