# Clover — Stakeholder Requirements (v1 MVP)

## 1. Vision
Clover is a cozy, earthy botanical Android app built for Dalton and his wife. It combines a **Home dashboard** (next milestone, notifications, today's overview), a **Shared Calendar** with Google Calendar import/export and customizable reminders, a **Tinder-style Date Match** engine that discovers real nearby (or out-of-town) places with great reviews, and **Simple Shared Check-Off Lists**.

## 2. Target Platform & Distribution
- **Platform**: Native Android (API 26+ / Android 8.0 through Android 15 / API 35).
- **Distribution**: Direct APK sideloading (free, no Google Play Store). Built automatically by GitHub Actions (downloadable artifact & release) and attached in chat.
- **Visual Identity**: Earthy & botanical with **Light & Dark Mode** (System / Light / Dark toggle):
  - Light: sage green (`#5F7A61`), warm terracotta (`#C66B4E`), cream paper (`#FAF6F0`), warm sand (`#F2EAE0`), deep forest ink (`#2B332C`).
  - Dark: deep forest night (`#181F1A`), dark moss surfaces (`#232C25`), soft sage (`#8EB391`), warm terracotta (`#E08A6C`), cream ink (`#EFE9E0`).

## 3. Navigation & Features (4 Tabs + Home Widget)

### 3.1 Home Dashboard (Landing Tab)
- **Next Milestone Hero Card**: Prominently displays the next upcoming milestone (e.g., Wedding Anniversary, Dating Anniversary, Trips, Birthdays) with days remaining (or days together) and a button to manage/add unlimited custom milestones.
- **Android Home-Screen Widget**: Native `AppWidgetProvider` showing the next upcoming milestone title, date, and days remaining right on the phone's home screen.
- **"Thinking About You" Nudge Button**: One-tap button on Home to send `"Thinking about you ❤️"` (or type a custom short sweet note) to your partner's notifications feed and phone notification on sync.
- **Notifications & Activity Feed**: Shows partner nudges, upcoming reminders, new Date Matches, and recent updates (mark-as-read / clear).
- **Today at a Glance**: Today's calendar events + quick jump to open Grocery/To-Do items and unswiped Date Match cards.

### 3.2 Shared Calendar
- Monthly calendar grid with color-coded event dots (**Mine** = Sage, **Hers** = Terracotta, **Both** = Moss/Gold) and a selected-day agenda list.
- Create, edit, and delete events (title, date, optional start time, notes, owner tag).
- **Google Calendar Import & Export**:
  - Import standard `.ics` (iCalendar) files exported from Google Calendar.
  - Export Clover calendar (or single events) to `.ics` for importing into Google Calendar.
  - One-tap **"Open in Google Calendar"** action on any event using Android Calendar intent.
- **Customizable Reminder Notifications**:
  - Per-event reminder selector: None, At time of event, 15 min, 30 min, 1 hour, 1 day, or custom minutes before.
  - Scheduled locally via Android `AlarmManager` / notification channel (`POST_NOTIFICATIONS` on Android 13+).

### 3.3 Date Match (Tinder-Style Local & Out-of-Town Discovery)
- **Place Discovery**:
  - Pulls real places near the phone's current GPS location **or** any entered city/zip (for planning out-of-town trips!).
  - Supports **Google Places API (New)** (optional user API key in Settings) to fetch real Google Maps ratings, review counts, price levels, categories, and addresses.
  - Includes a **free, zero-API-key fallback** using OpenStreetMap (Nominatim geocoding + Overpass API) so nearby/out-of-town discovery works immediately out of the box without any key setup.
  - Also supports adding custom date idea cards + a curated starter deck for offline use.
- **Swipe-to-Match**:
  - Smooth horizontal card swipe (or Pass / Like buttons): Swipe Right = Yes, Swipe Left = Pass.
  - **Mutual Match**: When both partners swipe right on the same place/idea, triggers a celebratory **"It's a Match!"** pop-up and saves it to the **Matched Collection**.
- **Matched Collection**:
  - Filterable by category (`Restaurants`, `Activities`, `Out of Town`, `Date Night`, `Done`).
  - **"Pick for Us"** randomizer button when you can't decide.
  - One-tap **"Open in Google Maps"** and **"Add to Calendar"** on any matched place.

### 3.4 Simple Check-Off Lists
- Clean, fast shared checklists (default lists: **Groceries**, **Home To-Do**, plus ability to add custom lists).
- Quick inline add, tap to check off with strikethrough, and "Clear Completed".

## 4. Explicitly Out of Scope for v1
- **In-app Chat**: Dropped to keep storage simple and avoid redundant messaging complexity.
- **Shared Photo Storage / Memories**: Deferred to v2 once we decide on a dedicated photo storage strategy.

## 5. Sync, Offline-First & Pairing
- **Offline-First**: All data lives in local Room SQLite DB; app works immediately with zero account setup. Includes a "Switch Perspective (You / Partner)" toggle in Local Mode so both-partner flows (like Date Match) can be tested on one phone.
- **Two-Phone Sync (Supabase Free Tier)**: Text-only PostgreSQL tables (`milestones`, `calendar_events`, `list_items`, `date_ideas`, `activity_notifications`) scoped by a private 6-character Couple Code. Zero storage buckets needed; stays permanently within Supabase's free tier.
