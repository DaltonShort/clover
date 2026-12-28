package com.clover.app.data.sync

import com.clover.app.domain.ActivityNotification
import com.clover.app.domain.CalendarEvent
import com.clover.app.domain.DateIdea
import com.clover.app.domain.ListItem
import com.clover.app.domain.Milestone
import com.clover.app.domain.PartnerRole
import com.clover.app.domain.SyncMerger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Collections
import java.util.concurrent.TimeUnit

@Serializable
data class GitHubSyncSnapshot(
    val schemaVersion: Int = 1,
    val coupleCode: String,
    val updatedAt: Long = 0L,
    val lastEditorRole: PartnerRole = PartnerRole.PARTNER_A,
    val lastEditorName: String = "",
    val lastEditorDeviceId: String = "",
    val milestones: List<Milestone> = emptyList(),
    val calendarEvents: List<CalendarEvent> = emptyList(),
    val listItems: List<ListItem> = emptyList(),
    val dateIdeas: List<DateIdea> = emptyList(),
    val notifications: List<ActivityNotification> = emptyList()
) {
    fun hasSameContentAs(other: GitHubSyncSnapshot?): Boolean {
        if (other == null) return false
        return coupleCode == other.coupleCode &&
            milestones.sortedBy { it.id } == other.milestones.sortedBy { it.id } &&
            calendarEvents.sortedBy { it.id } == other.calendarEvents.sortedBy { it.id } &&
            listItems.sortedBy { it.id } == other.listItems.sortedBy { it.id } &&
            dateIdeas.sortedBy { it.id } == other.dateIdeas.sortedBy { it.id } &&
            notifications.sortedBy { it.id } == other.notifications.sortedBy { it.id }
    }
}

data class RemoteGitHubSyncFile(
    val snapshot: GitHubSyncSnapshot?,
    val sha: String?
)

class GitHubSyncConflictException(message: String) : IllegalStateException(message)

