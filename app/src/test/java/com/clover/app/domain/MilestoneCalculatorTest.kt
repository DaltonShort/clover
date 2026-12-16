package com.clover.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MilestoneCalculatorTest {

    @Test
    fun `yearly anniversary rolls over to next year when date passed`() {
        val wedding = Milestone(
            id = "m1",
            coupleCode = "CLVR26",
            title = "Wedding Anniversary",
            targetDate = "2023-06-15",
            repeatYearly = true
        )
        val today = LocalDate.of(2026, 12, 15)
        val status = MilestoneCalculator.compute(wedding, today)

        assertEquals(LocalDate.of(2027, 6, 15), status.nextOccurrence)
        assertEquals(182L, status.daysUntil)
        assertEquals(4, status.upcomingAnniversaryYear)
        assertTrue(status.summaryLabel.contains("182 days"))
    }

    @Test
    fun `milestone today reports zero days until and celebrates`() {
        val anniversary = Milestone(
            id = "m2",
            coupleCode = "CLVR26",
            title = "Dating Anniversary",
            targetDate = "2020-12-15",
            repeatYearly = true
        )
        val today = LocalDate.of(2026, 12, 15)
        val status = MilestoneCalculator.compute(anniversary, today)

        assertEquals(0L, status.daysUntil)
        assertEquals(6, status.upcomingAnniversaryYear)
        assertEquals("Today!", status.countdownBadge)
    }

    @Test
    fun `one-time past milestone reports days since`() {
        val trip = Milestone(
            id = "m3",
            coupleCode = "CLVR26",
            title = "Honeymoon",
            targetDate = "2026-12-01",
            repeatYearly = false
        )
        val today = LocalDate.of(2026, 12, 15)
        val status = MilestoneCalculator.compute(trip, today)

        assertEquals(-14L, status.daysUntil)
        assertEquals("14d ago", status.countdownBadge)
    }

    @Test
    fun `nextUpcoming selects closest non-deleted future or today milestone`() {
        val today = LocalDate.of(2026, 12, 15)
        val items = listOf(
            Milestone("1", "C", "Wedding", "2023-06-15", repeatYearly = true),
            Milestone("2", "C", "New Year Trip", "2026-12-31", repeatYearly = false),
            Milestone("3", "C", "Deleted", "2026-12-16", repeatYearly = false, deleted = true),
            Milestone("4", "C", "Old Trip", "2025-05-01", repeatYearly = false)
        )
        val next = MilestoneCalculator.nextUpcoming(items, today)

        assertNotNull(next)
        assertEquals("New Year Trip", next!!.milestone.title)
        assertEquals(16L, next.daysUntil)
    }

    @Test
    fun `nextUpcoming returns null when no upcoming milestones exist`() {
        val today = LocalDate.of(2026, 12, 15)
        val items = listOf(
            Milestone("1", "C", "Past Event", "2024-01-01", repeatYearly = false)
        )
        assertNull(MilestoneCalculator.nextUpcoming(items, today))
    }
}
