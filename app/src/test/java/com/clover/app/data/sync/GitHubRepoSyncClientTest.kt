package com.clover.app.data.sync

import com.clover.app.domain.CalendarEvent
import com.clover.app.domain.Milestone
import com.clover.app.domain.OwnerTag
import com.clover.app.domain.PartnerRole
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.util.Base64

class GitHubRepoSyncClientTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun `normalizeRepoSlug accepts owner slash repo and full GitHub URLs`() {
        assertEquals("DaltonShort/clover-sync", GitHubRepoSyncClient.normalizeRepoSlug("DaltonShort/clover-sync"))
        assertEquals("DaltonShort/clover-sync", GitHubRepoSyncClient.normalizeRepoSlug("https://github.com/DaltonShort/clover-sync"))
        assertEquals("DaltonShort/clover-sync", GitHubRepoSyncClient.normalizeRepoSlug("https://github.com/DaltonShort/clover-sync.git"))
        assertEquals("DaltonShort/clover-sync", GitHubRepoSyncClient.normalizeRepoSlug("github.com/DaltonShort/clover-sync/"))
        assertEquals("", GitHubRepoSyncClient.normalizeRepoSlug("not-a-repo"))
        assertEquals("", GitHubRepoSyncClient.normalizeRepoSlug(""))
    }

    @Test
    fun `fetchSnapshot returns empty RemoteGitHubSyncFile on 404 and decodes base64 JSON on 200`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val client = GitHubRepoSyncClient(baseUrl = server.url("/").toString())

            // First call: 404 (not created yet)
            server.enqueue(MockResponse().setResponseCode(404).setBody("""{"message":"Not Found"}"""))
            val missing = client.fetchSnapshot("DaltonShort/clover-sync", "ghp_test", "clvr-26")
            assertNull(missing.snapshot)
            assertNull(missing.sha)
            val req1 = server.takeRequest()
            assertEquals("GET", req1.method)
            assertEquals("/repos/DaltonShort/clover-sync/contents/sync/clover-CLVR26.json", req1.path)
            assertEquals("Bearer ghp_test", req1.getHeader("Authorization"))

            // Second call: 200 with newline-wrapped base64 content (matching real GitHub API)
            val expected = GitHubSyncSnapshot(
                coupleCode = "CLVR26",
                updatedAt = 12345L,
                lastEditorRole = PartnerRole.PARTNER_B,
                lastEditorName = "Wife",
                calendarEvents = listOf(
                    CalendarEvent("e1", "CLVR26", "Date Night", "2026-12-30", "19:00", ownerTag = OwnerTag.BOTH, updatedAt = 12345L)
                )
            )
            val b64 = Base64.getEncoder().encodeToString(json.encodeToString(expected).toByteArray(StandardCharsets.UTF_8))
                .chunked(60)
                .joinToString("\n")
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"sha":"abc123sha","content":${json.encodeToString(b64)}}""")
            )

            val loaded = client.fetchSnapshot("https://github.com/DaltonShort/clover-sync", "ghp_test", "CLVR26")
            assertEquals("abc123sha", loaded.sha)
            assertEquals(1, loaded.snapshot?.calendarEvents?.size)
            assertEquals("Date Night", loaded.snapshot?.calendarEvents?.first()?.title)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `pushSnapshot sends sha on update and throws GitHubSyncConflictException on 409`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val client = GitHubRepoSyncClient(baseUrl = server.url("/").toString())
            val snap = GitHubSyncSnapshot(
                coupleCode = "CLVR26",
                updatedAt = 999L,
                lastEditorRole = PartnerRole.PARTNER_A,
                lastEditorName = "Dalton",
                milestones = listOf(Milestone("m1", "CLVR26", "Anniversary", "2027-09-14", updatedAt = 999L))
            )

            // First push checks repo visibility (private: true), then PUTs
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"private":true}"""))
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"content":{"sha":"newsha456"}}""")
            )
            val newSha = client.pushSnapshot("DaltonShort/clover-sync", "ghp_test", "CLVR26", snap, sha = "oldsha123")
            assertEquals("newsha456", newSha)
            val repoCheckReq = server.takeRequest()
            assertEquals("GET", repoCheckReq.method)
            assertEquals("/repos/DaltonShort/clover-sync", repoCheckReq.path)
            val putReq = server.takeRequest()
            assertEquals("PUT", putReq.method)
            val putBody = putReq.body.readUtf8()
            assertTrue(putBody.contains("\"sha\":\"oldsha123\""))
            assertTrue(putBody.contains("Clover sync (Dalton)"))

            // 409 conflict (repo already cached as private, so direct PUT)
            server.enqueue(MockResponse().setResponseCode(409).setBody("""{"message":"does not match"}"""))
            try {
                client.pushSnapshot("DaltonShort/clover-sync", "ghp_test", "CLVR26", snap, sha = "stale")
                fail("Expected GitHubSyncConflictException")
            } catch (_: GitHubSyncConflictException) {
                // expected
            }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `pushSnapshot refuses to write to a public repository`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val client = GitHubRepoSyncClient(baseUrl = server.url("/").toString())
            val snap = GitHubSyncSnapshot(coupleCode = "CLVR26", updatedAt = 1L)
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"private":false}"""))
            try {
                client.pushSnapshot("DaltonShort/public-repo", "ghp_test", "CLVR26", snap, sha = null)
                fail("Expected SecurityException for public repo")
            } catch (_: SecurityException) {
                // expected
            }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `fetchSnapshot falls back to Git Blobs API for large files and throws on corrupt JSON`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val client = GitHubRepoSyncClient(baseUrl = server.url("/").toString())
            val bigSnap = GitHubSyncSnapshot(
                coupleCode = "CLVR26",
                updatedAt = 555L,
                milestones = listOf(Milestone("m1", "CLVR26", "Trip", "2027-06-01", updatedAt = 555L))
            )
            // Contents API omits content for files > 1 MB
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"sha":"bigblobsha","content":"","encoding":"none"}"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody(json.encodeToString(bigSnap)))

            val loaded = client.fetchSnapshot("DaltonShort/clover-sync", "ghp_test", "CLVR26")
            assertEquals("bigblobsha", loaded.sha)
            assertEquals(1, loaded.snapshot?.milestones?.size)
            server.takeRequest() // contents
            val blobReq = server.takeRequest()
            assertEquals("/repos/DaltonShort/clover-sync/git/blobs/bigblobsha", blobReq.path)

            // Corrupt JSON must throw instead of returning null snapshot with valid SHA
            val corruptB64 = Base64.getEncoder().encodeToString("not-json".toByteArray(StandardCharsets.UTF_8))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"sha":"corruptsha","content":"$corruptB64"}"""))
            try {
                client.fetchSnapshot("DaltonShort/clover-sync", "ghp_test", "CLVR26")
                fail("Expected IllegalStateException on corrupt remote snapshot")
            } catch (_: IllegalStateException) {
                // expected
            }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `hasSameContentAs ignores list order and updatedAt metadata`() {
        val e1 = CalendarEvent("e1", "CLVR26", "Dinner", "2026-12-30", "19:00", updatedAt = 100L)
        val e2 = CalendarEvent("e2", "CLVR26", "Movie", "2026-12-31", "20:00", updatedAt = 200L)
        val a = GitHubSyncSnapshot(coupleCode = "CLVR26", updatedAt = 100L, calendarEvents = listOf(e1, e2))
        val b = GitHubSyncSnapshot(coupleCode = "CLVR26", updatedAt = 999L, calendarEvents = listOf(e2, e1))
        val c = GitHubSyncSnapshot(coupleCode = "CLVR26", updatedAt = 999L, calendarEvents = listOf(e1))
        assertTrue(a.hasSameContentAs(b))
        assertFalse(a.hasSameContentAs(c))
    }
}
