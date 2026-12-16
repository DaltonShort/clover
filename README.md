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

## In-App Updates (Settings → App Updates)
Clover checks the latest GitHub Release on `DaltonShort/clover` and downloads/installs updates directly inside the app.

To ensure every CI build upgrades **in place** without uninstalling first, add a persistent Android release keystore to your GitHub Repository Secrets (**Settings → Secrets and variables → Actions**):
1. Generate a keystore once locally:
   ```bash
   keytool -genkeypair -v -keystore clover-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias clover
   base64 -w 0 clover-release.jks
   ```
2. Add four repository secrets:
   - `CLOVER_KEYSTORE_BASE64` (the base64 output)
   - `CLOVER_KEYSTORE_PASSWORD`
   - `CLOVER_KEY_ALIAS` (`clover`)
   - `CLOVER_KEY_PASSWORD`
3. Merge any PR to `main` — GitHub Actions signs the release APK with that persistent key and publishes a GitHub Release that **Settings → Check for Updates** installs in one tap.

## Home Wi-Fi Sync (Private · Zero Accounts or Subscriptions)
Everything is stored locally on each phone. To sync both phones directly over your home Wi-Fi:
1. Open **Settings** on both phones.
2. Enter the **same Couple Code** (e.g. `CLVR26`) and both of your names.
3. Under **"This phone belongs to:"**, tap your name on your phone and her name on hers, then tap **Save Settings**.
4. Whenever both apps are open on the same Wi-Fi, Clover discovers your partner's phone automatically and syncs milestones, calendar events, lists, Date Match swipes, and nudges directly phone-to-phone (you can also tap the top-bar sync icon or enter the partner's `IP:port` manually if your router blocks mDNS).

## Docs
- [`docs/REQUIREMENTS.md`](docs/REQUIREMENTS.md)
- [`docs/RESEARCH.md`](docs/RESEARCH.md)
- [`docs/PLAN.md`](docs/PLAN.md)
