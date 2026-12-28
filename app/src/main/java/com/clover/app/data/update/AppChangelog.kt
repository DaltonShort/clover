package com.clover.app.data.update

data class ChangelogEntry(
    val versionLabel: String,
    val dateLabel: String,
    val title: String,
    val highlights: List<String>
)

/**
 * In-app release history shown in Clover's "What's New" changelog dialog.
 * Add a new entry at the top of [entries] for every user-facing update.
 */
object AppChangelog {
    val entries: List<ChangelogEntry> = listOf(
        ChangelogEntry(
            versionLabel = "Latest",
            dateLabel = "Dec 2026",
            title = "Home Update Alert & In-App Changelog",
            highlights = listOf(
                "Added an Update Available banner right on the Home screen so new Clover updates are easy to spot.",
                "Download and install updates in one tap directly from the Home screen.",
                "Added a reviewable What's New changelog accessible from both Home and Settings."
            )
        ),
        ChangelogEntry(
            versionLabel = "PR #10",
            dateLabel = "Dec 2026",
            title = "Anywhere Sync & Google Calendar Import",
            highlights = listOf(
                "Added automatic Anywhere Sync using a private GitHub repo so calendar, lists, Date Match, milestones, and nudges sync over cellular or Wi-Fi.",
                "Added background periodic sync and instant auto-sync after adding, editing, or importing events.",
                "Added direct Google Calendar import from the phone's Calendar app with cross-phone deduplication."
            )
        ),
        ChangelogEntry(
            versionLabel = "PR #9",
            dateLabel = "Dec 2026",
            title = "Date Match Photos & Compact Layout",
            highlights = listOf(
                "Made Date Match cards more compact and easier to swipe.",
                "Added automatic venue photo enrichment and place descriptions."
            )
        ),
        ChangelogEntry(
            versionLabel = "PR #8",
            dateLabel = "Dec 2026",
            title = "Date Card Redesign",
            highlights = listOf(
                "Redesigned Date Match cards with full multi-line custom notes.",
                "Refreshed venue imagery and metadata on rediscovery while keeping both partners' votes."
            )
        ),
        ChangelogEntry(
            versionLabel = "PR #6–#7",
            dateLabel = "Dec 2026",
            title = "Place Discovery & Persistent Release Signing",
            highlights = listOf(
                "Improved nearby place discovery reliability.",
                "Enabled persistent release signing so in-app updates install over existing versions without reinstalling."
            )
        ),
        ChangelogEntry(
            versionLabel = "PR #4–#5",
            dateLabel = "Dec 2026",
            title = "Home Wi-Fi Peer-to-Peer Sync",
            highlights = listOf(
                "Added automatic phone-to-phone sync over Home Wi-Fi with zero cloud setup.",
                "Added a same-role warning banner if both phones are accidentally set to the same partner."
            )
        ),
        ChangelogEntry(
            versionLabel = "PR #2",
            dateLabel = "Dec 2026",
            title = "In-App Updater",
            highlights = listOf(
                "Added GitHub Releases update checking and one-tap APK download & install in Settings."
            )
        ),
        ChangelogEntry(
            versionLabel = "v1.0",
            dateLabel = "Dec 2026",
            title = "Clover Launch",
            highlights = listOf(
                "Shared milestones countdown & home-screen widget.",
                "Shared couple's calendar with .ics import/export and local reminders.",
                "Date Match swiping, shared lists, and 'Thinking about you' nudges."
            )
        )
    )
}
