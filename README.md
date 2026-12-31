# CalendarS (Android & Self-Hosted NAS Server)

A private, **self-hosted**, shift-first calendar suite for **Android (Kotlin + Jetpack Compose)** and your own **NAS (Docker + SQLite + Web UI)**. All shifts, presets, secondary tags, notes, and recurring events save locally offline on your phone and sync directly to your NAS over LAN or Tailscale (with optional Google Calendar sync under Settings).

## Features

- **100% Private Self-Hosted NAS Sync (`server/`)**:
  - Tiny multi-arch Docker container (`python:3.12-alpine`, zero external dependencies, single SQLite WAL database).
  - Passphrase device pairing + persistent 256-bit Bearer sync token.
  - True **offline-first** two-way Last-Write-Wins (LWW) + delete-tombstone sync: edit anytime away from home; automatically syncs when your NAS is reachable on home Wi-Fi or VPN.
  - Built-in **Web UI** (`http://<nas-ip>:8787`) with Month Grid, Paint Mode, Shift Presets, and Events.
  - Optional read-only **iCalendar (`.ics`) feed** (`/api/calendar.ics?token=...`).
- **Glanceable Monthly View**: Rounded month cards, JetBrains Mono headers, Apple Liquid Glass capsule switcher (`Month | Week | Day`), darker shaded weekday row, full-cell pastel shift fills, overnight `☾` + next-morning `→09:00` spillover cues, secondary tags, and stacked color-coded event pills.
- **Smooth Finger-Tracking Paging**:
  - **Month View**: Vertical card-to-card paging (`VerticalPager`).
  - **Week & Day Views**: Horizontal card-to-card paging with synchronized 24-hour vertical hour scroll.
- **Tap-to-Paint Shift Mode**: Rapidly stamp shift presets, secondary tags, or erase days across an entire month with multi-step Undo.
- **Home Screen Widgets, Smart Reminders & Dynamic Icon**:
  - Jetpack Glance widgets, `AlarmManager` shift reminders, and 217 clean dynamic day-and-date adaptive launcher icons (`MON`–`SUN` × `1`–`31`).
- **Light, Dark & Follow System Themes**.

---

## Hosting the NAS Server (`server/`)

```bash
cd server
cp .env.example .env
# Edit .env and set your own CALENDARS_PASSPHRASE
docker compose up -d --build
```

Then open `http://<YOUR-NAS-IP>:8787` in your browser, or pair directly in **CalendarS → Settings → Self-Hosted NAS Sync**. See [`server/README.md`](server/README.md) for backup and Tailscale / reverse-proxy tips.

## Building Android

Requires **JDK 17** and **Android SDK 36** (`minSdk 26`, `targetSdk 36`, compatible through Android 17):

```bash
./gradlew testDebugUnitTest assembleDebug
```

Debug APK output: `app/build/outputs/apk/debug/app-debug.apk` (or download from [Releases](https://github.com/ashwanikoul/CalendarS/releases)). Upgrading from earlier versions preserves all existing shifts, presets, and events losslessly.
