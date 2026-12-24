<div align="center">

<img src="app/src/main/res/drawable/ic_mihrab_foreground.jpg" width="96" height="96" alt="Mihrab App Icon" style="border-radius: 22px;" />

# Mihrab — Namaz Tracker

**A calm, editorial Android prayer companion for your five daily prayers.**

Track daily prayers and streaks, compute accurate Adhan prayer times with DST-safe reminders, keep your Qaza backlog in sync automatically, find the true Qibla, and count dhikr — all backed by your Google account.

![Platform](https://img.shields.io/badge/Platform-Android%20(API%2024%2B)-0E4D3E?style=flat-square&logo=android&logoColor=white)
![Language](https://img.shields.io/badge/Language-Kotlin-0E4D3E?style=flat-square&logo=kotlin&logoColor=white)
![UI](https://img.shields.io/badge/UI-Jetpack%20Compose%20%2B%20M3-0E4D3E?style=flat-square)
![Backend](https://img.shields.io/badge/Sync-Firebase%20Firestore%20%2B%20Auth-B88D3B?style=flat-square&logo=firebase&logoColor=white)
![Prayer Math](https://img.shields.io/badge/Times-Adhan2-1B6B52?style=flat-square)

</div>

---

## Visual Snapshots

### Welcome, Today Dashboard & Streaks / Qaza

![Mihrab Core Screens Showcase](docs/screenshots/core_screens.jpg)

### Qibla Compass, Digital Tasbih & Settings

![Mihrab Tools and Settings Showcase](docs/screenshots/tools_and_settings.jpg)

> *Note: The images above are conceptual UI preview mockups illustrating the warm ivory (`#FAF6EF`), deep mosque emerald (`#0E4D3E`), and antique gold (`#B88D3B`) design system. You can replace them with live screenshots captured from your Android device anytime.*

<details>
<summary><b>Artwork & Brand Assets</b></summary>
<br />
<p align="center">
  <img src="app/src/main/res/drawable/img_auth_arch.jpg" width="240" alt="Mihrab Welcome Arch Artwork" />
  &nbsp;&nbsp;
  <img src="app/src/main/res/drawable/img_hero_pattern.jpg" width="420" alt="Mihrab Geometric Emerald Pattern" />
</p>
</details>

---

## Features

- **Today Dashboard**
  - Deep emerald geometric hero card displaying the next upcoming prayer, local formatted time, live countdown ticker, sunrise time, city/calculation badge, and daily completion ring (`X/5`).
  - Native **Umm al-Qura Hijri date** (`android.icu.util.IslamicCalendar`) with a configurable `−2` to `+2` day moon-sighting offset.
  - 7-day horizontal date selector and spacious cards for **Fajr, Dhuhr, Asr, Maghrib, and Isha** with **On Time / Late / Missed** logging, **Jama'ah** toggle, and per-prayer reminder bell.
- **Accurate Adhan2 Prayer Times & Reminders**
  - Powered by [`com.batoulapps.adhan:adhan2`](https://github.com/batoulapps/adhan-kotlin) with Core Library Desugaring (`minSdk 24`).
  - Calculation methods: **MWL**, **ISNA**, **Umm al-Qura** (with conditional **+30 min Ramadan Isha** rule), **Egyptian**, and **Karachi**.
  - **Asr schools**: Standard (Shafi'i / Maliki / Hanbali) and Hanafi, plus **High-Latitude Rules** and per-prayer minute offsets (`−30` to `+30`).
  - Auto country-code defaults (e.g., `PK` → Karachi + Hanafi, `SA` → Umm al-Qura, `US`/`CA` → ISNA, `EG` → Egyptian, `GB`/EU → MWL).
  - Offline `AlarmManager` reminders (`setExactAndAllowWhileIdle` with `setAndAllowWhileIdle` fallback) and `BootReceiver` rescheduling after reboot, clock change, or timezone/DST transitions.
- **Streaks & Coupled Qaza Ledger**
  - Clear consistency definitions: *done* = On Time or Late, *perfect day* = 5/5, *current streak* = consecutive perfect days ending today (or yesterday if today isn't finished), *best streak*, *30-day rate* (`done ÷ 150`), and a **28-day emerald dot heatmap**.
  - **Auto-track missed prayers** (on by default): marking a prayer **Missed** atomically updates the Qaza ledger inside a Firestore transaction (with quick **Undo** snackbar).
  - `+1` / `−1` makeup counters clamped safely at `≥ 0`, lifetime `totalMadeUp` tracking, and a **Set Starting Backlog** estimator (years / months / days).
  - **Opt-in "Plan My Qaza" Sheet**: Streams a personalized makeup schedule via **Firebase AI Logic** (`gemini-4-hydrogen`, `ThinkingLevel.HIGH`, App Check secured) with an explicit privacy note before sending backlog/30-day summary data.
- **Qibla Compass & Digital Tasbih**
  - Live rotating Compose `Canvas` compass using accelerometer + magnetometer with `DisplayManager` rotation remapping and **`GeomagneticField` declination correction** toward the Kaaba (`21.4225° N, 39.8262° E`), plus low-accuracy calibration hints and gold alignment lock (`±5°`) with haptic cue.
  - Haptic digital Tasbih with spring pulse animation, concentric progress ring, built-in dhikr presets (*SubhanAllah · 33*, *Alhamdulillah · 33*, *Allahu Akbar · 34*, *Astaghfirullah · 100*, *La ilaha illallah · 100*), custom dhikr creator, round tracker, lifetime synced total, and guarded reset.
- **Cloud Sync & Privacy**
  - Authenticated exclusively via **Google Sign-In (Jetpack Credential Manager)** with silent auto sign-in for returning users.
  - Zero-trust per-user **Cloud Firestore** isolation under `/users/{uid}/...` with schema validation, enum allowlists, bounded numeric ranges, immutable ownership, and server timestamps.
- **Adaptive & Accessible Design**
  - Full edge-to-edge layout with `WindowInsets` handling, dark **Obsidian Emerald** theme counterpart, bundled **Cormorant Garamond** + **Plus Jakarta Sans** fonts (with tabular numerals), WCAG-safe Burnished Bronze text token (`#7D5B1C`), TalkBack labels, and adaptive `NavigationBar` (phones) → `NavigationRail` (tablets/foldables).

---

## Architecture

```text
┌────────────────────────────────────────────────────────────────────────┐
│                       MainActivity (Edge-to-Edge)                      │
│         configureAppCheck(this, intent)  ·  Auth Gate (key(uid))       │
└───────────────────────────────┬────────────────────────────────────────┘
                                │
             ┌──────────────────┴──────────────────┐
             ▼                                     ▼
┌────────────────────────┐           ┌───────────────────────────────────┐
│      AuthScreen        │           │     MihrabApp (Adaptive Shell)    │
│  CredentialManager     │           │  NavigationBar / NavigationRail   │
│  GetSignInWithGoogle   │           │  key(uid) Scoped ViewModels       │
└────────────────────────┘           └─┬────────┬─────────┬────────────┬─┘
                                       │        │         │            │
                                       ▼        ▼         ▼            ▼
                                 ┌─────────┐┌───────┐┌─────────┐┌──────────┐
                                 │  Today  ││Streaks││  Tools  ││ Settings │
                                 │ Screen  ││& Qaza ││ Qibla / ││ & Alarms │
                                 │         ││Screen ││ Tasbih  ││  Screen  │
                                 └────┬────┘└───┬───┘└────┬────┘└────┬─────┘
                                      │         │         │          │
                                      └─────────┴────┬────┴──────────┘
                                                     ▼
┌────────────────────────────────────────────────────────────────────────┐
│                       MihrabViewModel (StateFlow)                      │
└──────┬──────────────────────┬───────────────────────┬──────────────────┘
       │                      │                       │
       ▼                      ▼                       ▼
┌──────────────┐   ┌────────────────────┐   ┌──────────────────────────┐
│ Domain Layer │   │  MihrabRepository  │   │   Platform & AI Layer    │
│ · Adhan2     │   │ Named DB Instance  │   │ · Fused Location / GPS   │
│ · Hijri ICU  │   │ /users/{uid}/...   │   │ · SensorMgr + Geomagnetic│
│ · Qibla Math │   │ Atomic Tx + Inc()  │   │ · AlarmMgr + BootReceiver│
│ · Streaks    │   │ Server Timestamps  │   │ · Firebase.ai (AppCheck) │
└──────────────┘   └────────────────────┘   └──────────────────────────┘
```

### Firestore Data Model

| Path | Purpose |
| :--- | :--- |
| `/users/{uid}/settings/preferences` | Location, IANA timezone, Adhan method, madhab, high-latitude rule, prayer/Hijri offsets, reminders & Qaza auto-track flag |
| `/users/{uid}/prayerLogs/{yyyy-MM-dd}` | Daily prayer statuses (`UNLOGGED` / `ON_TIME` / `LATE` / `MISSED`), Jama'ah flags, and `completedCount` (0–5) |
| `/users/{uid}/qaza/ledger` | Per-prayer remaining counts (`>= 0`) and lifetime `totalMadeUp` counter |
| `/users/{uid}/tasbih/state` | Active preset, count, target, rounds, `lifetimeTotal`, and up to 15 custom dhikr presets |

---

## Tech Stack

- **UI**: Kotlin, Jetpack Compose, Material Design 3, Coil
- **Architecture**: MVVM, Coroutines & `StateFlow`, `key(uid)` multi-account lifecycle scoping
- **Prayer & Calendar Math**: `com.batoulapps.adhan:adhan2:0.0.7`, Core Library Desugaring (`desugar_jdk_libs:2.1.4`), `android.icu.util.IslamicCalendar`
- **Backend & Security**: Firebase Authentication (Google Sign-In via Jetpack Credential Manager), Cloud Firestore (Enterprise named database), Firebase AI Logic + App Check
- **Device Integration**: Play Services Fused Location Provider, `SensorManager` + `DisplayManager` + `GeomagneticField`, `AlarmManager` + `NotificationCompat` + `BootReceiver`
- **Testing**: JUnit 4, Robolectric, Firebase Rules Unit Testing (`@firebase/rules-unit-testing` + `node:test`)

---

## Getting Started

### Prerequisites

- **Android Studio** (supporting AGP 9.x / Kotlin 2.x)
- **JDK 11+**
- A **Firebase project** with:
  - **Authentication** → Google Sign-In enabled (register your debug/release SHA-1 & SHA-256)
  - **Cloud Firestore** database created
  - **Firebase AI Logic** & **App Check** configured (optional, only required for the *Plan My Qaza* sheet)
- Place `google-services.json` in `app/` and ensure `app/src/main/res/values/firebase_applet_config.xml` defines `firestore_database_id` (and `recaptcha_site_key` for release App Check).

### Build & Run

```bash
# Build debug APK
./gradlew :app:assembleDebug

# Run unit and Robolectric tests
./gradlew :app:testDebugUnitTest
```

### Run Firestore Security Rules Tests

With the Firebase CLI and Node.js installed:

```bash
firebase emulators:exec --only firestore --project demo-no-project "node --test firestore.test.js"
```

---

## Permissions

Mihrab follows least-privilege runtime permission flows:

| Permission | Purpose |
| :--- | :--- |
| `INTERNET`, `ACCESS_NETWORK_STATE` | Cloud sync with Firebase & Google Sign-In |
| `ACCESS_COARSE_LOCATION`, `ACCESS_FINE_LOCATION` | Requested *only* when tapping **Auto GPS** (manual city/coordinate entry works with zero permissions) |
| `POST_NOTIFICATIONS` | Requested *only* when enabling prayer reminders on Android 13+ |
| `SCHEDULE_EXACT_ALARM` | Optional settings-panel upgrade on Android 12+/13+; falls back cleanly to inexact alarms |
| `RECEIVE_BOOT_COMPLETED` | Reschedules reminders after device reboot, time change, or DST/timezone updates |
| `VIBRATE` | Subtle haptic feedback on Tasbih taps and Qibla alignment lock |

---

## Design Tokens

| Token | Light | Dark |
| :--- | :--- | :--- |
| Background | `#FAF6EF` (Warm Ivory) | `#0B1A16` (Obsidian Emerald) |
| Surface | `#FFFDF9` (Alabaster) | `#122721` (Dark Jade) |
| Primary | `#0E4D3E` (Mosque Emerald) | `#6EC4A7` (Emerald Highlight) |
| Accent (Decorative) | `#B88D3B` (Antique Gold) | `#D6AE5A` (Luminous Gold) |
| Accent (Text-Safe) | `#7D5B1C` (Burnished Bronze) | `#D6AE5A` (Luminous Gold) |

---

## Roadmap

- [ ] Jetpack Glance home-screen widget (next prayer countdown & quick log tap)
- [ ] Firebase Remote Config integration behind `PlannerConfigProvider`
- [ ] Live device screenshots replacing preview mockups in `docs/screenshots/`

---

## License

This project is shared for learning and personal use. Prayer times are computed using the MIT-licensed [Adhan Kotlin](https://github.com/batoulapps/adhan-kotlin) library.
