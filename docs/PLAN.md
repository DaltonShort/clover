# Clover — Phased Implementation Plan (v1 MVP)

## Phase 0: Requirements, Architecture & Android Scaffold
- Finalize `docs/REQUIREMENTS.md`, `docs/RESEARCH.md`, `docs/PLAN.md`, and text-only `supabase/schema.sql`.
- Gradle 8.11.1 + AGP 8.7.3 + Kotlin 2.0.21 + Compose Material 3 + Room + OkHttp project scaffold.
- Branch off `main` (`devin/<ts>-clover-mvp`); never push directly to `main`.

## Phase 1: Pure Domain Engines & Room Data Layer (TDD)
Write JUnit 4 unit tests first, then implement:
1. `MilestoneCalculator` — days-until, days-since, next upcoming milestone selection, yearly anniversary rollover.
2. `CalendarEngine` & `IcsParser` — month grid layout, date grouping, owner filters, `.ics` import & export round-trip.
3. `DateMatchEngine` — per-partner swipe voting, mutual match detection, category filtering, "Pick for Us" randomizer.
4. `SyncMerger` — last-write-wins merge, couple invite code generation/normalization.
5. `PlaceDiscoveryService` — unit tests with `MockWebServer` for both Google Places API (New) and OpenStreetMap Overpass/Nominatim parsing.
6. Room entities, DAOs, database, seed data, and `CloverRepository`.

## Phase 2: Customizable Local Reminders & Places Discovery
- `ReminderScheduler` + `EventReminderReceiver` + notification channel + Android 13+ notification permission flow.
- GPS location helper (`LocationManager`) + city/zip geocoding for in-town and out-of-town Date Match discovery.

## Phase 3: Botanical UI (4 Tabs + Dark Mode + Home Widget + Settings)
- `CloverTheme` with **Light & Dark Mode** (sage green, warm terracotta, cream paper / deep forest night).
- **HomeTab**: Next Milestone hero card, Manage Milestones dialog, **"Thinking about you ❤️" Nudge** (1-tap default + custom message), Activity/Notifications feed, Today's Events preview.
- **MilestoneWidgetProvider**: Native Android home-screen widget displaying the next upcoming milestone and days left.
- **CalendarTab**: Monthly grid with colored dots, day agenda, Add/Edit Event sheet with customizable reminder picker, `.ics` Import/Export, "Open in Google Calendar".
- **DateMatchTab**: Search bar ("Near Me" GPS or enter any city/zip) + category filter, draggable Tinder-style swipe deck with ratings/reviews/address, Pass/Like buttons, custom idea dialog, **"It's a Match!"** celebration dialog, and **Matched Collection** view ("Pick for Us" spinner, "Open in Google Maps", "Add to Calendar").
- **ListsTab**: Simple shared check-off lists (Groceries, Home To-Do, custom lists) with fast inline add & clear completed.
- **SettingsScreen**: Partner names, Couple Invite Code, Light/Dark/System theme picker, optional Supabase URL/Key + Sync Now, optional Google Places API key, and Local Mode Partner Perspective Switcher.

## Phase 4: Supabase Sync, CI Workflow, APK Build & Delivery
- Wire `SupabaseRestClient` for all 5 text tables.
- Add `.github/workflows/build-apk.yml` (runs unit tests + builds downloadable APK artifact & release).
- Run full unit test suite (`./gradlew testDebugUnitTest`) and assemble signed APK (`./gradlew assembleRelease`).
- Open PR on `DaltonShort/clover` and attach the downloadable `.apk` directly in chat with install steps and a test checklist.
