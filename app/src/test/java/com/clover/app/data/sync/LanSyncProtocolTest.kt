package com.clover.app.data.sync

import com.clover.app.domain.ActivityNotification
import com.clover.app.domain.DateCategory
import com.clover.app.domain.DateIdea
import com.clover.app.domain.ListItem
import com.clover.app.domain.Milestone
import com.clover.app.domain.NotificationKind
import com.clover.app.domain.PartnerRole
import com.clover.app.domain.SwipeVote
import com.clover.app.domain.SyncMerger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Socket

class LanSyncProtocolTest {

    @Test
    fun `peer-to-peer Wi-Fi sync merges both phones and forms mutual Date Matches in one round trip`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val phoneBMilestones = mutableListOf(
            Milestone("m2", "CLVR26", "Dating Anniversary", "2022-05-10", updatedAt = 200L)
        )
        val phoneBDates = mutableListOf(
            DateIdea("d1", "CLVR26", "Botanical Garden", DateCategory.ACTIVITY, partnerBVote = SwipeVote.YES, updatedAt = 300L)
        )
        val phoneBLists = mutableListOf(
            ListItem("l2", "CLVR26", "Groceries", "Coffee beans", addedBy = PartnerRole.PARTNER_B, updatedAt = 250L)
        )
        val phoneBNotifs = mutableListOf(
            ActivityNotification("n2", "CLVR26", "From Her", "Thinking about you ❤️", NotificationKind.NUDGE, PartnerRole.PARTNER_B, read = true, updatedAt = 300L)
        )

        val server = LanSyncServer { incoming ->
            if (SyncMerger.normalizeCoupleCode(incoming.coupleCode) != "CLVR26") {
                return@LanSyncServer Result.failure(SecurityException("Code mismatch"))
            }
            val mergedM = SyncMerger.mergeByUpdatedAt(phoneBMilestones, incoming.milestones, { it.id }, { it.updatedAt })
            val mergedD = SyncMerger.mergeDateIdeas(phoneBDates, incoming.dateIdeas)
            val mergedL = SyncMerger.mergeByUpdatedAt(phoneBLists, incoming.listItems, { it.id }, { it.updatedAt })
            val mergedN = SyncMerger.mergeNotificationsLocalState(phoneBNotifs, incoming.notifications)
            Result.success(
                LanSyncPayload(
                    coupleCode = "CLVR26",
                    senderRole = PartnerRole.PARTNER_B,
                    senderName = "Wife",
                    milestones = mergedM,
                    listItems = mergedL,
                    dateIdeas = mergedD,
                    notifications = mergedN.map { it.copy(read = false, deleted = false) }
                )
            )
        }

        try {
            val port = server.start(scope, bindHost = "127.0.0.1")
            val client = LanSyncClient()

            val phoneAPayload = LanSyncPayload(
                coupleCode = "CLVR26",
                senderRole = PartnerRole.PARTNER_A,
                senderName = "Dalton",
                milestones = listOf(Milestone("m1", "CLVR26", "Wedding", "2024-09-14", updatedAt = 400L)),
                listItems = listOf(ListItem("l1", "CLVR26", "Groceries", "Sourdough", addedBy = PartnerRole.PARTNER_A, updatedAt = 400L)),
                dateIdeas = listOf(DateIdea("d1", "CLVR26", "Botanical Garden", DateCategory.ACTIVITY, partnerAVote = SwipeVote.YES, updatedAt = 400L))
            )

            val response = client.syncWithPeer("127.0.0.1", port, phoneAPayload).getOrThrow()
            assertEquals(2, response.milestones.size)
            assertEquals(2, response.listItems.size)
            assertEquals(1, response.dateIdeas.size)
            assertTrue(response.dateIdeas[0].isMutualMatch())
            assertEquals(1, response.notifications.size)
            assertEquals(false, response.notifications[0].read) // local read state on Phone B didn't suppress Phone A's nudge!

            // Mismatched couple code must be rejected with SecurityException
            val wrongCode = client.syncWithPeer("127.0.0.1", port, phoneAPayload.copy(coupleCode = "OTHER9"))
            assertTrue(wrongCode.isFailure)
            assertTrue(wrongCode.exceptionOrNull() is SecurityException)

            // Health endpoint works for connectivity checks
            val healthResp = OkHttpClient().newCall(
                Request.Builder().url("http://127.0.0.1:$port/health").get().build()
            ).execute()
            assertEquals(200, healthResp.code)
            healthResp.close()

            // Abruptly dropped client connection must NOT crash or kill the sync server
            Socket("127.0.0.1", port).use { flaky ->
                flaky.getOutputStream().write("POST /sync HTTP/1.1\r\nContent-Length: 999\r\n\r\n{".toByteArray())
                flaky.getOutputStream().flush()
            }
            val afterDrop = client.syncWithPeer("127.0.0.1", port, phoneAPayload).getOrThrow()
            assertEquals(2, afterDrop.milestones.size)

            // Second server on same preferred port falls back cleanly to an ephemeral port
            val secondServer = LanSyncServer { Result.success(it) }
            try {
                val secondPort = secondServer.start(scope, bindHost = "127.0.0.1", preferredPort = port)
                assertTrue(secondPort > 0)
                assertNotEquals(port, secondPort)
            } finally {
                secondServer.stop()
            }
        } finally {
            server.stop()
            scope.cancel()
        }
    }
}