class GitHubRepoSyncClient(
    private val baseUrl: String = "https://api.github.com",
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val normalizedBaseUrl = baseUrl.trimEnd('/')
    private val verifiedPrivateRepos: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

    private fun ensurePrivateRepo(slug: String, token: String) {
        if (slug in verifiedPrivateRepos) return
        val request = Request.Builder()
            .url("$normalizedBaseUrl/repos/$slug")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "Clover-Android")
            .get()
            .build()
        client.newCall(request).execute().use { resp ->
            when (resp.code) {
                401 -> throw SecurityException("GitHub token is invalid or expired.")
                403 -> throw SecurityException("GitHub token lacks permission for '$slug'.")
                404 -> error("Private repo '$slug' not found or token cannot access it.")
                in 200..299 -> {
                    val body = resp.body?.string().orEmpty()
                    val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                    val isPrivate = obj?.get("private")?.jsonPrimitive?.content?.equals("true", ignoreCase = true) == true
                    if (!isPrivate) {
                        throw SecurityException("Refusing to sync to public repo '$slug' — make the repo Private on GitHub first.")
                    }
                    verifiedPrivateRepos.add(slug)
                }
                else -> error("Could not verify GitHub repo visibility (HTTP ${resp.code})")
            }
        }
    }

    private fun fetchRawBlob(slug: String, token: String, sha: String): String {
        val request = Request.Builder()
            .url("$normalizedBaseUrl/repos/$slug/git/blobs/$sha")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github.raw+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "Clover-Android")
            .get()
            .build()
        client.newCall(request).execute().use { resp ->
            when (resp.code) {
                in 200..299 -> return resp.body?.string().orEmpty()
                401 -> throw SecurityException("GitHub token is invalid or expired.")
                403 -> throw SecurityException("GitHub token lacks permission for '$slug'.")
                else -> error("GitHub large snapshot read failed (HTTP ${resp.code})")
            }
        }
    }

    suspend fun fetchSnapshot(
        rawRepo: String,
        rawToken: String,
        coupleCode: String
    ): RemoteGitHubSyncFile = withContext(Dispatchers.IO) {
        val slug = normalizeRepoSlug(rawRepo)
        require(slug.isNotBlank()) { "Enter GitHub repo as owner/repo (e.g. DaltonShort/clover-sync)" }
        val token = rawToken.trim()
        require(token.isNotBlank()) { "Enter your GitHub Personal Access Token" }

        val path = syncFilePath(coupleCode)
        val request = Request.Builder()
            .url("$normalizedBaseUrl/repos/$slug/contents/$path")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "Clover-Android")
            .get()
            .build()

        client.newCall(request).execute().use { resp ->
            when (resp.code) {
                404 -> RemoteGitHubSyncFile(snapshot = null, sha = null)
                401 -> throw SecurityException("GitHub token is invalid or expired.")
                403 -> throw SecurityException("GitHub token lacks permission for '$slug' (needs Contents: Read and write).")
                in 200..299 -> {
                    val body = resp.body?.string().orEmpty()
                    val obj = json.parseToJsonElement(body).jsonObject
                    val sha = obj["sha"]?.jsonPrimitive?.content
                    val rawContent = obj["content"]?.jsonPrimitive?.content.orEmpty()
                    val cleaned = rawContent.replace("\n", "").replace("\r", "").trim()
                    val decodedJson = if (cleaned.isNotBlank()) {
                        runCatching {
                            String(Base64.getDecoder().decode(cleaned), StandardCharsets.UTF_8)
                        }.getOrElse {
                            throw IllegalStateException("Remote GitHub sync file is unreadable — aborting sync to prevent data loss.")
                        }
                    } else if (!sha.isNullOrBlank()) {
                        // Contents API omits `content` for files > 1 MB; fetch raw blob by SHA instead.
                        fetchRawBlob(slug, token, sha)
                    } else {
                        throw IllegalStateException("Remote GitHub sync file had no content or SHA.")
                    }
                    val snapshot = runCatching {
                        json.decodeFromString<GitHubSyncSnapshot>(decodedJson)
                    }.getOrElse {
                        throw IllegalStateException("Remote GitHub sync file could not be parsed — aborting sync to prevent data loss.")
                    }
                    RemoteGitHubSyncFile(snapshot = snapshot, sha = sha)
                }
                else -> error("GitHub sync read failed (HTTP ${resp.code})")
            }
        }
    }

    suspend fun pushSnapshot(
        rawRepo: String,
        rawToken: String,
        coupleCode: String,
        snapshot: GitHubSyncSnapshot,
        sha: String?
    ): String = withContext(Dispatchers.IO) {
        val slug = normalizeRepoSlug(rawRepo)
        require(slug.isNotBlank()) { "Enter GitHub repo as owner/repo (e.g. DaltonShort/clover-sync)" }
        val token = rawToken.trim()
        require(token.isNotBlank()) { "Enter your GitHub Personal Access Token" }

        ensurePrivateRepo(slug, token)

        val path = syncFilePath(coupleCode)
        val encodedContent = Base64.getEncoder().encodeToString(
            json.encodeToString(snapshot).toByteArray(StandardCharsets.UTF_8)
        )
        val editorLabel = snapshot.lastEditorName.ifBlank { snapshot.lastEditorRole.name }
        val payloadObj: JsonObject = buildJsonObject {
            put("message", JsonPrimitive("Clover sync ($editorLabel)"))
            put("content", JsonPrimitive(encodedContent))
            if (!sha.isNullOrBlank()) {
                put("sha", JsonPrimitive(sha))
            }
        }

        val request = Request.Builder()
            .url("$normalizedBaseUrl/repos/$slug/contents/$path")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "Clover-Android")
            .put(payloadObj.toString().toRequestBody(jsonMedia))
            .build()

        client.newCall(request).execute().use { resp ->
            val respBody = resp.body?.string().orEmpty()
            when (resp.code) {
                in 200..299 -> {
                    val obj = runCatching { json.parseToJsonElement(respBody).jsonObject }.getOrNull()
                    obj?.get("content")?.jsonObject?.get("sha")?.jsonPrimitive?.content.orEmpty()
                }
                409 -> throw GitHubSyncConflictException("Partner updated at the same time — retrying merge")
                422 -> {
                    if (respBody.contains("sha", ignoreCase = true)) {
                        throw GitHubSyncConflictException("Remote file changed — retrying merge")
                    }
                    error("GitHub rejected sync payload (HTTP 422)")
                }
                401 -> throw SecurityException("GitHub token is invalid or expired.")
                403 -> throw SecurityException("GitHub token needs 'Contents: Read and write' permission on '$slug'.")
                404 -> error("Private repo '$slug' not found or token cannot access it.")
                else -> error("GitHub sync write failed (HTTP ${resp.code})")
            }
        }
    }

    companion object {
        fun syncFilePath(coupleCode: String): String {
            val normalized = SyncMerger.normalizeCoupleCode(coupleCode).ifBlank { "CLVR26" }
            return "sync/clover-$normalized.json"
        }

        fun normalizeRepoSlug(raw: String): String {
            var cleaned = raw.trim()
                .removePrefix("https://github.com/")
                .removePrefix("http://github.com/")
                .removePrefix("github.com/")
                .trim('/')
                .removeSuffix(".git")
            val parts = cleaned.split('/').filter { it.isNotBlank() }
            if (parts.size < 2) return ""
            val owner = parts[0]
            val repo = parts[1]
            val validSegment = Regex("^[A-Za-z0-9._-]+$")
            if (!validSegment.matches(owner) || !validSegment.matches(repo)) return ""
            return "$owner/$repo"
        }
    }
}
