# Clover

A cozy, earthy botanical Android app built for two partners.

## Features (v1)
- **Home Dashboard**: Next upcoming Milestone hero card (Wedding Anniversary, Dating Anniversary, custom milestones), **"Thinking about you ❤️"** one-tap nudge button (default or custom message), Notifications feed, and Today at a Glance.
- **Home-Screen Widget**: Native Android widget displaying your next upcoming milestone and days remaining.
- **Shared Calendar**: Color-coded monthly + agenda view, **Google Calendar `.ics` import & export**, one-tap **Open in Google Calendar**, and **customizable per-event reminder notifications**.
- **Date Match**: Tinder-style swipe deck pulling real nearby places via GPS **or** any out-of-town city/zip (free OpenStreetMap out of the box, or Google Places API with star ratings & reviews if you add an optional key). Mutual right swipes trigger an **It's a Match!** celebration and save to filterable **Matched Collections** with **Pick Tonight's Date**, **Open in Google Maps**, and **Schedule**.
- **Simple Check-Off Lists**: Fast shared Groceries, Home To-Do, and custom checklists.
- **Earthy Botanical Light & Dark Mode**: System, Light, or Dark toggle in Settings.

## Install on Android (Sideload)
1. Download `clover-android.apk` from the latest GitHub Release or CI artifact.
2. Tap the APK on your Android phone (allow "Install unknown apps" for your browser/Files app if prompted).
3. Open **Clover** — everything works offline immediately! Use **Settings → Quick Switch Perspective** to try two-partner Date Match swipes on a single phone.

## Optional: Two-Phone Sync (Supabase Free Tier, ~2 minutes)
1. Create a free project at [supabase.com](https://supabase.com) (no credit card required).
2. Open **SQL Editor**, paste [`supabase/schema.sql`](supabase/schema.sql), and click **Run**.
3. Go to **Project Settings → API** and copy your **Project URL** and **anon public key**.
4. In Clover **Settings** on both phones:
   - Enter the same **Couple Invite Code** (e.g. `CLVR26`).
   - Set one phone to **Partner A** and the other to **Partner B**.
   - Paste the Supabase URL & Anon Key and tap **Save Settings** → **Sync Now**.

## Docs
- [`docs/REQUIREMENTS.md`](docs/REQUIREMENTS.md)
- [`docs/RESEARCH.md`](docs/RESEARCH.md)
- [`docs/PLAN.md`](docs/PLAN.md)
