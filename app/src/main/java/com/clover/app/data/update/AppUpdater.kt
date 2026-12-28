package com.clover.app.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class ReleaseInfo(
    val tagName: String,
    val versionName: String,
    val downloadUrl: String,
    val releaseNotes: String
)

class AppUpdater(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {

    suspend fun checkForUpdate(
        currentVersion: String,
        repoOwner: String = DEFAULT_REPO_OWNER,
        repoName: String = DEFAULT_REPO_NAME
    ): Result<ReleaseInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url("https://api.github.com/repos/$repoOwner/$repoName/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Clover-Android/$currentVersion")
                .get()
                .build()
            client.newCall(request).execute().use { resp ->
                if (resp.code == 404) return@runCatching null
                if (!resp.isSuccessful) error("GitHub Releases returned HTTP ${resp.code}")
                val body = resp.body?.string().orEmpty()
                val release = parseLatestRelease(body) ?: return@runCatching null
                if (isNewerVersion(currentVersion, release.versionName)) release else null
            }
        }
    }

    suspend fun downloadApk(
        context: Context,
        downloadUrl: String,
        onProgress: (Int) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val outFile = File(updatesDir, "clover-update.apk")
            val request = Request.Builder()
                .url(downloadUrl)
                .header("Accept", "application/octet-stream")
                .header("User-Agent", "Clover-Android")
                .get()
                .build()

            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) error("Download failed (HTTP ${resp.code})")
                val body = resp.body ?: error("Empty download body")
                val totalBytes = body.contentLength()
                var downloaded = 0L
                val buffer = ByteArray(8 * 1024)
                body.byteStream().use { input ->
                    FileOutputStream(outFile).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0L) {
                                val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                onProgress(pct)
                            }
                        }
                    }
                }
                onProgress(100)
                outFile
            }
        }
    }

    companion object {
        const val DEFAULT_REPO_OWNER = "DaltonShort"
        const val DEFAULT_REPO_NAME = "clover"

        private val json = Json { ignoreUnknownKeys = true }

        fun parseLatestRelease(jsonBody: String): ReleaseInfo? {
            if (jsonBody.isBlank()) return null
            val root = runCatching { json.parseToJsonElement(jsonBody).jsonObject }.getOrNull() ?: return null
            val tag = root["tag_name"]?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotBlank() } ?: return null
            val notes = root["body"]?.jsonPrimitive?.content?.trim().orEmpty()
            val assets = root["assets"]?.jsonArray ?: return null
            val apkAsset = assets.firstOrNull { elem ->
                val name = elem.jsonObject["name"]?.jsonPrimitive?.content.orEmpty()
                name.endsWith(".apk", ignoreCase = true)
            }?.jsonObject ?: return null

            val downloadUrl = apkAsset["browser_download_url"]?.jsonPrimitive?.content?.trim()
                ?.takeIf { it.startsWith("https://") } ?: return null

            return ReleaseInfo(
                tagName = tag,
                versionName = normalizeVersion(tag),
                downloadUrl = downloadUrl,
                releaseNotes = notes
            )
        }

        fun normalizeVersion(raw: String): String =
            raw.trim().removePrefix("v").removePrefix("V")

        fun formatReleaseHighlights(rawNotes: String): List<String> {
            if (rawNotes.isBlank()) return emptyList()
            val cleaned = rawNotes
                .lineSequence()
                .map { it.trim() }
                .filter { line ->
                    line.isNotBlank() &&
                        !line.startsWith("#") &&
                        !line.startsWith("**Full Changelog**", ignoreCase = true) &&
                        !line.startsWith("Full Changelog:", ignoreCase = true)
                }
                .map { line ->
                    line.removePrefix("* ")
                        .removePrefix("- ")
                        .removePrefix("• ")
                        .replace(Regex("""\s+by\s+@\S+\s+in\s+https?://\S+\s*$"""), "")
                        .replace(Regex("""\s*\(#\d+\)\s*$"""), "")
                        .trim()
                }
                .filter { it.isNotBlank() }
                .distinct()
                .toList()
            return cleaned
        }

        fun isNewerVersion(current: String, latest: String): Boolean {
            val curParts = parseVersionParts(current)
            val latParts = parseVersionParts(latest)
            val maxLen = maxOf(curParts.size, latParts.size)
            for (i in 0 until maxLen) {
                val c = curParts.getOrElse(i) { 0 }
                val l = latParts.getOrElse(i) { 0 }
                if (l > c) return true
                if (l < c) return false
            }
            return false
        }

        private fun parseVersionParts(version: String): List<Int> {
            return normalizeVersion(version)
                .substringBefore('-')
                .split('.')
                .map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        }

        fun canInstallPackages(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.packageManager.canRequestPackageInstalls()
            } else {
                true
            }
        }

        fun buildUnknownSourcesSettingsIntent(context: Context): Intent {
            return Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        fun buildInstallIntent(context: Context, apkFile: File): Intent {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            return Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }
}
