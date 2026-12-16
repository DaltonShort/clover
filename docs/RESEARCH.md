# Clover — Technical Research & Architecture

## 1. Tech Stack
- **Language & UI**: Kotlin 2.0.21 + Jetpack Compose (Material 3, Compose BOM `2024.10.01`).
- **SDK**: `minSdk = 26` (Android 8.0), `targetSdk = 35` / `compileSdk = 35` (Android 15). Native `java.time` support.
- **Local Database**: Room 2.6.1 + KSP (reactive `Flow` queries, offline-first).
- **Networking**: OkHttp 4.12 + `kotlinx.serialization` 1.7.3 (lightweight, deterministic, easy to unit-test with `MockWebServer`).

## 2. Architecture Layers
```
com.clover.app
├── domain/                  # Pure Kotlin, 100% JVM unit-tested (TDD)
│   ├── CalendarEngine       # Month grid, date grouping, owner filtering
│   ├── IcsParser            # RFC 5545 .ics import & export for Google Calendar
│   ├── DateMatchEngine      # Swipe resolution, mutual match detection, collections, random picker
│   ├── MilestoneCalculator  # Days-until, days-since, yearly anniversary rollover, next milestone
│   └── SyncMerger           # Last-write-wins merge & couple code normalization
├── data/
│   ├── local/               # Room entities, DAOs, CloverDatabase, PreferencesStore
│   ├── places/              # PlaceDiscoveryService (Google Places API + OSM Overpass/Nominatim fallback)
│   ├── sync/                # SupabaseRestClient (text-only tables, zero storage bucket)
│   └── CloverRepository     # Single source of truth coordinating Room + Sync + Places
├── notifications/
│   ├── ReminderScheduler    # AlarmManager + BroadcastReceiver for customizable event reminders
│   └── NotificationHelper   # Android NotificationChannel management
└── ui/
    ├── theme/               # Earthy botanical palette (Sage, Terracotta, Cream Paper)
    ├── home/                # Home Dashboard + Milestone manager + Activity feed
    ├── calendar/            # Calendar grid, agenda, .ics import/export, reminder picker
    ├── dates/               # Tinder-style swipe deck, nearby/city search, Matched Collection
    ├── lists/               # Simple check-off lists
    └── settings/            # Partner setup, Couple Code, Supabase sync, Google Places key, Local Perspective toggle
```

## 3. Key Technical Decisions

### 3.1 Google Calendar Import/Export (`.ics`)
- **Export**: Generates valid RFC 5545 `VCALENDAR` / `VEVENT` text (`DTSTART`, `DTEND`, `SUMMARY`, `DESCRIPTION`, `UID`) and saves via Android Storage Access Framework (`ActivityResultContracts.CreateDocument("text/calendar")`) or shares via Android Share Sheet.
- **Import**: Parses `.ics` files picked via `ActivityResultContracts.OpenDocument` (handling `DTSTART;VALUE=DATE`, UTC `YYYYMMDDTHHMMSSZ`, local `YYYYMMDDTHHMMSS`, folded lines, and escaped characters) into Clover `CalendarEvent`s.
- **Quick Send**: Every event also has an "Open in Google Calendar" button using `Intent.ACTION_INSERT` with `CalendarContract.Events.CONTENT_URI`.

### 3.2 Customizable Reminder Notifications
- Each `CalendarEvent` stores `reminderMinutesBefore: Int?` (e.g., `null` = off, `0`, `15`, `30`, `60`, `1440`, or any custom integer).
- `ReminderScheduler` schedules exact/inexact alarms via `AlarmManager.setAndAllowWhileIdle` pointing to `EventReminderReceiver` (`BroadcastReceiver`), which fires a styled Android notification with event title & time.

### 3.3 Nearby & Out-of-Town Place Discovery
- **Location**: Uses Android `LocationManager` (coarse/fine location when granted, zero Google Play Services SDK bloat!) OR a manual city/zip search box (e.g. "Asheville, NC" or "Nashville") so planning out-of-town trips works effortlessly.
- **Primary (Optional Google Places API Key)**: Calls Google Places API (New) `places:searchText` / `places:searchNearby` requesting `displayName`, `rating`, `userRatingCount`, `formattedAddress`, `primaryTypeDisplayName`, `priceLevel`, and `googleMapsUri`, filtering for well-reviewed places (`rating >= 4.0`).
- **Zero-Key Fallback (OpenStreetMap)**: Geocodes any city/zip via Nominatim and queries Overpass API for nearby restaurants, cafes, parks, museums, wineries, and attractions, generating direct Google Maps search links for every card. Works completely free with zero setup.

### 3.4 Two-Phone Sync (Supabase Free Tier, Text-Only)
- Because chat and shared photo storage were dropped for v1, Supabase only stores 5 tiny JSON/text tables (`milestones`, `calendar_events`, `list_items`, `date_ideas`, `activity_notifications`).
- Fits trivially in the free 500 MB database forever, with no credit card or storage buckets needed.
