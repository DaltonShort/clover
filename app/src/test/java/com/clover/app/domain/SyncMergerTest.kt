package com.clover.app.domain

import org.junit.Assert.assertEquals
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
}
