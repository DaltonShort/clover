package com.clover.app.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun `isNewerVersion compares semantic version segments numerically`() {
        assertTrue(AppUpdater.isNewerVersion("1.0.0", "1.0.1"))
        assertTrue(AppUpdater.isNewerVersion("1.0.2", "v1.0.10"))
        assertTrue(AppUpdater.isNewerVersion("1.0.9", "1.1.0"))
        assertFalse(AppUpdater.isNewerVersion("1.1.0", "1.1.0"))
        assertFalse(AppUpdater.isNewerVersion("1.1.2", "1.1.1"))
        assertFalse(AppUpdater.isNewerVersion("1.1.0", "v1.0.99"))
    }

    @Test
    fun `parseLatestRelease extracts tag, notes, and APK download url`() {
        val sampleJson = """
            {
              "tag_name": "v1.1.5",
              "body": "Added in-app updater and bug fixes",
              "assets": [
                {
                  "name": "checksums.txt",
                  "browser_download_url": "https://github.com/DaltonShort/clover/releases/download/v1.1.5/checksums.txt"
                },
                {
                  "name": "clover-android.apk",
                  "browser_download_url": "https://github.com/DaltonShort/clover/releases/download/v1.1.5/clover-android.apk"
                }
              ]
            }
        """.trimIndent()

        val release = AppUpdater.parseLatestRelease(sampleJson)
        assertNotNull(release)
        assertEquals("v1.1.5", release!!.tagName)
        assertEquals("1.1.5", release.versionName)
        assertEquals(
            "https://github.com/DaltonShort/clover/releases/download/v1.1.5/clover-android.apk",
            release.downloadUrl
        )
        assertEquals("Added in-app updater and bug fixes", release.releaseNotes)
    }

    @Test
    fun `parseLatestRelease returns null when release has no apk asset`() {
        val noApkJson = """
            {
              "tag_name": "v1.1.5",
              "body": "Notes only",
              "assets": [
                {
                  "name": "README.md",
                  "browser_download_url": "https://github.com/DaltonShort/clover/releases/download/v1.1.5/README.md"
                }
              ]
            }
        """.trimIndent()

        assertNull(AppUpdater.parseLatestRelease(noApkJson))
    }

    @Test
    fun `formatReleaseHighlights cleans GitHub auto-generated release notes`() {
        val raw = """
            ## What's Changed
            * Add automatic anywhere sync and Google Calendar import by @DaltonShort in https://github.com/DaltonShort/clover/pull/10
            - Fix Date Match card photos (#9)
            **Full Changelog**: https://github.com/DaltonShort/clover/compare/v1.3.10...v1.3.11
        """.trimIndent()

        val highlights = AppUpdater.formatReleaseHighlights(raw)
        assertEquals(
            listOf(
                "Add automatic anywhere sync and Google Calendar import",
                "Fix Date Match card photos"
            ),
            highlights
        )
    }

    @Test
    fun `AppChangelog has non-empty documented entries`() {
        assertTrue(AppChangelog.entries.isNotEmpty())
        AppChangelog.entries.forEach { entry ->
            assertTrue(entry.title.isNotBlank())
            assertTrue(entry.highlights.isNotEmpty())
        }
    }
}
