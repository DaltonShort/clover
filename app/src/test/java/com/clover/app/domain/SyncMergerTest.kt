package com.clover.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncMergerTest {

    @Test
    fun `last write wins keeps newer record by updatedAt`() {
        val local = listOf(
            ListItem("1", "C", "Groceries", "Oat Milk", checked = true, updatedAt = 500L),
            ListItem("2", "C", "Groceries", "Apples", checked = false, updatedAt = 200L)
        )
        val remote = listOf(
            ListItem("1", "C", "Groceries", "Oat Milk", checked = false, updatedAt = 400L),
            ListItem("2", "C", "Groceries", "Honeycrisp Apples", checked = true, updatedAt = 600L),
            ListItem("3", "C", "Groceries", "Sourdough", checked = false, updatedAt = 300L)
        )

        val merged = SyncMerger.mergeByUpdatedAt(
            local = local,
            remote = remote,
            idOf = { it.id },
            updatedAtOf = { it.updatedAt }
        ).associateBy { it.id }

        assertEquals(3, merged.size)
        assertTrue(merged["1"]!!.checked) // local was newer (500 > 400)
        assertEquals("Honeycrisp Apples", merged["2"]!!.title) // remote was newer (600 > 200)
        assertEquals("Sourdough", merged["3"]!!.title) // remote-only added
    }

    @Test
    fun `couple code normalization strips spaces and uppercases`() {
        assertEquals("CLVR42", SyncMerger.normalizeCoupleCode("  clvr-42 "))
        val generated = SyncMerger.generateCoupleCode()
        assertEquals(6, generated.length)
        assertTrue(generated.all { it in 'A'..'Z' || it in '2'..'9' })
    }

    @Test
    fun `mergeDateIdeas preserves concurrent votes from both partners to form a match`() {
        val local = listOf(
            DateIdea("d1", "C", "Sushi", DateCategory.RESTAURANT, partnerAVote = SwipeVote.NONE, partnerBVote = SwipeVote.YES, updatedAt = 500L)
        )
        val remote = listOf(
            DateIdea("d1", "C", "Sushi", DateCategory.RESTAURANT, partnerAVote = SwipeVote.YES, partnerBVote = SwipeVote.NONE, updatedAt = 400L)
        )

        val merged = SyncMerger.mergeDateIdeas(local, remote)
        assertEquals(1, merged.size)
        assertTrue(merged[0].isMutualMatch())
    }

    @Test
    fun `mergeDateIdeas honors newer completion undo instead of restoring completed=true`() {
        val local = listOf(
            DateIdea("d1", "C", "Sushi", DateCategory.RESTAURANT, partnerAVote = SwipeVote.YES, partnerBVote = SwipeVote.YES, completed = false, updatedAt = 900L)
        )
        val remote = listOf(
            DateIdea("d1", "C", "Sushi", DateCategory.RESTAURANT, partnerAVote = SwipeVote.YES, partnerBVote = SwipeVote.YES, completed = true, updatedAt = 500L)
        )

        val merged = SyncMerger.mergeDateIdeas(local, remote)
        assertFalse(merged[0].completed)
    }

    @Test
    fun `mergeNotificationsLocalState keeps local read and deleted flags intact`() {
        val local = listOf(
            ActivityNotification("n1", "C", "From Dalton", "Thinking about you ❤️", NotificationKind.NUDGE, read = true, deleted = true)
        )
        val remote = listOf(
            ActivityNotification("n1", "C", "From Dalton", "Thinking about you ❤️", NotificationKind.NUDGE, read = false, deleted = false)
        )

        val merged = SyncMerger.mergeNotificationsLocalState(local, remote)
        assertTrue(merged[0].read)
        assertTrue(merged[0].deleted)
    }
}
